package com.shreenidhi.microfin.ledger.handover.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** CASH receipt or reversal line shown in {@link MyCashResponse} and {@link HandoverDetail}. */
public record CashReceiptItem(
    Long receiptId,
    String receiptNumber,
    String loanNumber,
    BigDecimal amount,
    LocalDateTime recordedAt
) {
}
