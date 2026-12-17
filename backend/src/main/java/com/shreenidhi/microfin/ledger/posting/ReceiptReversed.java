package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import java.math.BigDecimal;

/** Synchronous domain event published when a receipt reversal is posted (T-38 rule 20). */
public record ReceiptReversed(
    LoanType loanType,
    Long loanId,
    Long requestId,
    ReversalKind kind,
    Long originalReceiptId,
    String originalReceiptNumber,
    Long reversalReceiptId,
    String reversalReceiptNumber,
    BigDecimal amount,
    Long bounceChargeId,
    BigDecimal bounceCharge,
    Long requestedBy,
    Long approvedBy,
    String reason
) {
}
