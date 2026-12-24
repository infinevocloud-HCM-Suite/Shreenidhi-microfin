package com.shreenidhi.microfin.reports.query;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Efficiency % calculation (T-26 rule 4). */
public final class EfficiencyCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100.0");
    private static final BigDecimal ZERO = new BigDecimal("0.0");

    private EfficiencyCalculator() {
    }

    /**
     * Computes {@code min(100, collected / expected * 100)} scaled to 1 decimal {@code HALF_UP},
     * never below 0, or {@code null} when {@code expected <= 0}.
     */
    public static BigDecimal calculate(BigDecimal collected, BigDecimal expected) {
        if (expected == null || expected.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        if (collected == null || collected.compareTo(BigDecimal.ZERO) <= 0) {
            return ZERO;
        }
        BigDecimal pct = collected.multiply(BigDecimal.valueOf(100))
            .divide(expected, 1, RoundingMode.HALF_UP);
        if (pct.compareTo(HUNDRED) > 0) {
            return HUNDRED;
        }
        if (pct.compareTo(ZERO) < 0) {
            return ZERO;
        }
        return pct;
    }
}
