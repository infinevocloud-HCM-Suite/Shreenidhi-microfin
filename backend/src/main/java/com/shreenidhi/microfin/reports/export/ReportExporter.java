package com.shreenidhi.microfin.reports.export;

import com.shreenidhi.microfin.common.time.AppTime;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Format-neutral exporter streaming {@link ExportDocument} instances to XLSX or PDF. */
@Component
@RequiredArgsConstructor
public class ReportExporter {

    private final Clock clock;

    public void write(ExportFormat format, ExportDocument doc, OutputStream out) throws IOException {
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(doc, "doc must not be null");
        Objects.requireNonNull(out, "out must not be null");

        LocalDateTime generatedAt = AppTime.now(clock);
        switch (format) {
            case XLSX -> ExcelDocumentWriter.write(doc, generatedAt, out);
            case PDF -> PdfDocumentWriter.write(doc, generatedAt, out);
        }
    }
}
