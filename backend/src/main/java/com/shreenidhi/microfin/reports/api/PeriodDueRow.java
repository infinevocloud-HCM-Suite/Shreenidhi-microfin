package com.shreenidhi.microfin.reports.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Single scheduled instalment row in the Period Due List report (T-55). */
public record PeriodDueRow(
    Long installmentId,
    Long loanId,
    String loanNumber,
    int seqNo,
    LocalDate dueDate,
    String borrowerName,
    String mobile,
    String branchName,
    String agentName,
    BigDecimal principalDue,
    BigDecimal interestDue,
    BigDecimal amountDue,
    BigDecimal paidAmount,
    BigDecimal balanceDue,
    String status,
    boolean migrated
) {
}
