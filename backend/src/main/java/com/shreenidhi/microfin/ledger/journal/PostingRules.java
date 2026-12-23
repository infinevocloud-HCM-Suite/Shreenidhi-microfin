package com.shreenidhi.microfin.ledger.journal;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.JournalLineBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.posting.AllocationPlan;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Pure double-entry posting rules mapping business money events to balanced debit/credit lines
 * (spec T-08 section 8). Zero-amount lines are omitted.
 */
public final class PostingRules {

    private PostingRules() {
    }

    public static List<JournalLineRequest> receiptLines(
        AllocationPlan plan,
        PaymentMode mode,
        Long collectedBy
    ) {
        BigDecimal total = Money.scale(plan.total());
        BigDecimal receivableApplied = Money.scale(plan.interestApplied().add(plan.principalApplied()));
        BigDecimal penaltyApplied = Money.scale(plan.penaltyApplied());
        BigDecimal feeApplied = Money.scale(plan.feeApplied());
        BigDecimal interestApplied = Money.scale(plan.interestApplied());

        List<JournalLineRequest> lines = new ArrayList<>(6);
        if (total.compareTo(BigDecimal.ZERO) > 0) {
            if (mode == PaymentMode.CASH) {
                lines.add(new JournalLineRequest(
                    AccountCode.CASH_IN_HAND, Direction.DEBIT, total, collectedBy, "Cash receipt"));
            } else {
                lines.add(new JournalLineRequest(
                    AccountCode.BANK, Direction.DEBIT, total, null, mode.name() + " receipt"));
            }
        }
        if (receivableApplied.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, receivableApplied, null, "Instalment applied"));
        }
        if (penaltyApplied.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.PENALTY_RECEIVABLE, Direction.CREDIT, penaltyApplied, null, "Penalty applied"));
        }
        if (feeApplied.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.FEE_RECEIVABLE, Direction.CREDIT, feeApplied, null, "Fee applied"));
        }
        if (interestApplied.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.UNEARNED_INTEREST, Direction.DEBIT, interestApplied, null, "Interest earned"));
            lines.add(new JournalLineRequest(
                AccountCode.INTEREST_INCOME, Direction.CREDIT, interestApplied, null, "Interest earned"));
        }
        return List.copyOf(lines);
    }

    public static List<JournalLineRequest> disbursementLines(
        BigDecimal principal,
        BigDecimal totalInterest,
        PaymentMode mode
    ) {
        BigDecimal p = Money.scale(principal);
        BigDecimal interest = Money.scale(totalInterest);
        BigDecimal totalReceivable = Money.scale(p.add(interest));

        List<JournalLineRequest> lines = new ArrayList<>(3);
        if (totalReceivable.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.LOAN_RECEIVABLE, Direction.DEBIT, totalReceivable, null, "Loan receivable"));
        }
        if (p.compareTo(BigDecimal.ZERO) > 0) {
            AccountCode payoutAccount = mode == PaymentMode.CASH ? AccountCode.CASH_IN_HAND : AccountCode.BANK;
            lines.add(new JournalLineRequest(
                payoutAccount, Direction.CREDIT, p, null, "Loan disbursement"));
        }
        if (interest.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.UNEARNED_INTEREST, Direction.CREDIT, interest, null, "Unearned interest"));
        }
        return List.copyOf(lines);
    }

    public static List<JournalLineRequest> handoverLines(BigDecimal amount, Long agentUserId) {
        java.util.Objects.requireNonNull(amount, "amount must not be null");
        java.util.Objects.requireNonNull(agentUserId, "agentUserId must not be null");
        BigDecimal scaled = Money.scale(amount);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        return List.of(
            new JournalLineRequest(AccountCode.CASH_AT_BRANCH, Direction.DEBIT, scaled, null, "Cash handover"),
            new JournalLineRequest(AccountCode.CASH_IN_HAND, Direction.CREDIT, scaled, agentUserId, "Cash handover")
        );
    }

    /** Mirrors every line of an existing journal entry with its direction swapped (T-38 rule 16). */
    public static List<JournalLineRequest> reversalLines(
        List<? extends JournalLineBase> original,
        Function<Long, AccountCode> accountLookup
    ) {
        List<JournalLineRequest> lines = new ArrayList<>(original.size());
        for (JournalLineBase line : original) {
            Direction swapped = line.getDirection() == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT;
            String origMemo = line.getMemo();
            String memo = (origMemo == null || origMemo.isBlank()) ? "Reversal" : "Reversal: " + origMemo;
            if (memo.length() > 255) {
                memo = memo.substring(0, 255);
            }
            lines.add(new JournalLineRequest(
                accountLookup.apply(line.getAccountId()),
                swapped,
                Money.scale(line.getAmount()),
                line.getAgentUserId(),
                memo));
        }
        return List.copyOf(lines);
    }

    /** Posts a cheque bounce charge against penalty receivable and penalty income (T-38 rule 18). */
    public static List<JournalLineRequest> bounceChargeLines(BigDecimal amount) {
        BigDecimal scaled = Money.scale(amount);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        return List.of(
            new JournalLineRequest(
                AccountCode.PENALTY_RECEIVABLE, Direction.DEBIT, scaled, null, "Cheque bounce charge"),
            new JournalLineRequest(
                AccountCode.PENALTY_INCOME, Direction.CREDIT, scaled, null, "Cheque bounce charge")
        );
    }

    /** Clears unearned interest and loan receivable for a foreclosure rebate (T-12 rule 22). */
    public static List<JournalLineRequest> rebateLines(BigDecimal rebate) {
        if (rebate == null) {
            return List.of();
        }
        BigDecimal scaled = Money.scale(rebate);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        return List.of(
            new JournalLineRequest(
                AccountCode.UNEARNED_INTEREST, Direction.DEBIT, scaled, null, "Foreclosure interest rebate"),
            new JournalLineRequest(
                AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, scaled, null, "Foreclosure interest rebate")
        );
    }

    /** Posts a processing fee charge against fee receivable, fee income, and GST payable (T-35 rule 9). */
    public static List<JournalLineRequest> feeChargeLines(BigDecimal feeAmount, BigDecimal gstAmount) {
        BigDecimal fee = feeAmount == null ? BigDecimal.ZERO : Money.scale(feeAmount);
        BigDecimal gst = gstAmount == null ? BigDecimal.ZERO : Money.scale(gstAmount);
        BigDecimal total = Money.scale(fee.add(gst));
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        List<JournalLineRequest> lines = new ArrayList<>(3);
        lines.add(new JournalLineRequest(
            AccountCode.FEE_RECEIVABLE, Direction.DEBIT, total, null, "Processing fee charged"));
        if (fee.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.FEE_INCOME, Direction.CREDIT, fee, null, "Processing fee income"));
        }
        if (gst.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(new JournalLineRequest(
                AccountCode.GST_PAYABLE, Direction.CREDIT, gst, null, "Processing fee GST"));
        }
        return List.copyOf(lines);
    }

    /** Posts a processing fee receipt clearing fee receivable (T-35 rule 9). */
    public static List<JournalLineRequest> feeReceiptLines(
        BigDecimal totalAmount,
        PaymentMode mode,
        Long collectedBy
    ) {
        if (totalAmount == null) {
            return List.of();
        }
        BigDecimal total = Money.scale(totalAmount);
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            return List.of();
        }
        AccountCode debitAccount = mode == PaymentMode.CASH ? AccountCode.CASH_IN_HAND : AccountCode.BANK;
        Long agentId = mode == PaymentMode.CASH ? collectedBy : null;
        return List.of(
            new JournalLineRequest(debitAccount, Direction.DEBIT, total, agentId, "Processing fee receipt"),
            new JournalLineRequest(AccountCode.FEE_RECEIVABLE, Direction.CREDIT, total, null, "Processing fee settled")
        );
    }
}
