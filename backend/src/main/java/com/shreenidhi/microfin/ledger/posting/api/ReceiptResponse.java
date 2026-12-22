package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Full receipt details returned on post, replay, and receipt view. */
public record ReceiptResponse(
    Long id,
    String receiptNumber,
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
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
    List<AllocationItem> allocations,
    BigDecimal outstandingAfter,
    BigDecimal instalmentDueAfter,
    BigDecimal chargesDueAfter,
    Long journalEntryId,
    boolean replayed,
    Long reversesReceiptId,
    String reversesReceiptNumber,
    String reversalReason,
    Long reversedByReceiptId,
    String reversedByReceiptNumber,
    LocalDate reversedByReceiptDate,
    String reversedByReason,
    Long reversedByUserId,
    String reversedByUserName,
    ReversalOptions reversal,
    ForeclosureInfo foreclosure
) {

    /** Foreclosure metadata attached when this receipt is a foreclosure settlement (T-12 §6). */
    public record ForeclosureInfo(
        Long foreclosureId,
        BigDecimal rebateAmount
    ) {
    }

    /** Single allocation line on a posted receipt. */
    public record AllocationItem(
        AllocationKind kind,
        Integer instalmentSeq,
        LocalDate dueDate,
        ChargeType chargeType,
        BigDecimal amount
    ) {
    }

    /** Reversal action availability and blocking reason for the current user (T-38 §6). */
    public record ReversalOptions(
        boolean canRequest,
        boolean canReportBounce,
        Long pendingRequestId,
        String blockedReason,
        LocalDate windowEndsOn,
        LocalDate bounceWindowEndsOn
    ) {
    }
}
