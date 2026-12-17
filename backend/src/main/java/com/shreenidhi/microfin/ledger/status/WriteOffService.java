package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalEntryBase;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalLineRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.status.WriteOffCalculator.WriteOffSplit;
import com.shreenidhi.microfin.ledger.status.api.WriteOffPreview;
import com.shreenidhi.microfin.ledger.status.api.WriteOffRequest;
import com.shreenidhi.microfin.ledger.status.api.WriteOffResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Preview and execution service for admin loan write-offs (T-11 rules 11–17). */
@Service
@RequiredArgsConstructor
public class WriteOffService {

    private static final int MIN_COMMENT_LEN = 10;
    private static final int MAX_COMMENT_LEN = 500;

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final LoanStatusService loanStatusService;
    private final JournalService journalService;
    private final StaffReadService staffReadService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public WriteOffPreview preview(LoanType loanType, Long loanId, CurrentUser user) {
        ScopeFilter scope = loanScopeGuard.resolveScope(user, LoanStatusPermissions.LOAN_WRITE_OFF);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        loanScopeGuard.assertLoanInScope(scope, loanType, loan, today);

        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw LoanStatusException.loanNotOpen(loanId);
        }
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, today);
        WriteOffSplit split = WriteOffCalculator.split(dues);
        if (split.total().compareTo(BigDecimal.ZERO) <= 0) {
            throw LoanStatusException.nothingOwed(loanId);
        }
        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);

        return new WriteOffPreview(
            loan.getId(),
            loan.getLoanNumber(),
            loan.getStatus(),
            dpd,
            split.principal(),
            split.interest(),
            split.penalty(),
            split.fee(),
            split.total(),
            today
        );
    }

    @Transactional
    @SuppressWarnings({"unchecked", "rawtypes"})
    public WriteOffResponse writeOff(LoanType loanType, Long loanId, WriteOffRequest request, CurrentUser user) {
        // Body checked here, not with @Valid: @PreAuthorize must answer 403 before any 400 (no lock needed for this)
        if (request == null || request.expectedTotal() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("expectedTotal", "REQUIRED", "expectedTotal is required")));
        }
        ScopeFilter scope = loanScopeGuard.resolveScope(user, LoanStatusPermissions.LOAN_WRITE_OFF);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LocalDate today = AppTime.today(clock);

        LoanAccountBase loan = repos.accounts().lockById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        loanScopeGuard.assertLoanInScope(scope, loanType, loan, today);

        if (!LoanStatusEvaluator.isOpen(loan.getStatus())) {
            throw LoanStatusException.loanNotOpen(loanId);
        }

        String comment = request.comment() == null ? "" : request.comment().trim();
        if (comment.length() < MIN_COMMENT_LEN || comment.length() > MAX_COMMENT_LEN) {
            throw LoanStatusException.commentRequired();
        }

        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, today);
        WriteOffSplit split = WriteOffCalculator.split(dues);
        if (split.total().compareTo(BigDecimal.ZERO) <= 0) {
            throw LoanStatusException.nothingOwed(loanId);
        }
        BigDecimal expectedTotal = Money.scale(request.expectedTotal());
        if (split.total().compareTo(expectedTotal) != 0) {
            throw LoanStatusException.amountChanged(split.total());
        }

        LoanChargeBase charge = loanType == LoanType.BUSINESS
            ? new BusinessLoanCharge()
            : new GroupLoanCharge();
        charge.setLoanId(loanId);
        charge.setChargeType(ChargeType.WRITE_OFF);
        charge.setAmount(Money.scale(split.total().negate()));
        charge.setChargedOn(today);
        charge.setInstallmentId(null);
        charge.setPeriodKey(null);
        charge.setReversesChargeId(null);
        charge.setReason(comment);
        charge.setApprovedBy(user.userId());
        LoanChargeBase savedCharge = (LoanChargeBase) ((LoanChargeRepository) repos.charges()).saveAndFlush(charge);

        JournalEntryBase journal = journalService.post(
            loanType,
            new JournalEntryRequest(
                JournalEntryType.WRITE_OFF,
                today,
                loanId,
                "loan_charge",
                savedCharge.getId(),
                comment,
                null,
                null,
                buildWriteOffLines(split)
            )
        );

        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);
        loan.setCachedOutstanding(Money.scale(BigDecimal.ZERO));
        loanStatusService.changeStatus(
            loanType,
            repos,
            loan,
            LoanStatus.WRITTEN_OFF,
            today,
            user.userId(),
            comment,
            dpd
        );

        eventPublisher.publishEvent(new LoanWrittenOff(
            loanType,
            loanId,
            savedCharge.getId(),
            journal.getId(),
            split.principal(),
            split.interest(),
            split.penalty(),
            split.fee(),
            split.total(),
            comment,
            user.userId()
        ));

        String writtenOffByName = staffReadService.displayNames(List.of(user.userId()))
            .getOrDefault(user.userId(), user.displayName());
        return new WriteOffResponse(
            loanId,
            LoanStatus.WRITTEN_OFF,
            today,
            savedCharge.getId(),
            journal.getId(),
            split.principal(),
            split.interest(),
            split.penalty(),
            split.fee(),
            split.total(),
            writtenOffByName
        );
    }

    private static List<JournalLineRequest> buildWriteOffLines(WriteOffSplit split) {
        List<JournalLineRequest> lines = new ArrayList<>(7);
        if (split.principal().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.WRITE_OFF_EXPENSE, Direction.DEBIT, split.principal(), null, "Write-off principal"));
        }
        if (split.interest().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.UNEARNED_INTEREST, Direction.DEBIT, split.interest(), null, "Write-off unearned interest"));
        }
        if (split.penalty().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.PENALTY_INCOME, Direction.DEBIT, split.penalty(), null, "Write-off penalty"));
        }
        if (split.fee().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.FEE_INCOME, Direction.DEBIT, split.fee(), null, "Write-off fee"));
        }

        BigDecimal loanReceivable = Money.scale(split.principal().add(split.interest()));
        if (loanReceivable.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, loanReceivable, null, "Write-off receivable"));
        }
        if (split.penalty().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.PENALTY_RECEIVABLE, Direction.CREDIT, split.penalty(), null, "Write-off penalty receivable"));
        }
        if (split.fee().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.FEE_RECEIVABLE, Direction.CREDIT, split.fee(), null, "Write-off fee receivable"));
        }
        return List.copyOf(lines);
    }
}
