package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import java.math.BigDecimal;
import java.util.Map;

/** Domain rule and conflict exceptions for cash handover and cash-in-hand limit checks (T-37). */
public class CashHandoverException extends RuleViolationException {

    public static final String BRANCH_INVALID = "BRANCH_INVALID";
    public static final String AGENT_INVALID = "AGENT_INVALID";
    public static final String SHORTFALL_REMARKS_REQUIRED = "SHORTFALL_REMARKS_REQUIRED";
    public static final String HANDOVER_ALREADY_CONFIRMED = "HANDOVER_ALREADY_CONFIRMED";
    public static final String NOTHING_TO_HAND_OVER = "NOTHING_TO_HAND_OVER";
    public static final String HANDOVER_EXPECTED_CHANGED = "HANDOVER_EXPECTED_CHANGED";
    public static final String HANDOVER_EXCEEDS_EXPECTED = "HANDOVER_EXCEEDS_EXPECTED";
    public static final String CASH_LIMIT_EXCEEDED = "CASH_LIMIT_EXCEEDED";
    public static final String HANDOVER_SELF_CONFIRM = "HANDOVER_SELF_CONFIRM";

    public CashHandoverException(String code, String detail) {
        super(code, detail);
    }

    public static CashHandoverException branchInvalid(Long branchId) {
        return new CashHandoverException(
            BRANCH_INVALID,
            "Branch " + branchId + " is not an active branch assigned to you");
    }

    public static CashHandoverException agentInvalid(Long agentUserId, Long branchId) {
        return new CashHandoverException(
            AGENT_INVALID,
            "Agent " + agentUserId + " is not active in branch " + branchId);
    }

    public static CashHandoverException shortfallRemarksRequired() {
        return new CashHandoverException(
            SHORTFALL_REMARKS_REQUIRED,
            "Remarks of 5 to 500 characters are required when handed cash is less than expected");
    }

    public static ConflictException alreadyConfirmed() {
        return new ConflictException(
            HANDOVER_ALREADY_CONFIRMED,
            "Today's cash handover has already been confirmed");
    }

    public static ConflictException nothingToHandOver() {
        return new ConflictException(
            NOTHING_TO_HAND_OVER,
            "Agent has no positive cash in hand to hand over");
    }

    public static ConflictException expectedChanged(BigDecimal currentExpected) {
        BigDecimal scaled = Money.scale(currentExpected);
        return new ConflictException(
            HANDOVER_EXPECTED_CHANGED,
            "Expected cash changed while confirming; current expected is " + scaled.toPlainString(),
            Map.of("currentExpected", scaled));
    }

    public static ConflictException exceedsExpected() {
        return new ConflictException(
            HANDOVER_EXCEEDS_EXPECTED,
            "Cash handed cannot exceed expected cash in hand; record missing receipts first");
    }

    public static ConflictException cashLimitExceeded(BigDecimal held, BigDecimal limit, BigDecimal amount) {
        BigDecimal sHeld = Money.scale(held);
        BigDecimal sLimit = Money.scale(limit);
        BigDecimal sAmount = Money.scale(amount);
        return new ConflictException(
            CASH_LIMIT_EXCEEDED,
            "Agent holds " + sHeld.toPlainString() + "; limit " + sLimit.toPlainString()
                + "; this receipt " + sAmount.toPlainString(),
            Map.of("held", sHeld, "limit", sLimit, "amount", sAmount));
    }
}
