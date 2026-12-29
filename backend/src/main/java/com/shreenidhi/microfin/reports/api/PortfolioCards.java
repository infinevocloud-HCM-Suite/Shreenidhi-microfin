package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Snapshot portfolio KPI cards for open loans as of today (T-22 rule 6). */
public record PortfolioCards(
    LocalDate asOf,
    boolean scopeEmpty,
    long activeLoans,
    long inTenure,
    long tenureOver,
    BigDecimal fundsDeployed,
    BigDecimal outstanding,
    BigDecimal outstandingPrincipal,
    BigDecimal outstandingInterest,
    BigDecimal overdueAmount,
    long overdueLoans,
    BigDecimal penaltyDue
) {
}

