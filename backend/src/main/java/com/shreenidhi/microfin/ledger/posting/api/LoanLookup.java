package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;

/** Loan summary returned by {@code GET /api/loans/by-number}. */
public record LoanLookup(
    Long loanId,
    String loanNumber,
    String borrowerName,
    Long branchId,
    String branchName,
    LoanStatus status,
    String productName,
    BigDecimal instalmentAmount,
    BigDecimal cachedOutstanding
) {
}
