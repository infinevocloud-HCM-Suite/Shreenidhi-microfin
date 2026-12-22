package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import java.math.BigDecimal;

/** Pure handover confirmation figures and status rules (T-37 rule 10). */
public final class HandoverFigures {

    private static final int MIN_SHORTFALL_REMARKS_LEN = 5;
    private static final int MAX_SHORTFALL_REMARKS_LEN = 500;

    private HandoverFigures() {
    }

    public static Evaluation evaluate(
        BigDecimal openingBalance,
        BigDecimal cashCollected,
        BigDecimal requestedExpected,
        BigDecimal cashHanded,
        String remarks
    ) {
        BigDecimal opening = Money.scale(openingBalance);
        BigDecimal collected = Money.scale(cashCollected);
        BigDecimal expected = Money.scale(opening.add(collected));

        if (expected.compareTo(BigDecimal.ZERO) <= 0) {
            throw CashHandoverException.nothingToHandOver();
        }
        BigDecimal reqExp = Money.scale(requestedExpected);
        if (reqExp.compareTo(expected) != 0) {
            throw CashHandoverException.expectedChanged(expected);
        }

        if (cashHanded == null || cashHanded.compareTo(BigDecimal.ZERO) < 0
            || cashHanded.stripTrailingZeros().scale() > Money.SCALE) {
            throw new CashHandoverException("VALIDATION_FAILED", "cashHanded must be >= 0 with at most 2 decimals");
        }
        BigDecimal handed = Money.scale(cashHanded);
        if (handed.compareTo(expected) > 0) {
            throw CashHandoverException.exceedsExpected();
        }

        BigDecimal shortfall = Money.scale(expected.subtract(handed));
        HandoverStatus status = shortfall.compareTo(BigDecimal.ZERO) == 0
            ? HandoverStatus.CONFIRMED
            : HandoverStatus.SHORT;

        String trimmedRemarks = trimToNull(remarks);
        if (status == HandoverStatus.SHORT
            && (trimmedRemarks == null
                || trimmedRemarks.length() < MIN_SHORTFALL_REMARKS_LEN
                || trimmedRemarks.length() > MAX_SHORTFALL_REMARKS_LEN)) {
            throw CashHandoverException.shortfallRemarksRequired();
        }

        return new Evaluation(opening, collected, expected, handed, shortfall, status, trimmedRemarks);
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Computed figures and target status for one handover confirmation. */
    public record Evaluation(
        BigDecimal openingBalance,
        BigDecimal cashCollected,
        BigDecimal expected,
        BigDecimal cashHanded,
        BigDecimal shortfall,
        HandoverStatus status,
        String remarks
    ) {
    }
}
