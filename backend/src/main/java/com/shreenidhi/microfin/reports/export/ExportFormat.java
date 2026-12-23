package com.shreenidhi.microfin.reports.export;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Locale;

/** Supported export output formats for list and statement downloads. */
public enum ExportFormat {
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
    PDF("application/pdf", "pdf");

    private final String contentType;
    private final String extension;

    ExportFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public static ExportFormat parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("INVALID_FILTER", "Export format is required (XLSX or PDF)");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (ExportFormat format : values()) {
            if (format.name().equals(normalized)) {
                return format;
            }
        }
        throw new RuleViolationException("INVALID_FILTER", "Unsupported export format: " + raw);
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }
}
