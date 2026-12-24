package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.reports.ReportCode;
import com.shreenidhi.microfin.reports.schedule.ScheduleFrequency;
import com.shreenidhi.microfin.reports.schedule.SchedulePeriod;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Response representation of a report schedule (T-26 rule 13). */
public record ReportScheduleDto(
    Long id,
    ReportCode reportCode,
    LoanType loanType,
    Long branchId,
    String branchName,
    ScheduleFrequency frequency,
    String runTime,
    String dayOfWeek,
    Integer dayOfMonth,
    List<String> recipients,
    SchedulePeriod period,
    Integer minDaysOverdue,
    Integer maxDaysOverdue,
    BigDecimal minOverdueAmount,
    boolean active,
    LocalDateTime lastRunAt,
    LocalDateTime nextRunAt,
    int retryCount,
    Long version
) {
}
