package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Period collection KPI cards and loan counts for the Home dashboard (T-22 rule 7). */
public record CollectionCards(
    LocalDate from,
    LocalDate to,
    boolean scopeEmpty,
    BigDecimal expected,
    BigDecimal collected,
    BigDecimal penaltyCollected,
    BigDecimal totalCollected,
    BigDecimal efficiencyPercent,
    BigDecimal overdueAtEnd,
    long loansDue,
    long loansCollected,
    long loansPending,
    long receipts
) {
}

