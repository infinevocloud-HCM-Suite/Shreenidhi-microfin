package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.util.List;

/** Paginated response and totals for {@code GET /api/reports/overdue-emi} (T-26 rule 8). */
public record OverdueEmiResponse(
    List<OverdueEmiRow> rows,
    int page,
    int size,
    long totalRows,
    Totals totals
) {

    /** Aggregate receivable totals across all matching overdue loans. */
    public record Totals(
        BigDecimal overdueAmount,
        BigDecimal penaltyDue,
        BigDecimal totalReceivable,
        long loans
    ) {
    }
}
