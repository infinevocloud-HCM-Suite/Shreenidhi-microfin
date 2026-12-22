package com.shreenidhi.microfin.reports.export;

import java.util.List;

/** One logical sheet (Excel tab / PDF section) in an {@link ExportDocument}. */
public record ExportSheet(
    String name,
    List<ExportColumn> columns,
    RowSource rows,
    ExportRow footer
) {
}
