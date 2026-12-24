package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.util.List;

/** Paginated response and aggregate totals for {@code GET /api/reports/loan} (T-26 rule 6). */
public record LoanReportResponse(
    List<LoanReportRow> rows,
    int page,
    int size,
    long totalRows,
    Totals totals
) {

    /** Totals computed across all matching rows, not only the current page. */
    public record Totals(
        BigDecimal disbursed,
        BigDecimal paid,
        BigDecimal outstanding,
        BigDecimal penaltyDue,
        BigDecimal overdue,
        BigDecimal advance
    ) {
    }
}
