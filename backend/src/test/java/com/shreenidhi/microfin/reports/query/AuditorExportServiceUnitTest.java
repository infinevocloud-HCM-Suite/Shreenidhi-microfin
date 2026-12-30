package com.shreenidhi.microfin.reports.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.reports.export.ExportFormat;
import com.shreenidhi.microfin.reports.query.AuditorExportService.LedgerAccountRow;
import com.shreenidhi.microfin.reports.query.AuditorExportService.TrialBalanceResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Unit tests for T-56 auditor export validation, trial balance math, and row caps (U1–U3). */
class AuditorExportServiceUnitTest {

    @Test // U1
    void rejectsInvalidFiltersAndEnums() {
        LocalDate today = LocalDate.of(2026, 12, 29);

        assertThatThrownBy(() -> ExportFormat.parse("CSV"))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(today, today.minusDays(1), today))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(today.minusDays(5), today.plusDays(1), today))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.validateLoanReportRange(today.minusDays(366), today, today))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        assertThatThrownBy(() -> AuditorExportService.parseEntryType("UNKNOWN_TYPE"))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        assertThatThrownBy(() -> ReportFilterValidator.parseStatus("BOGUS"))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");

        List<LedgerAccountRow> accounts = List.of(
            new LedgerAccountRow(1L, "1010", "Cash in hand", "ASSET"));
        assertThatThrownBy(() -> AuditorExportService.validateAccountCodeExists("9999", accounts))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "INVALID_FILTER");
    }

    @Test // U2
    void computesTrialBalanceNaturalBalancesAndRetainsZeroActivityAccounts() {
        List<LedgerAccountRow> accounts = List.of(
            new LedgerAccountRow(1L, "1010", "Cash in hand", "ASSET"),
            new LedgerAccountRow(2L, "1020", "Bank", "ASSET"),
            new LedgerAccountRow(3L, "2100", "Unearned interest", "LIABILITY"),
            new LedgerAccountRow(4L, "4010", "Interest income", "INCOME"),
            new LedgerAccountRow(5L, "5010", "Write-off expense", "EXPENSE")
        );

        Map<Long, BigDecimal> debits = Map.of(
            1L, new BigDecimal("1000.00"),
            5L, new BigDecimal("200.00")
        );
        Map<Long, BigDecimal> credits = Map.of(
            3L, new BigDecimal("900.00"),
            4L, new BigDecimal("300.00")
        );

        TrialBalanceResult result = AuditorExportService.computeTrialBalanceRows(accounts, debits, credits);
        assertThat(result.rows()).hasSize(5);
        assertThat(result.totalDebit()).isEqualByComparingTo("1200.00");
        assertThat(result.totalCredit()).isEqualByComparingTo("1200.00");
        assertThat(result.difference()).isEqualByComparingTo("0.00");

        // ASSET & EXPENSE: debit - credit
        assertThat(result.rows().get(0).balance()).isEqualByComparingTo("1000.00");
        assertThat(result.rows().get(1).balance()).isEqualByComparingTo("0.00");
        assertThat(result.rows().get(4).balance()).isEqualByComparingTo("200.00");
        // LIABILITY & INCOME: credit - debit
        assertThat(result.rows().get(2).balance()).isEqualByComparingTo("900.00");
        assertThat(result.rows().get(3).balance()).isEqualByComparingTo("300.00");
    }

    @Test // U3
    void enforcesPdfAndXlsxRowCaps() {
        assertThatCode(() -> AuditorExportService.enforceRowCap(ExportFormat.PDF, 5_000, "Journal"))
            .doesNotThrowAnyException();
        assertThatThrownBy(() -> AuditorExportService.enforceRowCap(ExportFormat.PDF, 5_001, "Journal"))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "EXPORT_LIMIT_EXCEEDED");

        assertThatCode(() -> AuditorExportService.enforceRowCap(ExportFormat.XLSX, 5_001, "Journal"))
            .doesNotThrowAnyException();
        assertThatCode(() -> AuditorExportService.enforceRowCap(ExportFormat.XLSX, 50_000, "Journal"))
            .doesNotThrowAnyException();
        assertThatThrownBy(() -> AuditorExportService.enforceRowCap(ExportFormat.XLSX, 50_001, "Journal"))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "EXPORT_LIMIT_EXCEEDED");
    }
}
