package com.shreenidhi.microfin.reports;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.Locale;

/** Report codes tracked in download logs and (for the four core reports) scheduled dispatch (T-26). */
public enum ReportCode {
    LOAN_REPORT(true, "Loan Report", "loan-report"),
    DAILY_COLLECTION(true, "Daily Collection Report", "daily-collection"),
    OVERDUE_EMI(true, "Overdue EMI Report", "overdue-emi"),
    AGENT_EFFICIENCY(true, "Agent Efficiency Report", "agent-efficiency"),
    LOAN_ACCOUNTS(false, "Loan Accounts", "loan-accounts"),
    LOAN_STATEMENT(false, "Loan Statement", "loan-statement"),
    PERIOD_DUE(false, "Period Due List", "period-due"),
    AUDITOR_JOURNAL(false, "Auditor Journal Export", "auditor-journal"),
    AUDITOR_TRIAL_BALANCE(false, "Auditor Trial Balance Export", "auditor-trial-balance"),
    AUDITOR_LOAN_STATEMENTS(false, "Auditor Loan Statements Export", "auditor-loan-statements");

    private final boolean schedulable;
    private final String title;
    private final String fileSlug;

    ReportCode(boolean schedulable, String title, String fileSlug) {
        this.schedulable = schedulable;
        this.title = title;
        this.fileSlug = fileSlug;
    }

    public boolean isSchedulable() {
        return schedulable;
    }

    public String title() {
        return title;
    }

    public String fileSlug() {
        return fileSlug;
    }

    public static ReportCode parseAny(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("INVALID_FILTER", "reportCode is required");
        }
        try {
            return ReportCode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported reportCode: " + raw);
        }
    }

    public static ReportCode parseSchedulable(String raw) {
        ReportCode code = parseAny(raw);
        if (!code.isSchedulable()) {
            throw new RuleViolationException("VALIDATION_FAILED", "Report cannot be scheduled: " + code);
        }
        return code;
    }
}
