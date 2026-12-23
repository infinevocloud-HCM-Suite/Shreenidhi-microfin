package com.shreenidhi.microfin.reports.export;

import java.util.List;

/** Single tabular row for export; {@code level == 0} is a main row and {@code level == 1} is an indented sub-row. */
public record ExportRow(int level, List<Object> cells) {
}
