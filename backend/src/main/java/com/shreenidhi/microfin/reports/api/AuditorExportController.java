package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.query.AuditorExportService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for decision-A6 auditor exports (T-56 §7). */
@RestController
@RequestMapping("/api/reports/auditor")
@RequiredArgsConstructor
public class AuditorExportController {

    private final AuditorExportService auditorExportService;

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('" + ReportPermissions.AUDITOR_EXPORT + "')")
    public AuditorExportSummary summary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) String entryType,
        @RequestParam(required = false) String accountCode,
        @RequestParam(required = false) String status
    ) {
        return auditorExportService.summary(
            CurrentUsers.require(), from, to, asOf, entryType, accountCode, status);
    }

    @GetMapping("/journal/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.AUDITOR_EXPORT + "')")
    public void exportJournal(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) String entryType,
        @RequestParam(required = false) String accountCode,
        HttpServletResponse response
    ) throws IOException {
        auditorExportService.exportJournal(
            CurrentUsers.require(), format, from, to, entryType, accountCode, response);
    }

    @GetMapping("/trial-balance/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.AUDITOR_EXPORT + "')")
    public void exportTrialBalance(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        HttpServletResponse response
    ) throws IOException {
        auditorExportService.exportTrialBalance(CurrentUsers.require(), format, asOf, response);
    }

    @GetMapping("/loan-statements/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.AUDITOR_EXPORT + "')")
    public void exportLoanStatements(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) String status,
        HttpServletResponse response
    ) throws IOException {
        auditorExportService.exportLoanStatements(
            CurrentUsers.require(), format, from, to, status, response);
    }
}
