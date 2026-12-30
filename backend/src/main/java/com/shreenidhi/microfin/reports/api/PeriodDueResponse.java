package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Paginated response and totals for {@code GET /api/reports/period-due} (T-55). */
public record PeriodDueResponse(
    LocalDate from,
    LocalDate to,
    List<PeriodDueRow> rows,
    int page,
    int size,
    long totalRows,
    Totals totals
) {

    /** Aggregate totals across all matching instalments in the requested period. */
    public record Totals(
        long instalments,
        long loans,
        BigDecimal principalDue,
        BigDecimal interestDue,
        BigDecimal amountDue,
        BigDecimal paidAmount,
        BigDecimal balanceDue
    ) {
    }
}
