package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Shared validation guards for reversal request creation, approval re-checks, and UI options (T-38 rules 2, 4–7). */
public final class ReversalGuards {

    private ReversalGuards() {
    }

    /** Validates all request-time rules (2, 4, 5, 6, 7) in spec order. */
    public static void check(
        LoanReceiptBase receipt,
        LoanAccountBase loan,
        ReversalKind kind,
        LocalDate today,
        ReversalSettings settings,
        LedgerRepositorySet repos
    ) {
        if (kind == ReversalKind.CHEQUE_BOUNCE && receipt.getMode() != PaymentMode.CHEQUE) {
            throw new ConflictException("NOT_A_CHEQUE", "Cheque bounce is only allowed on CHEQUE receipts");
        }
        if (receipt.getReversesReceiptId() != null) {
            throw new ConflictException("RECEIPT_IS_REVERSAL", "A reversing receipt cannot be reversed");
        }
        if (repos.receipts().existsByReversesReceiptId(receipt.getId())) {
            throw new ConflictException("RECEIPT_ALREADY_REVERSED", "Receipt has already been reversed");
        }
        if (repos.reversalRequests().findFirstByReceiptIdAndStatus(receipt.getId(), ReversalStatus.PENDING)
            .isPresent()) {
            throw new ConflictException(
                "REVERSAL_ALREADY_PENDING",
                "A reversal request is already pending for this receipt");
        }
        long window = kind == ReversalKind.CHEQUE_BOUNCE
            ? settings.bounceWindowDays()
            : settings.reversalWindowDays();
        if (window > 0 && ChronoUnit.DAYS.between(receipt.getReceiptDate(), today) > window) {
            throw new ConflictException(
                "REVERSAL_WINDOW_PASSED",
                "Reversal window of " + window + " days has passed for receipt dated " + receipt.getReceiptDate());
        }
        checkLoanAndWaivedCharges(receipt, loan, repos);
    }

    /** Re-checks rules 4 (already reversed), 6, and 7 under the loan lock at approval time (rule 11). */
    public static void checkForApproval(
        LoanReceiptBase receipt,
        LoanAccountBase loan,
        LedgerRepositorySet repos
    ) {
        if (repos.receipts().existsByReversesReceiptId(receipt.getId())) {
            throw new ConflictException("RECEIPT_ALREADY_REVERSED", "Receipt has already been reversed");
        }
        checkLoanAndWaivedCharges(receipt, loan, repos);
    }

    /** Returns the first blocking conflict code for {@code kind}, or {@code null} if requestable. */
    public static String blockedReason(
        LoanReceiptBase receipt,
        LoanAccountBase loan,
        ReversalKind kind,
        LocalDate today,
        ReversalSettings settings,
        LedgerRepositorySet repos
    ) {
        try {
            check(receipt, loan, kind, today, settings, repos);
            return null;
        } catch (ConflictException ex) {
            return ex.getCode();
        }
    }

    private static void checkLoanAndWaivedCharges(
        LoanReceiptBase receipt,
        LoanAccountBase loan,
        LedgerRepositorySet repos
    ) {
        if (loan.getStatus() == LoanStatus.WRITTEN_OFF || loan.getStatus() == LoanStatus.FORECLOSED) {
            throw new ConflictException(
                "LOAN_NOT_REVERSIBLE",
                "Loan " + loan.getLoanNumber() + " is " + loan.getStatus() + " and cannot be reversed");
        }
        List<? extends LoanAllocationBase> allocations = repos.allocations().findByReceiptId(receipt.getId());
        boolean hasChargeAllocation = allocations.stream().anyMatch(a -> a.getChargeId() != null);
        if (hasChargeAllocation) {
            Set<Long> reversedChargeIds = new HashSet<>(repos.charges().findReversedChargeIds(loan.getId()));
            for (LoanAllocationBase alloc : allocations) {
                if (alloc.getChargeId() != null && reversedChargeIds.contains(alloc.getChargeId())) {
                    throw new ConflictException(
                        "RECEIPT_CHARGE_WAIVED",
                        "Receipt allocated to a charge that has since been waived or reversed");
                }
            }
        }
    }
}
