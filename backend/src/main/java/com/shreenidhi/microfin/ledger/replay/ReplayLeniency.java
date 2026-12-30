package com.shreenidhi.microfin.ledger.replay;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.posting.Dues;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Migration-only leniency for replaying legacy events the ledger would otherwise reject (T-45 / T-14, owner decision
 * 2026-12-30: migrate the loan and list the adjustment as an OPEN {@code migration_diff} row for a later decision,
 * instead of quarantining the whole loan). Every adjustment is recorded with the legacy figure and the posted figure.
 * Money itself still goes through the ledger's replay methods; this class only sizes or drops the event.
 */
public final class ReplayLeniency {

    public static final String KIND = "LOAN_REPLAY_ADJUSTED";

    public record FittedReceipt(BigDecimal amount, boolean emiOnly) { }

    private ReplayLeniency() { }

    /** A receipt dated before disbursement is posted on the disbursement date and listed. */
    public static LocalDate fitReceiptDate(MigrationJdbcSupport support, Long runId, String loanType, String legacyKey,
                                           String eventKey, LocalDate receiptDate, LocalDate disbursedOn) {
        if (receiptDate == null || disbursedOn == null || !receiptDate.isBefore(disbursedOn)) {
            return receiptDate;
        }
        support.recordDiff(runId, loanType, KIND, legacyKey, "receipt_date:" + eventKey,
            receiptDate.toString(), disbursedOn.toString(), "RECEIPT_BEFORE_DISBURSEMENT");
        return disbursedOn;
    }

    /**
     * A receipt above what the ledger can collect is trimmed to the cap and the excess listed; with nothing left to
     * collect the receipt is dropped (returns null) and listed in full. An EMI-only receipt above the instalment cap
     * falls back to the ordinary cap first, since the legacy flag carried no money.
     */
    public static FittedReceipt fitReceipt(MigrationJdbcSupport support, Long runId, String loanType, String legacyKey,
                                           String eventKey, BigDecimal legacyAmount, boolean emiOnly, Dues dues) {
        BigDecimal amount = Money.scale(legacyAmount);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        boolean useEmiOnly = emiOnly;
        if (useEmiOnly && amount.compareTo(Money.scale(dues.instalmentOutstanding())) > 0) {
            useEmiOnly = false;
        }
        BigDecimal cap = Money.scale(dues.maxCollectible());
        if (amount.compareTo(cap) <= 0) {
            return new FittedReceipt(amount, useEmiOnly);
        }
        if (cap.compareTo(zero) <= 0) {
            support.recordDiff(runId, loanType, KIND, legacyKey, "receipt_amount:" + eventKey,
                amount.toPlainString(), "0.00", "RECEIPT_NOTHING_DUE");
            return null;
        }
        support.recordDiff(runId, loanType, KIND, legacyKey, "receipt_amount:" + eventKey,
            amount.toPlainString(), cap.toPlainString(), "RECEIPT_EXCEEDS_DUE");
        return new FittedReceipt(cap, false);
    }

    /** A waiver above the penalty's open balance is trimmed to it; with no open balance it is dropped (null). */
    public static BigDecimal fitWaiver(MigrationJdbcSupport support, Long runId, String loanType, String legacyKey,
                                       String eventKey, BigDecimal legacyAmount, BigDecimal openBalance) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal open = Money.scale(openBalance);
        BigDecimal amount = legacyAmount == null ? open : Money.scale(legacyAmount);
        if (open.compareTo(zero) <= 0 || amount.compareTo(zero) <= 0) {
            support.recordDiff(runId, loanType, KIND, legacyKey, "waiver_amount:" + eventKey,
                amount.toPlainString(), "0.00", "WAIVER_PENALTY_NOT_OPEN");
            return null;
        }
        if (amount.compareTo(open) > 0) {
            support.recordDiff(runId, loanType, KIND, legacyKey, "waiver_amount:" + eventKey,
                amount.toPlainString(), open.toPlainString(), "WAIVER_EXCEEDS_OPEN");
            return open;
        }
        return amount;
    }

    /**
     * Foreclosure figures must satisfy settlement = outstanding - rebate. The rebate is derived from the ledger's
     * outstanding; a legacy rebate that differs is listed, and a settlement above the outstanding is capped and listed.
     */
    public record FittedForeclosure(BigDecimal settlement, BigDecimal rebate) { }

    public static FittedForeclosure fitForeclosure(MigrationJdbcSupport support, Long runId, String loanType,
                                                   String legacyKey, String eventKey, BigDecimal legacySettlement,
                                                   BigDecimal legacyRebate, Dues dues) {
        BigDecimal outstanding = Money.scale(dues.maxCollectible());
        BigDecimal settlement = Money.scale(legacySettlement);
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        if (settlement.compareTo(outstanding) > 0) {
            support.recordDiff(runId, loanType, KIND, legacyKey, "foreclosure_amount:" + eventKey,
                settlement.toPlainString(), outstanding.toPlainString(), "FORECLOSURE_EXCEEDS_DUE");
            settlement = outstanding;
        }
        BigDecimal rebate = Money.scale(outstanding.subtract(settlement));
        BigDecimal legacy = legacyRebate == null ? zero : Money.scale(legacyRebate);
        if (rebate.compareTo(legacy) != 0) {
            support.recordDiff(runId, loanType, KIND, legacyKey, "foreclosure_rebate:" + eventKey,
                legacy.toPlainString(), rebate.toPlainString(), "FORECLOSURE_REBATE_DERIVED");
        }
        return new FittedForeclosure(settlement, rebate);
    }
}
