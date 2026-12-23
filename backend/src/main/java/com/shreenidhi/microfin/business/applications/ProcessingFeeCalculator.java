package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.common.money.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Pure processing fee and GST calculation in {@code HALF_UP} scale 2 (spec §2 rule 2). */
public final class ProcessingFeeCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private ProcessingFeeCalculator() {
    }

    public static FeeBreakdown calculate(
        BigDecimal sanctionedAmount,
        BigDecimal feePercent,
        BigDecimal gstPercent
    ) {
        Objects.requireNonNull(sanctionedAmount, "sanctionedAmount must not be null");
        Objects.requireNonNull(feePercent, "feePercent must not be null");
        BigDecimal feeAmount = sanctionedAmount
            .multiply(feePercent)
            .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal gstAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (gstPercent != null && gstPercent.compareTo(BigDecimal.ZERO) > 0) {
            gstAmount = feeAmount
                .multiply(gstPercent)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        }
        BigDecimal totalDue = Money.scale(feeAmount.add(gstAmount));
        return new FeeBreakdown(Money.scale(feeAmount), Money.scale(gstAmount), totalDue);
    }

    public record FeeBreakdown(BigDecimal feeAmount, BigDecimal gstAmount, BigDecimal totalDue) {
    }
}
