package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.util.List;

/** Request payload for creating or updating a report schedule (T-26 rule 13; workspace comes from token). */
public record ReportScheduleRequest(
    String reportCode,
    Long branchId,
    String frequency,
    String runTime,
    String dayOfWeek,
    Integer dayOfMonth,
    List<String> recipients,
    String period,
    Integer minDaysOverdue,
    Integer maxDaysOverdue,
    BigDecimal minOverdueAmount,
    Boolean active,
    Long version
) {
}
