package com.shreenidhi.microfin.reports.export;

import java.util.List;

/** Format-neutral report document written by {@link ReportExporter}. */
public record ExportDocument(
    String title,
    String workspaceLabel,
    boolean landscape,
    List<ExportSheet> sheets
) {
}
