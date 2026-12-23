package com.shreenidhi.microfin.reports.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import org.junit.jupiter.api.Test;

/** Unit tests (U8) for {@link CellSanitizer} and {@link ExportFormat}. */
class CellSanitizerTest {

    @Test // U8
    void prefixesDangerousFormulaCharactersAndPreservesSafeText() {
        assertThat(CellSanitizer.text(null)).isEmpty();
        assertThat(CellSanitizer.text("")).isEmpty();
        assertThat(CellSanitizer.text("=SUM(A1:A2)")).isEqualTo("'=SUM(A1:A2)");
        assertThat(CellSanitizer.text("+cmd|' /C calc'")).isEqualTo("'+cmd|' /C calc'");
        assertThat(CellSanitizer.text("-100")).isEqualTo("'-100");
        assertThat(CellSanitizer.text("@SUM(1,2)")).isEqualTo("'@SUM(1,2)");
        assertThat(CellSanitizer.text("\tbad")).isEqualTo("'\tbad");
        assertThat(CellSanitizer.text("\rbad")).isEqualTo("'\rbad");
        assertThat(CellSanitizer.text("LN-0001")).isEqualTo("LN-0001");
        assertThat(CellSanitizer.text("Ramesh Kumar")).isEqualTo("Ramesh Kumar");
    }

    @Test // U8
    void sanitizesFilenameAndParsesFormats() {
        assertThat(CellSanitizer.filename("LN/2026\\01 \"test\" 'x'")).isEqualTo("LN-2026-01--test---x-");
        assertThat(CellSanitizer.filename(null)).isEqualTo("export");
        assertThat(ExportFormat.parse("xlsx")).isEqualTo(ExportFormat.XLSX);
        assertThat(ExportFormat.parse(" PDF ")).isEqualTo(ExportFormat.PDF);
        assertThatThrownBy(() -> ExportFormat.parse("csv"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("INVALID_FILTER");
    }
}

