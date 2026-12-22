package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Domain event published inside the posting transaction after a receipt and journal entry are written (A4). */
public record ReceiptPosted(
    LoanType loanType,
    Long loanId,
    Long receiptId,
    String receiptNumber,
    LocalDate receiptDate,
    BigDecimal amount,
    PaymentMode mode,
    BigDecimal penaltyApplied,
    BigDecimal feeApplied,
    BigDecimal interestApplied,
    BigDecimal principalApplied,
    BigDecimal outstandingAfter,
    Long collectedBy,
    Long recordedBy,
    int backdatedDays,
    String backdateReason,
    boolean settlement
) {
    public ReceiptPosted(
        LoanType loanType,
        Long loanId,
        Long receiptId,
        String receiptNumber,
        LocalDate receiptDate,
        BigDecimal amount,
        PaymentMode mode,
        BigDecimal penaltyApplied,
        BigDecimal feeApplied,
        BigDecimal interestApplied,
        BigDecimal principalApplied,
        BigDecimal outstandingAfter,
        Long collectedBy,
        Long recordedBy,
        int backdatedDays,
        String backdateReason
    ) {
        this(
            loanType, loanId, receiptId, receiptNumber, receiptDate, amount, mode,
            penaltyApplied, feeApplied, interestApplied, principalApplied, outstandingAfter,
            collectedBy, recordedBy, backdatedDays, backdateReason, false);
    }
}
