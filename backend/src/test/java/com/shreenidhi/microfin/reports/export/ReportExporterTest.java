package com.shreenidhi.microfin.reports.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Unit tests (U9) for {@link ReportExporter} covering PDF IST timestamp/rupee rendering and streaming XLSX. */
class ReportExporterTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-22T05:00:00Z"), ZoneOffset.UTC);

    @Test // U9
    void pdfHeaderUsesIstTimestampAndRendersRupeeGlyph() throws Exception {
        ReportExporter exporter = new ReportExporter(FIXED_CLOCK);
        ExportDocument doc = new ExportDocument(
            "Loan Accounts",
            "Business",
            List.of("Branch: All"),
            false,
            List.of(new ExportSheet(
                "Summary",
                List.of(
                    new ExportColumn("Item", ColumnKind.TEXT, 20),
                    new ExportColumn("Amount (₹)", ColumnKind.MONEY, 16)),
                sink -> sink.accept(new ExportRow(0, List.of("₹1,500.00 balance", new BigDecimal("1500.00")))),
                null)));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        exporter.write(ExportFormat.PDF, doc, out);
        byte[] bytes = out.toByteArray();
        assertThat(new String(bytes, 0, 5)).isEqualTo("%PDF-");

        try (PdfReader reader = new PdfReader(bytes)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Shreenidhi Finance");
            assertThat(text).contains("Branch: All");
            assertThat(text).contains("Generated 22-12-2026 10:30 IST");
            assertThat(text).contains("Page 1 of 1");
            assertThat(text).contains("₹");
        }
    }

    @Test // U9
    void xlsxFormatsMoneyDateIndentFooterAndStreamsSixThousandRows() throws Exception {
        ReportExporter exporter = new ReportExporter(FIXED_CLOCK);
        List<ExportColumn> cols = List.of(
            new ExportColumn("Ref", ColumnKind.TEXT, 14),
            new ExportColumn("Date", ColumnKind.DATE, 12),
            new ExportColumn("Amount", ColumnKind.MONEY, 14),
            new ExportColumn("Seq", ColumnKind.INTEGER, 8));

        AtomicInteger generated = new AtomicInteger();
        ExportSheet bigSheet = new ExportSheet(
            "Loan Accounts",
            cols,
            sink -> {
                sink.accept(new ExportRow(0, List.of("=EVIL", LocalDate.of(2026, 12, 22), new BigDecimal("12345.50"), 1)));
                sink.accept(new ExportRow(1, List.of("SubRow", LocalDate.of(2026, 12, 23), new BigDecimal("45.00"), 2)));
                generated.set(2);
                for (int i = 2; i < 6_000; i++) {
                    sink.accept(new ExportRow(0, List.of(
                        "LN-" + i, LocalDate.of(2026, 12, 22), new BigDecimal("100.00"), i + 1)));
                    generated.incrementAndGet();
                }
            },
            new ExportRow(0, List.of("Totals", "", new BigDecimal("612390.50"), 6000)));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        exporter.write(ExportFormat.XLSX, new ExportDocument("Big Export", "Business", true, List.of(bigSheet)), out);
        assertThat(generated.get()).isEqualTo(6_000);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Shreenidhi Finance");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("Big Export — Business");
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).isEqualTo("Generated 22-12-2026 10:30 IST");
            assertThat(sheet.getLastRowNum()).isEqualTo(6_005); // 4 letterhead + 1 header + 6000 rows + 1 footer

            Row r1 = sheet.getRow(5);
            assertThat(r1.getCell(0).getStringCellValue()).isEqualTo("'=EVIL");
            assertThat(r1.getCell(1).getCellStyle().getDataFormatString()).isEqualTo("dd-MM-yyyy");
            Cell moneyCell = r1.getCell(2);
            assertThat(moneyCell.getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(moneyCell.getNumericCellValue()).isEqualTo(12345.50d);
            assertThat(moneyCell.getCellStyle().getDataFormatString()).isEqualTo("#,##,##0.00");

            Row subRow = sheet.getRow(6);
            assertThat(subRow.getCell(0).getCellStyle().getIndention()).isGreaterThan((short) 0);

            Row footerRow = sheet.getRow(6_005);
            assertThat(footerRow.getCell(0).getStringCellValue()).isEqualTo("Totals");
            assertThat(footerRow.getCell(2).getNumericCellValue()).isEqualTo(612390.50d);
        }
    }
}

