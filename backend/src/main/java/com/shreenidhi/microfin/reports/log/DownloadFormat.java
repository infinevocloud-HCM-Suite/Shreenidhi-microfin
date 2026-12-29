package com.shreenidhi.microfin.reports.log;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Locale;

/** Delivery / viewing channel recorded in {@code sn_core.report_download_log}. */
public enum DownloadFormat {
    SCREEN,
    XLSX,
    PDF,
    EMAIL;

    public static DownloadFormat parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("INVALID_FILTER", "format is required");
        }
        try {
            return DownloadFormat.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported format: " + raw);
        }
    }
}
