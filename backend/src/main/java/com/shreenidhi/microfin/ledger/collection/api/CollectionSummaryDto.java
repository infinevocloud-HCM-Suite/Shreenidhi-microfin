package com.shreenidhi.microfin.ledger.collection.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Top summary totals and counts for the Collection screen across all matching scoped loans (T-20 rule 8). */
public record CollectionSummaryDto(
    LocalDate date,
    BigDecimal todayEmiDue,
    BigDecimal overdueEarlierDue,
    BigDecimal penaltyDue,
    BigDecimal totalDue,
    BigDecimal collectedToday,
    BigDecimal priorDayReversedTodayAmount,
    BigDecimal reversedTodayAmount,
    BigDecimal netMovementToday,
    BigDecimal cashCollectedByMeToday,
    long loansDueCount,
    long loansCollectedTodayCount,
    long loansPendingCount
) {
}
