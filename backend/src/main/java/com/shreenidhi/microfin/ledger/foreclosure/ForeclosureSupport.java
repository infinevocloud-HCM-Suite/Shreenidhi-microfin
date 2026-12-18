package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.LoanScopeGuard;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosurePreviewResponse;
import com.shreenidhi.microfin.ledger.foreclosure.api.ForeclosureResponse;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.status.LoanStatusEvaluator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared figure calculation and DTO assembly helpers for foreclosure command and query services. */
final class ForeclosureSupport {

    private ForeclosureSupport() {
    }

    static LoanType requireWorkspace(CurrentUser user) {
        LoanType loanType = user.loanType();
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return loanType;
    }

    static List<InstalmentBalance> toInstalmentBalances(List<? extends LoanInstallmentBase> installments) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        return installments.stream()
            .map(i -> {
                BigDecimal amountDue = Money.scale(i.getAmountDue());
                BigDecimal paidAmount = Money.scale(i.getPaidAmount());
                BigDecimal balance = Money.scale(amountDue.subtract(paidAmount).max(zero));
                return new InstalmentBalance(
                    i.getId(),
                    i.getSeqNo(),
                    i.getDueDate(),
                    Money.scale(i.getPrincipalDue()),
                    Money.scale(i.getInterestDue()),
                    amountDue,
                    paidAmount,
                    balance,
                    i.getStatus()
                );
            })
            .toList();
    }

    static ForeclosureFigures computeFigures(
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        ProductTerms terms,
        LocalDate d,
        BigDecimal rebateOrNull
    ) {
        Dues dues = PostingSupport.computeCurrentDues(repos, loan.getId(), d);
        if (dues.maxCollectible().compareTo(BigDecimal.ZERO) <= 0) {
            throw ForeclosureException.nothingOwed(loan.getId());
        }
        List<InstalmentBalance> allInsts = toInstalmentBalances(
            repos.installments().findByLoanIdOrderBySeqNo(loan.getId()));
        BigDecimal capPercent = terms.foreclosureRebateCapPercent() == null
            ? new BigDecimal("100.00")
            : Money.scale(terms.foreclosureRebateCapPercent());
        return ForeclosureCalculator.compute(dues, allInsts, loan.getDisbursedOn(), d, capPercent, rebateOrNull);
    }

    static ForeclosurePreviewResponse toPreviewResponse(
        LoanType loanType,
        LoanAccountBase loan,
        ProductTerms terms,
        ForeclosureFigures figures,
        BorrowerNamePort borrowerNamePort,
        BranchReadService branchReadService
    ) {
        String borrowerName = borrowerNamePort.nameOf(loanType, loan.getBorrowerId()).orElse(null);
        String branchName = branchReadService.nameOf(loan.getBranchId()).orElse("");
        BigDecimal capPercent = terms.foreclosureRebateCapPercent() == null
            ? new BigDecimal("100.00")
            : Money.scale(terms.foreclosureRebateCapPercent());
        return new ForeclosurePreviewResponse(
            loan.getId(),
            loan.getLoanNumber(),
            borrowerName,
            branchName,
            terms.name(),
            capPercent,
            figures.quoteDate(),
            figures.principalOutstanding(),
            figures.interestDueTillDate(),
            figures.interestRunningPeriodEarned(),
            figures.interestUnpaid(),
            figures.unearnedInterest(),
            figures.rebateCap(),
            figures.rebate(),
            figures.interestCharged(),
            figures.penaltyOutstanding(),
            figures.feeOutstanding(),
            figures.totalOutstanding(),
            figures.settlementAmount()
        );
    }

    static boolean canSelfApprove(CurrentUser user) {
        boolean requestAll = user.scopeOf(ForeclosurePermissions.FORECLOSURE_REQUEST)
            .map(s -> s == DataScope.ALL).orElse(false);
        boolean approveAll = user.scopeOf(ForeclosurePermissions.FORECLOSURE_APPROVE)
            .map(s -> s == DataScope.ALL).orElse(false);
        return requestAll && approveAll;
    }

    static boolean isExpired(ForeclosureBase fcl, LocalDate today) {
        return fcl.getStatus() == ForeclosureStatus.APPROVED
            && (fcl.getApprovedOn() == null || fcl.getApprovedOn().isBefore(today));
    }

    static boolean canApprove(
        ForeclosureBase fcl,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate today,
        CurrentUser user,
        LoanScopeGuard loanScopeGuard
    ) {
        if (loan == null || !LoanStatusEvaluator.isOpen(loan.getStatus())) {
            return false;
        }
        boolean pendingOrExpired = fcl.getStatus() == ForeclosureStatus.REQUESTED || isExpired(fcl, today);
        if (!pendingOrExpired || !user.hasAction(ForeclosurePermissions.FORECLOSURE_APPROVE)) {
            return false;
        }
        if (Objects.equals(fcl.getRequestedBy(), user.userId()) && !canSelfApprove(user)) {
            return false;
        }
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_APPROVE);
        return loanScopeGuard.isLoanInScope(scope, loanType, loan, today);
    }

    static boolean canSettle(
        ForeclosureBase fcl,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate today,
        CurrentUser user,
        LoanScopeGuard loanScopeGuard
    ) {
        if (loan == null || !LoanStatusEvaluator.isOpen(loan.getStatus())) {
            return false;
        }
        if (fcl.getStatus() != ForeclosureStatus.APPROVED
            || !today.equals(fcl.getApprovedOn())
            || !user.hasAction(ForeclosurePermissions.FORECLOSURE_SETTLE)) {
            return false;
        }
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_SETTLE);
        return loanScopeGuard.isLoanInScope(scope, loanType, loan, today);
    }

    static boolean canWithdraw(
        ForeclosureBase fcl,
        LoanType loanType,
        LoanAccountBase loan,
        LocalDate today,
        CurrentUser user,
        LoanScopeGuard loanScopeGuard
    ) {
        if (loan == null || fcl.getStatus() != ForeclosureStatus.REQUESTED) {
            return false;
        }
        if (!Objects.equals(fcl.getRequestedBy(), user.userId())
            || !user.hasAction(ForeclosurePermissions.FORECLOSURE_REQUEST)) {
            return false;
        }
        ScopeFilter scope = loanScopeGuard.resolveScope(user, ForeclosurePermissions.FORECLOSURE_REQUEST);
        return loanScopeGuard.isLoanInScope(scope, loanType, loan, today);
    }

    static ForeclosureResponse toResponse(
        LoanType loanType,
        LedgerRepositorySet repos,
        ForeclosureBase fcl,
        LoanAccountBase loan,
        ProductTerms terms,
        Map<Long, String> staffNames,
        String borrowerName,
        String branchName,
        ForeclosurePreviewResponse currentFigures,
        LocalDate today,
        CurrentUser user,
        LoanScopeGuard loanScopeGuard
    ) {
        String receiptNumber = fcl.getReceiptId() == null
            ? null
            : repos.receipts().findById(fcl.getReceiptId()).map(LoanReceiptBase::getReceiptNumber).orElse(null);

        boolean expired = isExpired(fcl, today);
        return new ForeclosureResponse(
            fcl.getId(),
            fcl.getLoanId(),
            loan != null ? loan.getLoanNumber() : "",
            borrowerName,
            branchName,
            terms != null ? terms.name() : "",
            fcl.getStatus(),
            fcl.getRequestedOn(),
            fcl.getRequestedBy(),
            staffNames.getOrDefault(fcl.getRequestedBy(), ""),
            fcl.getRequestedAt(),
            fcl.getRequestRemarks(),
            fcl.getQuoteDate(),
            Money.scale(fcl.getPrincipalOutstanding()),
            Money.scale(fcl.getInterestUnpaid()),
            Money.scale(fcl.getUnearnedInterest()),
            Money.scale(fcl.getRebateComputed()),
            Money.scale(fcl.getRebateAmount()),
            Money.scale(fcl.getPenaltyOutstanding()),
            Money.scale(fcl.getFeeOutstanding()),
            Money.scale(fcl.getTotalOutstanding()),
            Money.scale(fcl.getSettlementAmount()),
            fcl.isRebateOverridden(),
            fcl.getOverrideReason(),
            fcl.getApprovedOn(),
            fcl.getDecidedBy(),
            fcl.getDecidedBy() != null ? staffNames.getOrDefault(fcl.getDecidedBy(), "") : null,
            fcl.getDecidedAt(),
            fcl.getDecisionNote(),
            fcl.getReceiptId(),
            receiptNumber,
            fcl.getRebateChargeId(),
            fcl.getSettledBy(),
            fcl.getSettledBy() != null ? staffNames.getOrDefault(fcl.getSettledBy(), "") : null,
            fcl.getSettledAt(),
            canApprove(fcl, loanType, loan, today, user, loanScopeGuard),
            canSettle(fcl, loanType, loan, today, user, loanScopeGuard),
            canWithdraw(fcl, loanType, loan, today, user, loanScopeGuard),
            expired,
            currentFigures
        );
    }

    static ForeclosurePreviewResponse safeCurrentPreview(
        LoanType loanType,
        LedgerRepositorySet repos,
        LoanAccountBase loan,
        ProductCatalog productCatalog,
        LocalDate today,
        BorrowerNamePort borrowerNamePort,
        BranchReadService branchReadService
    ) {
        if (loan == null || !LoanStatusEvaluator.isOpen(loan.getStatus())) {
            return null;
        }
        Dues dues = PostingSupport.computeCurrentDues(repos, loan.getId(), today);
        if (dues.maxCollectible().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        ProductTerms terms = productCatalog.termsOf(loan.getProductId());
        List<InstalmentBalance> allInsts = toInstalmentBalances(
            repos.installments().findByLoanIdOrderBySeqNo(loan.getId()));
        BigDecimal capPercent = terms.foreclosureRebateCapPercent() == null
            ? new BigDecimal("100.00")
            : Money.scale(terms.foreclosureRebateCapPercent());
        ForeclosureFigures figures = ForeclosureCalculator.compute(
            dues, allInsts, loan.getDisbursedOn(), today, capPercent, null);
        return toPreviewResponse(loanType, loan, terms, figures, borrowerNamePort, branchReadService);
    }
}
