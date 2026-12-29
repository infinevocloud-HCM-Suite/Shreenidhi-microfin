package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Loan summary row shown on the member profile page. */
public record MemberLoanRow(
    Long loanId,
    String loanNumber,
    String branchName,
    LoanStatus status,
    BigDecimal principal,
    LocalDate disbursedOn,
    LocalDate endDate,
    BigDecimal totalDue,
    BigDecimal instalmentOutstanding
) {
}

