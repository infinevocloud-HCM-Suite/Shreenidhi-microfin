package com.shreenidhi.microfin.ledger.penalty;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One penalty charge planned by {@link PenaltyPlanner} for a single loan run. */
public record PlannedCharge(
    Long installmentId,
    String periodKey,
    BigDecimal amount,
    LocalDate chargedOn,
    String reason,
    Long dpd
) {
}
