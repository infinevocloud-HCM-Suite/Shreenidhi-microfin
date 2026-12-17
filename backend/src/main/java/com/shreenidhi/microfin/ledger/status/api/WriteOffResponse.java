package com.shreenidhi.microfin.ledger.status.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Response returned by {@code POST /api/loans/{loanId}/write-off}. */
public record WriteOffResponse(
    Long loanId,
    LoanStatus status,
    LocalDate closedOn,
    Long chargeId,
    Long journalEntryId,
    BigDecimal principal,
    BigDecimal interest,
    BigDecimal penalty,
    BigDecimal fee,
    BigDecimal total,
    String writtenOffByName
) {
}
