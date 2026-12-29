package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Single loan row in the Overdue EMI Report (T-26 rule 8). */
public record OverdueEmiRow(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String mobile,
    String branchName,
    String agentName,
    BigDecimal loanAmount,
    BigDecimal paidTillDate,
    BigDecimal paidThisMonth,
    int overdueInstalments,
    BigDecimal overdueAmount,
    BigDecimal penaltyDue,
    BigDecimal totalReceivable,
    LocalDate oldestUnpaidDueDate,
    int daysOverdue,
    boolean migrated
) {
}
