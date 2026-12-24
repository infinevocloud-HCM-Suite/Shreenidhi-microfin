package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Dynamic month-column sheet payload for Monthly Dues, Defaulters Till Date, and Previous Months Defaulters
 * (T-26 rule 7).
 */
public record MonthlyDuesSheet(
    List<String> months,
    List<MonthlyDuesRow> rows,
    Map<String, BigDecimal> totals,
    BigDecimal penaltyDueTotal,
    BigDecimal grandTotal,
    int page,
    int size,
    long totalRows
) {

    /** Single loan row across displayed {@code months} buckets. */
    public record MonthlyDuesRow(
        Long loanId,
        String loanNumber,
        String borrowerName,
        Map<String, BigDecimal> dues,
        BigDecimal penaltyDue,
        BigDecimal total
    ) {
    }
}
