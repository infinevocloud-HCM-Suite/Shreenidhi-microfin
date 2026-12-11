package com.shreenidhi.microfin.ledger.schedule;

import java.math.BigDecimal;

/** Output of {@link InterestCalculator#flat}: scale-8 monthly rate and scale-2 totals. */
public record InterestResult(
    BigDecimal monthlyRate,
    BigDecimal totalInterest,
    BigDecimal totalReceivable
) {
}
