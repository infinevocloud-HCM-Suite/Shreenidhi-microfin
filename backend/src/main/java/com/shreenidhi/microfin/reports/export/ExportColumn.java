package com.shreenidhi.microfin.reports.export;

/** Column descriptor shared across XLSX and PDF export renderers. */
public record ExportColumn(String header, ColumnKind kind, int pdfWidth) {
}
