package com.shreenidhi.microfin.reports.export;

import jakarta.servlet.http.HttpServletResponse;

/** HTTP download header helper for {@link ReportExporter} responses. */
public final class ExportResponses {

    private ExportResponses() {
    }

    public static void prepare(HttpServletResponse response, ExportFormat format, String baseName) {
        String safeName = CellSanitizer.filename(baseName);
        response.setContentType(format.contentType());
        response.setHeader(
            "Content-Disposition",
            "attachment; filename=\"" + safeName + "." + format.extension() + "\"");
        response.setHeader("Cache-Control", "no-store");
    }
}
