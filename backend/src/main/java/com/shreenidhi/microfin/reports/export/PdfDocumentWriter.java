package com.shreenidhi.microfin.reports.export;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;

/** OpenPDF writer using bundled NotoSans Unicode TTF so the rupee symbol renders cleanly. */
final class PdfDocumentWriter {

    private static final String FONT_PATH = "fonts/NotoSans-Regular.ttf";
    private static final String LOGO_PATH = "branding/logo.png";
    private static final int FLUSH_ROWS = 200;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter GENERATED_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    private static final byte[] FONT_BYTES = loadFontBytes();

    private PdfDocumentWriter() {
    }

    static void write(ExportDocument doc, LocalDateTime generatedAt, OutputStream out) throws IOException {
        try {
            BaseFont baseFont = BaseFont.createFont(
                "NotoSans-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED, BaseFont.CACHED, FONT_BYTES, null);
            Font orgFont = new Font(baseFont, 12f, Font.BOLD);
            Font titleFont = new Font(baseFont, 10f, Font.BOLD);
            Font metaFont = new Font(baseFont, 8.5f, Font.NORMAL, new Color(90, 90, 90));
            Font sectionFont = new Font(baseFont, 9.5f, Font.BOLD);
            Font headerFont = new Font(baseFont, 7.5f, Font.BOLD);
            Font bodyFont = new Font(baseFont, 7.5f, Font.NORMAL);
            Font subFont = new Font(baseFont, 7f, Font.NORMAL, new Color(75, 75, 75));
            Font footerFont = new Font(baseFont, 7.5f, Font.BOLD);

            Document pdfDoc = new Document(doc.landscape() ? PageSize.A4.rotate() : PageSize.A4, 24f, 24f, 26f, 34f);
            PdfWriter writer = PdfWriter.getInstance(pdfDoc, out);
            writer.setPageEvent(new PageNumberEvent(baseFont));
            writer.setCloseStream(false);
            pdfDoc.open();

            addOptionalLogo(pdfDoc);
            pdfDoc.add(new Paragraph("Shreenidhi Finance", orgFont));
            String titleLine = doc.workspaceLabel() != null && !doc.workspaceLabel().isBlank()
                ? doc.title() + " — " + doc.workspaceLabel()
                : doc.title();
            pdfDoc.add(new Paragraph(titleLine, titleFont));
            for (String line : doc.headerLines()) {
                if (line != null && !line.isBlank()) {
                    pdfDoc.add(new Paragraph(line, metaFont));
                }
            }
            Paragraph gen = new Paragraph("Generated " + generatedAt.format(GENERATED_FMT) + " IST", metaFont);
            gen.setSpacingAfter(8f);
            pdfDoc.add(gen);

            for (ExportSheet sheet : doc.sheets()) {
                Paragraph sec = new Paragraph(sheet.name(), sectionFont);
                sec.setSpacingBefore(6f);
                sec.setSpacingAfter(4f);
                pdfDoc.add(sec);

                List<ExportColumn> columns = sheet.columns();
                PdfPTable table = new PdfPTable(columns.size());
                table.setWidthPercentage(100f);
                float[] widths = new float[columns.size()];
                for (int i = 0; i < columns.size(); i++) {
                    widths[i] = Math.max(4, columns.get(i).pdfWidth());
                }
                table.setWidths(widths);
                table.setHeaderRows(1);

                for (ExportColumn col : columns) {
                    PdfPCell cell = new PdfPCell(new Phrase(col.header(), headerFont));
                    cell.setBackgroundColor(new Color(238, 238, 238));
                    cell.setPadding(4f);
                    cell.setHorizontalAlignment(isNumeric(col.kind()) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                    table.addCell(cell);
                }

                // Incomplete table: every FLUSH_ROWS rows the finished rows are written to the stream and dropped,
                // so a large list is streamed instead of held in memory (rule 8).
                table.setComplete(false);
                int[] pending = {0};
                sheet.rows().forEach(row -> {
                    addRow(table, columns, row, false, bodyFont, subFont);
                    if (++pending[0] >= FLUSH_ROWS) {
                        flush(pdfDoc, table);
                        pending[0] = 0;
                    }
                });

                if (sheet.footer() != null) {
                    addRow(table, columns, sheet.footer(), true, footerFont, footerFont);
                }

                table.setComplete(true);
                pdfDoc.add(table);
            }

            pdfDoc.close();
        } catch (DocumentException ex) {
            throw new IOException("Failed to write PDF export", ex);
        }
    }

    private static void flush(Document pdfDoc, PdfPTable table) {
        try {
            pdfDoc.add(table);
        } catch (DocumentException ex) {
            throw new IllegalStateException("Failed to write PDF export rows", ex);
        }
    }

    private static void addRow(
        PdfPTable table,
        List<ExportColumn> columns,
        ExportRow exportRow,
        boolean footer,
        Font mainFont,
        Font subFont
    ) {
        boolean indented = !footer && exportRow.level() > 0;
        Font font = indented ? subFont : mainFont;
        List<Object> values = exportRow.cells();
        for (int c = 0; c < columns.size(); c++) {
            ExportColumn col = columns.get(c);
            Object val = c < values.size() ? values.get(c) : null;
            PdfPCell cell = new PdfPCell(new Phrase(formatValue(col.kind(), val), font));
            cell.setPadding(3.5f);
            if (indented && c == 0) {
                cell.setPaddingLeft(14f);
            }
            if (footer) {
                cell.setBackgroundColor(new Color(245, 245, 245));
            } else if (indented) {
                cell.setBackgroundColor(new Color(250, 250, 250));
            }
            cell.setHorizontalAlignment(isNumeric(col.kind()) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            table.addCell(cell);
        }
    }

    private static boolean isNumeric(ColumnKind kind) {
        return kind == ColumnKind.MONEY || kind == ColumnKind.INTEGER;
    }

    private static String formatValue(ColumnKind kind, Object val) {
        if (val == null) {
            return "";
        }
        return switch (kind) {
            case MONEY -> formatMoney(val);
            case INTEGER -> val instanceof Number n ? Long.toString(n.longValue()) : val.toString();
            case DATE -> formatDate(val);
            case TEXT -> val.toString();
        };
    }

    private static String formatMoney(Object val) {
        BigDecimal amount;
        if (val instanceof BigDecimal bd) {
            amount = bd;
        } else if (val instanceof Number n) {
            amount = BigDecimal.valueOf(n.doubleValue());
        } else {
            return val.toString();
        }
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"));
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        nf.setGroupingUsed(true);
        return nf.format(amount);
    }

    private static String formatDate(Object val) {
        if (val instanceof LocalDate ld) {
            return ld.format(DATE_FMT);
        }
        if (val instanceof LocalDateTime ldt) {
            return ldt.format(GENERATED_FMT);
        }
        return val.toString();
    }

    private static byte[] loadFontBytes() {
        ClassPathResource resource = new ClassPathResource(FONT_PATH);
        try (InputStream in = resource.getInputStream()) {
            return in.readAllBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Bundled PDF font missing at classpath:" + FONT_PATH, ex);
        }
    }

    private static void addOptionalLogo(Document pdfDoc) {
        ClassPathResource logo = new ClassPathResource(LOGO_PATH);
        if (!logo.exists()) {
            return;
        }
        try (InputStream in = logo.getInputStream()) {
            Image img = Image.getInstance(in.readAllBytes());
            img.scaleToFit(72f, 28f);
            img.setSpacingAfter(4f);
            pdfDoc.add(img);
        } catch (IOException | DocumentException ignored) {
            // optional letterhead image: skip if unreadable
        }
    }

    private static final class PageNumberEvent extends PdfPageEventHelper {
        private final BaseFont baseFont;
        private PdfTemplate total;

        private PageNumberEvent(BaseFont baseFont) {
            this.baseFont = baseFont;
        }

        @Override
        public void onOpenDocument(PdfWriter writer, Document document) {
            total = writer.getDirectContent().createTemplate(24f, 12f);
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            String text = "Page " + writer.getPageNumber() + " of ";
            float textWidth = baseFont.getWidthPoint(text, 7.5f);
            float x = document.right() - textWidth - 18f;
            float y = document.bottomMargin() - 16f;
            cb.saveState();
            cb.beginText();
            cb.setFontAndSize(baseFont, 7.5f);
            cb.setColorFill(new Color(90, 90, 90));
            cb.setTextMatrix(x, y);
            cb.showText(text);
            cb.endText();
            cb.addTemplate(total, x + textWidth, y);
            cb.restoreState();
        }

        @Override
        public void onCloseDocument(PdfWriter writer, Document document) {
            ColumnText.showTextAligned(
                total,
                Element.ALIGN_LEFT,
                new Phrase(Integer.toString(writer.getPageNumber() - 1), new Font(baseFont, 7.5f, Font.NORMAL, new Color(90, 90, 90))),
                0f, 0f, 0f);
        }
    }
}
