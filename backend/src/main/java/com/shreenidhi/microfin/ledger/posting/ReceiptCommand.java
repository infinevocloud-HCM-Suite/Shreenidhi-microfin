package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Service command for recording a customer receipt. */
public record ReceiptCommand(
    Long loanId,
    String requestId,
    BigDecimal amount,
    String mode,
    String reference,
    boolean emiOnly,
    LocalDate receiptDate,
    String reason,
    Long collectedBy,
    BigDecimal latitude,
    BigDecimal longitude
) {
}
