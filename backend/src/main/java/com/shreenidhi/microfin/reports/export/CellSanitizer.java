package com.shreenidhi.microfin.reports.export;

/** Formula-injection and filename sanitization helpers for exported files. */
public final class CellSanitizer {

    private CellSanitizer() {
    }

    public static String text(String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.isEmpty()) {
            return "";
        }
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + raw;
        }
        return raw;
    }

    public static String filename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "export";
        }
        return raw.trim().replaceAll("[/\\\\\"'\\s]", "-");
    }
}
