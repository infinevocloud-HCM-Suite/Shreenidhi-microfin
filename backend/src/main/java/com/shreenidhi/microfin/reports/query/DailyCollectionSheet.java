package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Locale;

/** Tabular sheet selector for {@code GET /api/reports/daily-collection/sheet} (T-26 rule 7). */
public enum DailyCollectionSheet {
    LOAN_DETAILS,
    MONTHLY_DUES,
    DEFAULTERS_TILL_DATE,
    PREVIOUS_MONTHS;

    public static DailyCollectionSheet parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("INVALID_FILTER", "sheet is required");
        }
        try {
            return DailyCollectionSheet.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported Daily Collection sheet: " + raw);
        }
    }
}
