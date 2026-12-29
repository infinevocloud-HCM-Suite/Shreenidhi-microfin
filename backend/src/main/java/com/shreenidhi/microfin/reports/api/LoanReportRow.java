package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Single row in the Loan Report screen and export (T-26 rule 6). */
public record LoanReportRow(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    String productName,
    LocalDate disbursedOn,
    BigDecimal disbursed,
    BigDecimal paid,
    BigDecimal outstanding,
    BigDecimal penaltyCharged,
    BigDecimal penaltyPaid,
    BigDecimal penaltyDue,
    BigDecimal overdue,
    BigDecimal advance,
    int daysOverdue,
    LoanStatus status,
    boolean migrated
) {
}
