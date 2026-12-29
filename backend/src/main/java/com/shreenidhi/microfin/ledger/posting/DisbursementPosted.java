package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;

/** Result of posting a loan disbursement and optional processing fee through {@link PostingService}. */
public record DisbursementPosted(
    Long loanId,
    String loanNumber,
    BigDecimal totalInterest,
    BigDecimal totalReceivable,
    Long feeChargeId,
    Long feeReceiptId
) {
}
