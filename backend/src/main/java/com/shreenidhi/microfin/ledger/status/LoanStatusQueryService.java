package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatusHistoryBase;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.status.api.StatusHistoryRow;
import com.shreenidhi.microfin.ledger.status.api.StatusPanelResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for the loan status panel and DPD lookups (T-11 rules 19–20). */
@Service
@RequiredArgsConstructor
public class LoanStatusQueryService {

    private final LedgerRepositories ledgerRepositories;
    private final LoanScopeGuard loanScopeGuard;
    private final ProductCatalog productCatalog;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public StatusPanelResponse panel(LoanType loanType, Long loanId, CurrentUser user) {
        ScopeFilter viewScope = loanScopeGuard.resolveScope(user, LoanStatusPermissions.LOAN_STATUS_VIEW);
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        LoanAccountBase loan = repos.accounts().findById(loanId)
            .orElseThrow(() -> new NotFoundException("Loan", loanId));
        LocalDate today = AppTime.today(clock);
        loanScopeGuard.assertLoanInScope(viewScope, loanType, loan, today);

        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, today);
        int dpd = LoanStatusEvaluator.dpd(dues.instalments(), today);
        BigDecimal outstanding = Money.scale(dues.maxCollectible());
        if (loan.getStatus() == LoanStatus.FORECLOSED) {
            BigDecimal totalRebate = repos.charges().findByLoanIdOrderByChargedOnAscIdAsc(loanId).stream()
                .filter(c -> c.getChargeType() == ChargeType.REBATE)
                .map(LoanChargeBase::getAmount)
                .map(BigDecimal::abs)
                .reduce(Money.scale(BigDecimal.ZERO), BigDecimal::add);
            outstanding = Money.scale(outstanding.subtract(totalRebate).max(BigDecimal.ZERO));
        }

        boolean canWriteOff = false;
        if (LoanStatusEvaluator.isOpen(loan.getStatus())
            && outstanding.compareTo(BigDecimal.ZERO) > 0
            && user.hasAction(LoanStatusPermissions.LOAN_WRITE_OFF)) {
            ScopeFilter writeOffScope = loanScopeGuard.resolveScope(user, LoanStatusPermissions.LOAN_WRITE_OFF);
            canWriteOff = loanScopeGuard.isLoanInScope(writeOffScope, loanType, loan, today);
        }

        Long openForeclosureId = repos.foreclosures().findOpenByLoanId(loanId)
            .map(ForeclosureBase::getId)
            .orElse(null);
        boolean canRequestForeclosure = false;
        if (LoanStatusEvaluator.isOpen(loan.getStatus())
            && outstanding.compareTo(BigDecimal.ZERO) > 0
            && openForeclosureId == null
            && user.hasAction("foreclosure.request")) {
            ScopeFilter fclScope = loanScopeGuard.resolveScope(user, "foreclosure.request");
            canRequestForeclosure = loanScopeGuard.isLoanInScope(fclScope, loanType, loan, today);
        }

        List<? extends LoanStatusHistoryBase> historyEntities =
            repos.statusHistory().findByLoanIdOrderByChangedAtDescIdDesc(loanId);
        Set<Long> staffIds = historyEntities.stream()
            .map(LoanStatusHistoryBase::getChangedBy)
            .collect(Collectors.toSet());
        Map<Long, String> staffNames = staffReadService.displayNames(staffIds);

        List<StatusHistoryRow> history = historyEntities.stream()
            .map(h -> new StatusHistoryRow(
                h.getFromStatus(),
                h.getToStatus(),
                h.getChangedAt(),
                staffNames.get(h.getChangedBy()),
                h.getReason()
            ))
            .toList();

        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse(null);

        return new StatusPanelResponse(
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            branchName,
            terms.name(),
            loan.getStatus(),
            loan.getStatusChangedAt(),
            dpd,
            terms.overdueAfterDays(),
            terms.npaAfterDays(),
            outstanding,
            loan.getClosedOn(),
            canWriteOff,
            canRequestForeclosure,
            openForeclosureId,
            history
        );
    }

    /** Computes DPD of a loan as of {@code asOf} for downstream reporting and dashboard services. */
    @Transactional(readOnly = true)
    public int dpdOf(LoanType loanType, Long loanId, LocalDate asOf) {
        LedgerRepositorySet repos = ledgerRepositories.forType(loanType);
        Dues dues = PostingSupport.computeCurrentDues(repos, loanId, asOf);
        return LoanStatusEvaluator.dpd(dues.instalments(), asOf);
    }
}
