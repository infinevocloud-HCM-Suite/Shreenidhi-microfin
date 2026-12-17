package com.shreenidhi.microfin.ledger.status.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Read-only write-off shortfall breakdown returned by {@code GET /api/loans/{loanId}/write-off/preview}. */
public record WriteOffPreview(
    Long loanId,
    String loanNumber,
    LoanStatus status,
    int dpd,
    BigDecimal principal,
    BigDecimal interest,
    BigDecimal penalty,
    BigDecimal fee,
    BigDecimal total,
    LocalDate asOf
) {
}
