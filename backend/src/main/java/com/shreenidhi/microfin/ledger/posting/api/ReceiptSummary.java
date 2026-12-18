package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Summary row returned by {@code GET /api/loans/{loanId}/receipts}. */
public record ReceiptSummary(
    Long id,
    String receiptNumber,
    LocalDate receiptDate,
    LocalDateTime recordedAt,
    BigDecimal amount,
    PaymentMode mode,
    String modeLabel,
    String reference,
    boolean emiOnly,
    ReceiptStatus status,
    Long collectedBy,
    String collectedByName,
    Long recordedBy,
    String recordedByName,
    BigDecimal penaltyApplied,
    BigDecimal feeApplied,
    BigDecimal interestApplied,
    BigDecimal principalApplied,
    boolean reversal
) {
}
