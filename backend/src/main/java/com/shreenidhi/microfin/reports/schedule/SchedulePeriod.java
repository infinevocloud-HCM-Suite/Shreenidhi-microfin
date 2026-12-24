package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.reports.ReportCode;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Date-window preset stored inside {@code report_schedule.filters_json} (T-26 rule 13). */
public enum SchedulePeriod {
    RUN_DATE(EnumSet.of(ReportCode.DAILY_COLLECTION, ReportCode.OVERDUE_EMI)),
    PREVIOUS_DAY(EnumSet.of(ReportCode.DAILY_COLLECTION, ReportCode.OVERDUE_EMI)),
    MONTH_TO_DATE(EnumSet.of(ReportCode.LOAN_REPORT, ReportCode.AGENT_EFFICIENCY)),
    PREVIOUS_MONTH(EnumSet.of(ReportCode.LOAN_REPORT, ReportCode.AGENT_EFFICIENCY)),
    PREVIOUS_7_DAYS(EnumSet.of(ReportCode.LOAN_REPORT, ReportCode.AGENT_EFFICIENCY));

    private final Set<ReportCode> allowedReports;

    SchedulePeriod(Set<ReportCode> allowedReports) {
        this.allowedReports = EnumSet.copyOf(allowedReports);
    }

    public boolean isAllowedFor(ReportCode reportCode) {
        return reportCode != null && allowedReports.contains(reportCode);
    }

    public static SchedulePeriod defaultFor(ReportCode reportCode) {
        Objects.requireNonNull(reportCode, "reportCode must not be null");
        return switch (reportCode) {
            case DAILY_COLLECTION, OVERDUE_EMI -> RUN_DATE;
            case LOAN_REPORT, AGENT_EFFICIENCY -> MONTH_TO_DATE;
            default -> throw new RuleViolationException("VALIDATION_FAILED", "Report cannot be scheduled: " + reportCode);
        };
    }

    public static SchedulePeriod resolveFor(ReportCode reportCode, String raw) {
        if (raw == null || raw.isBlank()) {
            return defaultFor(reportCode);
        }
        SchedulePeriod parsed;
        try {
            parsed = SchedulePeriod.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("VALIDATION_FAILED", "Unsupported period: " + raw);
        }
        if (!parsed.isAllowedFor(reportCode)) {
            throw new RuleViolationException(
                "VALIDATION_FAILED",
                "Period " + parsed + " is not allowed for report " + reportCode);
        }
        return parsed;
    }

    /** Resolves concrete [from, to] dates for the given slot run date in IST. */
    public DateWindow resolveDates(LocalDate slotDate) {
        Objects.requireNonNull(slotDate, "slotDate must not be null");
        return switch (this) {
            case RUN_DATE -> new DateWindow(slotDate, slotDate);
            case PREVIOUS_DAY -> {
                LocalDate prev = slotDate.minusDays(1);
                yield new DateWindow(prev, prev);
            }
            case MONTH_TO_DATE -> new DateWindow(slotDate.withDayOfMonth(1), slotDate);
            case PREVIOUS_MONTH -> {
                LocalDate firstPrev = slotDate.minusMonths(1).withDayOfMonth(1);
                LocalDate lastPrev = firstPrev.withDayOfMonth(firstPrev.lengthOfMonth());
                yield new DateWindow(firstPrev, lastPrev);
            }
            case PREVIOUS_7_DAYS -> new DateWindow(slotDate.minusDays(6), slotDate);
        };
    }

    public record DateWindow(LocalDate from, LocalDate to) {
    }
}

