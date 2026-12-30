package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Preview counts and trial-balance status returned before downloading auditor exports (T-56 §2 rule 11). */
public record AuditorExportSummary(
    LocalDate from,
    LocalDate to,
    LocalDate asOf,
    long journalLineCount,
    int trialBalanceAccountCount,
    boolean trialBalanceBalanced,
    BigDecimal trialBalanceDifference,
    long loanCount,
    long receiptCount,
    long chargeCount
) {
}
