package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Loan row shown on a business customer's profile. */
public record CustomerLoanRow(
    Long loanId,
    String loanNumber,
    String branchName,
    LoanStatus status,
    BigDecimal principal,
    LocalDate disbursedOn,
    LocalDate endDate,
    String agentName,
    BigDecimal totalDue,
    BigDecimal instalmentOutstanding
) {
}
