package com.shreenidhi.microfin.ledger.reversal.api;

import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.AllocationItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Detailed view of a receipt reversal request including original allocations and projected bounce charge (T-38 §6). */
public record ReversalDetail(
    Long id,
    ReversalKind kind,
    ReversalStatus status,
    Long loanId,
    String loanNumber,
    String branchName,
    Long receiptId,
    String receiptNumber,
    LocalDate receiptDate,
    BigDecimal amount,
    PaymentMode mode,
    String reference,
    String reason,
    Long requestedBy,
    String requestedByName,
    LocalDateTime requestedAt,
    Long decidedBy,
    String decidedByName,
    LocalDateTime decidedAt,
    String decisionNote,
    Long reversalReceiptId,
    String reversalReceiptNumber,
    BigDecimal bounceCharge,
    boolean canDecide,
    boolean selfApproved,
    boolean canCancel,
    List<AllocationItem> allocations,
    BigDecimal bounceChargeIfApproved
) {
}
