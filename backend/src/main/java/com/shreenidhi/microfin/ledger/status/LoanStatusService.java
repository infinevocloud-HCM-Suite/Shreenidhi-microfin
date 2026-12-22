package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanStatusHistory;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Evaluates and transitions loan statuses, recording history and domain events (T-11). */
@Service
@RequiredArgsConstructor
public class LoanStatusService {

    private static final int MAX_REASON_LENGTH = 500;

    private final LedgerRepositories ledgerRepositories;
    private final ProductCatalog productCatalog;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Evaluates one open loan in a new transaction for the nightly status job (rules 3, 4, 5, 10, 22). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int evaluateLoan(LoanType loanType, Long loanId, LocalDate runDate) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().lockById(loanId).orElse(null);
        if (loan == null || !LoanStatusEvaluator.isOpen(loan.getStatus())) {
            return 0;
        }

        List<? extends LoanInstallmentBase> openInsts =
            repos.installments().findByLoanIdAndStatusNotOrderBySeqNo(loanId, InstallmentStatus.PAID);
        markOverdueInstallments(repos, openInsts, runDate);

        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, runDate);
        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), runDate);
        StatusTerms terms = StatusTerms.of(productCatalog.termsOf(loan.getProductId()));
        LoanStatus target = LoanStatusEvaluator.evaluate(loan.getStatus(), dpd, dues.maxCollectible(), terms);
        if (target == loan.getStatus()) {
            return 0;
        }

        LocalDate closedOn = target == LoanStatus.CLOSED
            ? repos.receipts().findLatestPostedReceiptDate(loanId).orElse(runDate)
            : null;
        String reason = jobReason(target, dpd, terms);
        changeStatus(loanType, repos, loan, target, closedOn, SystemUser.ID, reason, dpd);
        return 1;
    }

    /**
     * Evaluates an already-locked open loan after a receipt or penalty waiver in the caller's transaction
     * (rules 7–9). Never worsens the loan's status.
     */
    @Transactional
    public void applyAfterMoney(
        LoanType loanType,
        Long loanId,
        LocalDate closedOn,
        Long userId,
        String closeReason,
        String arrearClearReason
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId).orElse(null);
        if (loan == null || !LoanStatusEvaluator.isOpen(loan.getStatus())) {
            return;
        }

        LocalDate today = AppTime.today(clock);
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, today);
        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);
        StatusTerms terms = StatusTerms.of(productCatalog.termsOf(loan.getProductId()));
        LoanStatus target = LoanStatusEvaluator.evaluate(loan.getStatus(), dpd, dues.maxCollectible(), terms);
        if (target == loan.getStatus()) {
            return;
        }
        if (target != LoanStatus.CLOSED && severity(target) > severity(loan.getStatus())) {
            return;
        }

        String reason = target == LoanStatus.CLOSED
            ? closeReason
            : arrearClearReason + "; DPD " + dpd;
        changeStatus(
            loanType,
            repos,
            loan,
            target,
            target == LoanStatus.CLOSED ? closedOn : null,
            userId,
            reason,
            dpd
        );
    }

    /**
     * Evaluates an already-locked loan after a receipt reversal in the caller's transaction (T-38 rule 19).
     * Reopens {@code CLOSED} loans and allows open loans to worsen.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyAfterReversal(
        LoanType loanType,
        Long loanId,
        Long userId,
        String reopenReason,
        String reason
    ) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId).orElse(null);
        if (loan == null) {
            return;
        }
        if (loan.getStatus() == LoanStatus.FORECLOSED || loan.getStatus() == LoanStatus.WRITTEN_OFF) {
            throw new IllegalStateException(
                "Cannot apply reversal status on " + loan.getStatus() + " loan " + loanId);
        }

        LocalDate today = AppTime.today(clock);
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, today);
        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);
        StatusTerms terms = StatusTerms.of(productCatalog.termsOf(loan.getProductId()));
        LoanStatus current = loan.getStatus() == LoanStatus.CLOSED ? LoanStatus.ACTIVE : loan.getStatus();
        LoanStatus target = LoanStatusEvaluator.evaluate(current, dpd, dues.maxCollectible(), terms);
        if (target == loan.getStatus()) {
            return;
        }

        String historyReason = loan.getStatus() == LoanStatus.CLOSED
            ? reopenReason
            : reason + "; DPD " + dpd;
        changeStatus(loanType, repos, loan, target, null, userId, historyReason, dpd);
    }

    /** Persists a status transition on a locked loan, writes history, and publishes {@link LoanStatusChanged}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void changeStatus(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        LoanStatus target,
        LocalDate closedOn,
        Long userId,
        String reason,
        int dpd
    ) {
        LoanStatus from = loan.getStatus();
        LocalDateTime now = AppTime.now(clock);
        String boundedReason = truncateReason(reason);

        loan.setStatus(target);
        loan.setStatusChangedAt(now);
        if (target == LoanStatus.CLOSED
            || target == LoanStatus.FORECLOSED
            || target == LoanStatus.WRITTEN_OFF) {
            loan.setClosedOn(closedOn);
        } else if (from == LoanStatus.CLOSED) {
            loan.setClosedOn(null);
        }
        ((LoanAccountRepository) repos.accounts()).save(loan);

        LoanStatusHistoryBase history = loanType == LoanType.BUSINESS
            ? new BusinessLoanStatusHistory()
            : new GroupLoanStatusHistory();
        history.setLoanId(loan.getId());
        history.setFromStatus(from);
        history.setToStatus(target);
        history.setChangedAt(now);
        history.setChangedBy(userId);
        history.setReason(boundedReason);
        ((LoanStatusHistoryRepository) repos.statusHistory()).save(history);

        eventPublisher.publishEvent(new LoanStatusChanged(
            loanType,
            loan.getId(),
            from,
            target,
            AppTime.today(clock),
            userId,
            boundedReason,
            dpd
        ));
    }

    static String jobReason(LoanStatus target, int dpd, StatusTerms terms) {
        if (target == LoanStatus.CLOSED) {
            return "Fully paid (status job)";
        }
        return truncateReason(
            "DPD " + dpd + " (overdue after " + terms.overdueAfterDays()
                + ", NPA after " + terms.npaAfterDays() + ")");
    }

    static String receiptCloseReason(String receiptNumber) {
        return truncateReason("Fully paid by receipt " + receiptNumber);
    }

    static String waiverCloseReason() {
        return "Fully paid after penalty waiver";
    }

    static String truncateReason(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= MAX_REASON_LENGTH ? reason : reason.substring(0, MAX_REASON_LENGTH);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void markOverdueInstallments(
        LedgerRepositorySet repos,
        List<? extends LoanInstallmentBase> openInsts,
        LocalDate runDate
    ) {
        List<LoanInstallmentBase> toUpdate = new ArrayList<>();
        for (LoanInstallmentBase inst : openInsts) {
            if (!inst.getDueDate().isBefore(runDate)) {
                continue;
            }
            if (inst.getStatus() != InstallmentStatus.PENDING
                && inst.getStatus() != InstallmentStatus.PARTLY_PAID) {
                continue;
            }
            BigDecimal balance = Money.scale(inst.getAmountDue().subtract(inst.getPaidAmount()));
            if (balance.compareTo(BigDecimal.ZERO) > 0) {
                inst.setStatus(InstallmentStatus.OVERDUE);
                toUpdate.add(inst);
            }
        }
        if (!toUpdate.isEmpty()) {
            ((LoanInstallmentRepository) repos.installments()).saveAll(toUpdate);
        }
    }

    private static int severity(LoanStatus status) {
        return switch (status) {
            case ACTIVE -> 0;
            case OVERDUE -> 1;
            case NPA -> 2;
            case CLOSED, FORECLOSED, WRITTEN_OFF -> 3;
        };
    }
}
