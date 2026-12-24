package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Daily Collection summary totals and branch breakdown for {@code GET /api/reports/daily-collection} (T-26 rule 7). */
public record DailySummary(
    LocalDate asOf,
    BigDecimal fundsDeployed,
    BigDecimal totalCollected,
    BigDecimal outstanding,
    BigDecimal expectedToday,
    BigDecimal collectedToday,
    BigDecimal emiPaidToday,
    BigDecimal penaltyPaidToday,
    BigDecimal feePaidToday,
    BigDecimal otherPaidToday,
    BigDecimal overdue,
    BigDecimal advance,
    BigDecimal monthExpected,
    BigDecimal monthCollected,
    BigDecimal monthShortfall,
    BigDecimal efficiencyPercent,
    List<BranchDailySummary> branches
) {

    /** Per-branch slice of {@link DailySummary}. */
    public record BranchDailySummary(
        Long branchId,
        String branchName,
        BigDecimal fundsDeployed,
        BigDecimal totalCollected,
        BigDecimal outstanding,
        BigDecimal expectedToday,
        BigDecimal collectedToday,
        BigDecimal emiPaidToday,
        BigDecimal penaltyPaidToday,
        BigDecimal feePaidToday,
        BigDecimal otherPaidToday,
        BigDecimal overdue,
        BigDecimal advance,
        BigDecimal monthExpected,
        BigDecimal monthCollected,
        BigDecimal monthShortfall,
        BigDecimal efficiencyPercent
    ) {
    }
}
