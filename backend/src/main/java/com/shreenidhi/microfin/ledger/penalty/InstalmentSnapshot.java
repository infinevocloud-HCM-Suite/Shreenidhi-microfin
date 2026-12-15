package com.shreenidhi.microfin.ledger.penalty;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Function;

/** Pure instalment fields and as-at paid lookup read by {@link PenaltyPlanner}. */
public record InstalmentSnapshot(
    Long id,
    int seqNo,
    LocalDate dueDate,
    BigDecimal amountDue,
    Function<LocalDate, BigDecimal> paidAsAtLookup
) {
    public BigDecimal paidAsAt(LocalDate date) {
        BigDecimal paid = paidAsAtLookup.apply(date);
        return paid == null ? BigDecimal.ZERO : paid;
    }
}
