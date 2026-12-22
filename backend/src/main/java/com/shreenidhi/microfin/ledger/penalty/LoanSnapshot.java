package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Pure loan fields read by {@link PenaltyPlanner}. */
public record LoanSnapshot(
    Long id,
    LoanStatus status,
    LocalDate startDate,
    LocalDate endDate,
    LocalDate penaltyStartDate,
    BigDecimal instalmentAmount,
    Long productId
) {
}
