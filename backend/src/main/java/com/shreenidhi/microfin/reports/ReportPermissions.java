package com.shreenidhi.microfin.reports;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for Reports, Report Schedules, and Download Log (T-26 rule 1, seeded in V29). */
public final class ReportPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Reports: open Reports",
        loanType = RoleLoanType.BOTH,
        sortOrder = 700,
        scopeApplies = true
    )
    public static final String REPORT_VIEW = "report.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Loan Report",
        loanType = RoleLoanType.BOTH,
        sortOrder = 701,
        scopeApplies = true
    )
    public static final String LOAN_VIEW = "report.loan.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Daily Collection Report",
        loanType = RoleLoanType.BOTH,
        sortOrder = 702,
        scopeApplies = true
    )
    public static final String DAILY_COLLECTION_VIEW = "report.daily_collection.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Overdue EMI Report",
        loanType = RoleLoanType.BOTH,
        sortOrder = 703,
        scopeApplies = true
    )
    public static final String OVERDUE_EMI_VIEW = "report.overdue_emi.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Agent Efficiency Report",
        loanType = RoleLoanType.BOTH,
        sortOrder = 704,
        scopeApplies = true
    )
    public static final String AGENT_EFFICIENCY_VIEW = "report.agent_efficiency.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = REPORT_VIEW,
        label = "Reports: download Excel and PDF",
        loanType = RoleLoanType.BOTH,
        sortOrder = 705,
        scopeApplies = false
    )
    public static final String EXPORT = "report.export";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Report Schedules",
        loanType = RoleLoanType.BOTH,
        sortOrder = 706,
        scopeApplies = true
    )
    public static final String SCHEDULE_VIEW = "report.schedule.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = SCHEDULE_VIEW,
        label = "Reports: add, edit, pause or run Report Schedules",
        loanType = RoleLoanType.BOTH,
        sortOrder = 707,
        scopeApplies = true
    )
    public static final String SCHEDULE_MANAGE = "report.schedule.manage";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view the download log",
        loanType = RoleLoanType.BOTH,
        sortOrder = 708,
        scopeApplies = true
    )
    public static final String DOWNLOAD_LOG_VIEW = "report.download_log.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: view Period Due List",
        loanType = RoleLoanType.BOTH,
        sortOrder = 709,
        scopeApplies = true
    )
    public static final String PERIOD_DUE_VIEW = "report.period_due.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = REPORT_VIEW,
        label = "Reports: auditor export (journal, trial balance, loan statements)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 710,
        scopeApplies = false
    )
    public static final String AUDITOR_EXPORT = "report.auditor.export";

    private ReportPermissions() {
    }
}
