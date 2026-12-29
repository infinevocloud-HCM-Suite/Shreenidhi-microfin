package com.shreenidhi.microfin.reports.export;

import java.util.List;

/** Format-neutral report document written by {@link ReportExporter}. */
public record ExportDocument(
    String title,
    String workspaceLabel,
    List<String> headerLines,
    boolean landscape,
    List<ExportSheet> sheets
) {

    public ExportDocument {
        headerLines = headerLines == null ? List.of() : List.copyOf(headerLines);
        sheets = sheets == null ? List.of() : List.copyOf(sheets);
    }

    public ExportDocument(
        String title,
        String workspaceLabel,
        boolean landscape,
        List<ExportSheet> sheets
    ) {
        this(title, workspaceLabel, List.of(), landscape, sheets);
    }
}
