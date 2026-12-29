package com.shreenidhi.microfin.reports.schedule;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shreenidhi.microfin.reports.ReportCode;
import java.math.BigDecimal;

/** Typed representation of {@code sn_core.report_schedule.filters_json} (T-26 rule 13). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ScheduleFilters(
    SchedulePeriod period,
    Integer minDaysOverdue,
    Integer maxDaysOverdue,
    BigDecimal minOverdueAmount
) {

    public SchedulePeriod effectivePeriod(ReportCode reportCode) {
        return period != null ? period : SchedulePeriod.defaultFor(reportCode);
    }
}
