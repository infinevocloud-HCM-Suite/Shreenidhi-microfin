package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure flat-interest calculator on a 360-day basis (30-day months, 12 months per year). */
public final class InterestCalculator {

    private static final int MONTHLY_RATE_SCALE = 8;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private InterestCalculator() {
    }

    /** Computes flat interest and total receivable rounded once HALF_UP to paise. */
    public static InterestResult flat(BigDecimal principal, BigDecimal rate, RateBasis basis, int tenureMonths) {
        if (principal == null || principal.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("principal must be positive");
        }
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("rate must be positive");
        }
        if (tenureMonths <= 0) {
            throw new IllegalArgumentException("tenureMonths must be positive");
        }
        if (basis == null) {
            throw new IllegalArgumentException("basis must not be null");
        }

        BigDecimal monthly = monthlyRate(rate, basis);
        // Divide by exact 100 before a single HALF_UP paise rounding at the end (T-09 rule 1).
        BigDecimal unscaledInterest = principal
            .multiply(monthly)
            .multiply(BigDecimal.valueOf(tenureMonths))
            .divide(ONE_HUNDRED);
        BigDecimal totalInterest = Money.scale(unscaledInterest);
        BigDecimal totalReceivable = Money.scale(principal.add(totalInterest));
        return new InterestResult(monthly, totalInterest, totalReceivable);
    }

    /** Converts monthly or annual interest rate to a scale-8 monthly percentage. */
    public static BigDecimal monthlyRate(BigDecimal rate, RateBasis basis) {
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("rate must be positive");
        }
        if (basis == null) {
            throw new IllegalArgumentException("basis must not be null");
        }
        return switch (basis) {
            case MONTHLY -> rate.setScale(MONTHLY_RATE_SCALE, RoundingMode.HALF_UP);
            case ANNUAL -> rate.divide(TWELVE, MONTHLY_RATE_SCALE, RoundingMode.HALF_UP);
        };
    }
}
