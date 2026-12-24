package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Locale;

/** Recurrence cadence for a scheduled report ({@code sn_core.report_schedule}). */
public enum ScheduleFrequency {
    DAILY,
    WEEKLY,
    MONTHLY;

    public static ScheduleFrequency parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("VALIDATION_FAILED", "frequency is required");
        }
        try {
            return ScheduleFrequency.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("VALIDATION_FAILED", "Unsupported frequency: " + raw);
        }
    }
}

