package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.reports.ReportPermissions;
import com.shreenidhi.microfin.reports.query.AgentEfficiencyReportService;
import com.shreenidhi.microfin.reports.query.DailyCollectionReportService;
import com.shreenidhi.microfin.reports.query.LoanReportService;
import com.shreenidhi.microfin.reports.query.OverdueEmiReportService;
import com.shreenidhi.microfin.reports.query.PeriodDueReportService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for the four core reports and their Excel/PDF exports (T-26 §7). */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final LoanReportService loanReportService;
    private final DailyCollectionReportService dailyCollectionReportService;
    private final OverdueEmiReportService overdueEmiReportService;
    private final PeriodDueReportService periodDueReportService;
    private final AgentEfficiencyReportService agentEfficiencyReportService;

    @GetMapping("/loan")
    @PreAuthorize("hasAuthority('" + ReportPermissions.LOAN_VIEW + "')")
    public LoanReportResponse loanReport(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "20") Integer size
    ) {
        return loanReportService.run(CurrentUsers.require(), from, to, branchId, status, q, page, size);
    }

    @GetMapping("/loan/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.EXPORT + "')")
    public void exportLoanReport(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String q,
        HttpServletResponse response
    ) throws IOException {
        loanReportService.export(CurrentUsers.require(), from, to, branchId, status, q, format, response);
    }

    @GetMapping("/daily-collection")
    @PreAuthorize("hasAuthority('" + ReportPermissions.DAILY_COLLECTION_VIEW + "')")
    public DailySummary dailyCollection(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) Long branchId
    ) {
        return dailyCollectionReportService.summary(CurrentUsers.require(), asOf, branchId);
    }

    @GetMapping("/daily-collection/sheet")
    @PreAuthorize("hasAuthority('" + ReportPermissions.DAILY_COLLECTION_VIEW + "')")
    public Object dailyCollectionSheet(
        @RequestParam(required = false) String sheet,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) Long branchId,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "20") Integer size
    ) {
        return dailyCollectionReportService.sheet(CurrentUsers.require(), sheet, asOf, branchId, page, size);
    }

    @GetMapping("/daily-collection/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.EXPORT + "')")
    public void exportDailyCollection(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) Long branchId,
        HttpServletResponse response
    ) throws IOException {
        dailyCollectionReportService.export(CurrentUsers.require(), asOf, branchId, format, response);
    }

    @GetMapping("/overdue-emi")
    @PreAuthorize("hasAuthority('" + ReportPermissions.OVERDUE_EMI_VIEW + "')")
    public OverdueEmiResponse overdueEmi(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Integer minDaysOverdue,
        @RequestParam(required = false) Integer maxDaysOverdue,
        @RequestParam(required = false) BigDecimal minOverdueAmount,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "20") Integer size
    ) {
        return overdueEmiReportService.run(
            CurrentUsers.require(), asOf, branchId, minDaysOverdue, maxDaysOverdue, minOverdueAmount, page, size);
    }

    @GetMapping("/overdue-emi/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.EXPORT + "')")
    public void exportOverdueEmi(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Integer minDaysOverdue,
        @RequestParam(required = false) Integer maxDaysOverdue,
        @RequestParam(required = false) BigDecimal minOverdueAmount,
        HttpServletResponse response
    ) throws IOException {
        overdueEmiReportService.export(
            CurrentUsers.require(), asOf, branchId, minDaysOverdue, maxDaysOverdue, minOverdueAmount, format, response);
    }

    @GetMapping("/agent-efficiency")
    @PreAuthorize("hasAuthority('" + ReportPermissions.AGENT_EFFICIENCY_VIEW + "')")
    public AgentEfficiencyResponse agentEfficiency(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentId
    ) {
        return agentEfficiencyReportService.run(CurrentUsers.require(), from, to, branchId, agentId);
    }

    @GetMapping("/agent-efficiency/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.EXPORT + "')")
    public void exportAgentEfficiency(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentId,
        HttpServletResponse response
    ) throws IOException {
        agentEfficiencyReportService.export(
            CurrentUsers.require(), from, to, branchId, agentId, format, response);
    }

    @GetMapping("/period-due")
    @PreAuthorize("hasAuthority('" + ReportPermissions.PERIOD_DUE_VIEW + "')")
    public PeriodDueResponse periodDue(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentId,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "20") Integer size
    ) {
        return periodDueReportService.run(
            CurrentUsers.require(), from, to, branchId, agentId, status, q, page, size);
    }

    @GetMapping("/period-due/export")
    @PreAuthorize("hasAuthority('" + ReportPermissions.EXPORT + "')")
    public void exportPeriodDue(
        @RequestParam(required = false) String format,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentId,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String q,
        HttpServletResponse response
    ) throws IOException {
        periodDueReportService.export(
            CurrentUsers.require(), from, to, branchId, agentId, status, q, format, response);
    }
}
