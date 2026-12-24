package com.shreenidhi.microfin.reports.export;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/** Streaming SXSSF Excel writer used internally by {@link ReportExporter}. */
final class ExcelDocumentWriter {

    private static final int WINDOW_SIZE = 100;
    private static final int MAX_SHEET_NAME_LENGTH = 31;
    private static final int HEADER_ROW_INDEX = 4;
    private static final DateTimeFormatter GENERATED_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    private ExcelDocumentWriter() {
    }

    static void write(ExportDocument doc, LocalDateTime generatedAt, OutputStream out) throws IOException {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW_SIZE)) {
            try {
                Styles styles = createStyles(workbook);
                int sheetIdx = 0;
                for (ExportSheet spec : doc.sheets()) {
                    sheetIdx++;
                    writeSheet(workbook, doc, generatedAt, spec, styles, sheetIdx);
                }
                workbook.write(out);
            } finally {
                workbook.dispose();
            }
        }
    }

    private static void writeSheet(
        SXSSFWorkbook workbook,
        ExportDocument doc,
        LocalDateTime generatedAt,
        ExportSheet spec,
        Styles styles,
        int index
    ) {
        String sheetName = sanitizeSheetName(spec.name(), index);
        Sheet sheet = workbook.createSheet(sheetName);
        List<ExportColumn> columns = spec.columns();

        for (int i = 0; i < columns.size(); i++) {
            int widthChars = Math.max(12, Math.min(48, columns.get(i).pdfWidth() * 2 + 6));
            sheet.setColumnWidth(i, widthChars * 256);
        }

        // L5 letterhead rows 1–4 above frozen column header row 5 (T-26 rule 11)
        Row r0 = sheet.createRow(0);
        Cell orgCell = r0.createCell(0);
        orgCell.setCellValue("Shreenidhi Finance");
        orgCell.setCellStyle(styles.textFooter());

        Row r1 = sheet.createRow(1);
        String titleLine = doc.workspaceLabel() != null && !doc.workspaceLabel().isBlank()
            ? doc.title() + " — " + doc.workspaceLabel()
            : doc.title();
        Cell titleCell = r1.createCell(0);
        titleCell.setCellValue(CellSanitizer.text(titleLine));
        titleCell.setCellStyle(styles.textFooter());

        Row r2 = sheet.createRow(2);
        String filterText = doc.headerLines().stream()
            .filter(s -> s != null && !s.isBlank())
            .collect(Collectors.joining(" · "));
        r2.createCell(0).setCellValue(CellSanitizer.text(filterText));

        Row r3 = sheet.createRow(3);
        r3.createCell(0).setCellValue("Generated " + generatedAt.format(GENERATED_FMT) + " IST");

        sheet.createFreezePane(0, HEADER_ROW_INDEX + 1);

        int[] rowCursor = {HEADER_ROW_INDEX};
        Row header = sheet.createRow(rowCursor[0]++);
        for (int c = 0; c < columns.size(); c++) {
            Cell cell = header.createCell(c);
            cell.setCellValue(CellSanitizer.text(columns.get(c).header()));
            cell.setCellStyle(styles.header());
        }

        spec.rows().forEach(exportRow -> {
            Row row = sheet.createRow(rowCursor[0]++);
            writeCells(row, columns, exportRow, false, styles);
        });

        if (spec.footer() != null) {
            Row footer = sheet.createRow(rowCursor[0]++);
            writeCells(footer, columns, spec.footer(), true, styles);
        }
    }

    private static void writeCells(
        Row row,
        List<ExportColumn> columns,
        ExportRow exportRow,
        boolean footer,
        Styles styles
    ) {
        boolean indented = !footer && exportRow.level() > 0;
        List<Object> values = exportRow.cells();
        for (int c = 0; c < columns.size(); c++) {
            ExportColumn col = columns.get(c);
            Object val = c < values.size() ? values.get(c) : null;
            Cell cell = row.createCell(c);
            writeCell(cell, col.kind(), val, footer, indented, styles);
        }
    }

    private static void writeCell(
        Cell cell,
        ColumnKind kind,
        Object val,
        boolean footer,
        boolean indented,
        Styles styles
    ) {
        switch (kind) {
            case MONEY -> {
                cell.setCellStyle(footer ? styles.moneyFooter() : (indented ? styles.moneyIndented() : styles.money()));
                if (val instanceof BigDecimal bd) {
                    cell.setCellValue(bd.doubleValue());
                } else if (val instanceof Number num) {
                    cell.setCellValue(num.doubleValue());
                }
            }
            case INTEGER -> {
                cell.setCellStyle(footer ? styles.intFooter() : (indented ? styles.intIndented() : styles.integer()));
                if (val instanceof Number num) {
                    cell.setCellValue(num.longValue());
                }
            }
            case DATE -> {
                cell.setCellStyle(footer ? styles.dateFooter() : (indented ? styles.dateIndented() : styles.date()));
                if (val instanceof LocalDate ld) {
                    cell.setCellValue(ld);
                } else if (val instanceof LocalDateTime ldt) {
                    cell.setCellStyle(styles.dateTime());
                    cell.setCellValue(ldt);
                } else if (val != null) {
                    cell.setCellValue(CellSanitizer.text(val.toString()));
                }
            }
            case TEXT -> {
                cell.setCellStyle(footer ? styles.textFooter() : (indented ? styles.textIndented() : styles.text()));
                if (val != null) {
                    cell.setCellValue(CellSanitizer.text(val.toString()));
                }
            }
        }
    }

    private static String sanitizeSheetName(String raw, int fallbackIndex) {
        if (raw == null || raw.isBlank()) {
            return "Sheet" + fallbackIndex;
        }
        String cleaned = raw.replaceAll("[:\\\\/?*\\[\\]]", " ").trim();
        if (cleaned.isEmpty()) {
            return "Sheet" + fallbackIndex;
        }
        return cleaned.length() > MAX_SHEET_NAME_LENGTH
            ? cleaned.substring(0, MAX_SHEET_NAME_LENGTH)
            : cleaned;
    }

    private static Styles createStyles(SXSSFWorkbook wb) {
        DataFormat format = wb.createDataFormat();
        short moneyFmt = format.getFormat("#,##,##0.00");
        short intFmt = format.getFormat("#,##0");
        short dateFmt = format.getFormat("dd-MM-yyyy");

        Font bold = wb.createFont();
        bold.setBold(true);

        CellStyle header = wb.createCellStyle();
        header.setFont(bold);
        header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        CellStyle text = wb.createCellStyle();
        CellStyle textIndented = wb.createCellStyle();
        textIndented.setIndention((short) 2);
        CellStyle textFooter = wb.createCellStyle();
        textFooter.setFont(bold);

        CellStyle money = wb.createCellStyle();
        money.setDataFormat(moneyFmt);
        money.setAlignment(HorizontalAlignment.RIGHT);
        CellStyle moneyIndented = wb.createCellStyle();
        moneyIndented.setDataFormat(moneyFmt);
        moneyIndented.setAlignment(HorizontalAlignment.RIGHT);
        moneyIndented.setIndention((short) 2);
        CellStyle moneyFooter = wb.createCellStyle();
        moneyFooter.setDataFormat(moneyFmt);
        moneyFooter.setAlignment(HorizontalAlignment.RIGHT);
        moneyFooter.setFont(bold);

        CellStyle integer = wb.createCellStyle();
        integer.setDataFormat(intFmt);
        integer.setAlignment(HorizontalAlignment.RIGHT);
        CellStyle intIndented = wb.createCellStyle();
        intIndented.setDataFormat(intFmt);
        intIndented.setAlignment(HorizontalAlignment.RIGHT);
        intIndented.setIndention((short) 2);
        CellStyle intFooter = wb.createCellStyle();
        intFooter.setDataFormat(intFmt);
        intFooter.setAlignment(HorizontalAlignment.RIGHT);
        intFooter.setFont(bold);

        CellStyle date = wb.createCellStyle();
        date.setDataFormat(dateFmt);
        CellStyle dateIndented = wb.createCellStyle();
        dateIndented.setDataFormat(dateFmt);
        dateIndented.setIndention((short) 2);
        CellStyle dateFooter = wb.createCellStyle();
        dateFooter.setDataFormat(dateFmt);
        dateFooter.setFont(bold);
        CellStyle dateTime = wb.createCellStyle();
        dateTime.setDataFormat(format.getFormat("dd-MM-yyyy hh:mm"));

        return new Styles(
            header, text, textIndented, textFooter,
            money, moneyIndented, moneyFooter,
            integer, intIndented, intFooter,
            date, dateIndented, dateFooter, dateTime);
    }

    private record Styles(
        CellStyle header,
        CellStyle text,
        CellStyle textIndented,
        CellStyle textFooter,
        CellStyle money,
        CellStyle moneyIndented,
        CellStyle moneyFooter,
        CellStyle integer,
        CellStyle intIndented,
        CellStyle intFooter,
        CellStyle date,
        CellStyle dateIndented,
        CellStyle dateFooter,
        CellStyle dateTime
    ) {
    }
}
