package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;

/** Domain event published inside the write-off transaction when a loan is written off (A4). */
public record LoanWrittenOff(
    LoanType loanType,
    Long loanId,
    Long chargeId,
    Long journalEntryId,
    BigDecimal principal,
    BigDecimal interest,
    BigDecimal penalty,
    BigDecimal fee,
    BigDecimal total,
    String comment,
    Long userId
) {
}
