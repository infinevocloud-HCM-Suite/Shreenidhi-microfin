package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Legacy "one-time" interest: both legacy loan books charged interest = principal x rate / 100 once, whatever the
 * tenure, and stored no rate basis. The new ledger has only MONTHLY and ANNUAL bases, so a migrated loan is
 * expressed as the basis and rate that reproduce the stored legacy interest to the paisa through
 * {@link InterestCalculator#flat}. When no basis reproduces it exactly, nothing is guessed (T-45 rule 9) and the
 * caller lists the loan instead.
 */
public final class LegacyFlatInterest {

    /** Rate columns are DECIMAL(9,4). */
    static final int RATE_SCALE = 4;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    private LegacyFlatInterest() {
    }

    /**
     * The rate and basis stored on the new application and loan. {@code legacyRate} is set only when the rate was
     * converted (case 2), so the caller can list the original; it is null when the stored rate was kept as is.
     */
    public record Terms(BigDecimal rate, RateBasis basis, BigDecimal legacyRate) {
    }

    /**
     * Returns the ANNUAL (preferred) or MONTHLY terms whose flat interest equals {@code storedInterest} exactly,
     * or {@code null} when neither does or an input is missing.
     */
    public static Terms resolve(BigDecimal principal, BigDecimal legacyRate, Integer tenureMonths, BigDecimal storedInterest) {
        if (principal == null || principal.compareTo(BigDecimal.ZERO) <= 0
            || legacyRate == null || legacyRate.compareTo(BigDecimal.ZERO) <= 0
            || tenureMonths == null || tenureMonths < 1
            || storedInterest == null || storedInterest.compareTo(BigDecimal.ZERO) < 0) {
            return null;
        }
        BigDecimal target = Money.scale(storedInterest);
        BigDecimal months = BigDecimal.valueOf(tenureMonths);
        // 1. The stored rate already is a monthly or an annual rate (T-14 rule 16 as first approved).
        if (reproduces(principal, legacyRate, RateBasis.MONTHLY, tenureMonths, target)) {
            return new Terms(legacyRate, RateBasis.MONTHLY, null);
        }
        if (reproduces(principal, legacyRate, RateBasis.ANNUAL, tenureMonths, target)) {
            return new Terms(legacyRate, RateBasis.ANNUAL, null);
        }
        // 2. One-time rate for the whole term spread over the tenure: annual = rate x 12 / tenure, monthly = rate / tenure.
        BigDecimal annual = legacyRate.multiply(TWELVE).divide(months, RATE_SCALE, RoundingMode.HALF_UP);
        if (reproduces(principal, annual, RateBasis.ANNUAL, tenureMonths, target)) {
            return new Terms(annual, RateBasis.ANNUAL, legacyRate);
        }
        BigDecimal monthly = legacyRate.divide(months, RATE_SCALE, RoundingMode.HALF_UP);
        if (reproduces(principal, monthly, RateBasis.MONTHLY, tenureMonths, target)) {
            return new Terms(monthly, RateBasis.MONTHLY, legacyRate);
        }
        return null;
    }

    private static boolean reproduces(BigDecimal principal, BigDecimal rate, RateBasis basis, int tenure, BigDecimal target) {
        if (rate.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        return InterestCalculator.flat(principal, rate, basis, tenure).totalInterest().compareTo(target) == 0;
    }
}
