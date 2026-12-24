package com.shreenidhi.microfin.reports.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Loan Details sheet row in the Daily Collection report (T-26 rule 7). */
public record DailyLoanRow(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    BigDecimal disbursed,
    BigDecimal todayEmi,
    BigDecimal todayPaid,
    BigDecimal todayEmiPaid,
    BigDecimal todayPenaltyPaid,
    boolean emiOnly,
    BigDecimal totalPaid,
    BigDecimal outstanding,
    BigDecimal overdue,
    BigDecimal advance,
    BigDecimal dueTillDate,
    BigDecimal receivedTillDate,
    BigDecimal totalPenaltyPaid,
    BigDecimal totalPenaltyDue,
    LoanStatus status,
    LocalDate lastCollectionDate,
    boolean migrated
) {
}
