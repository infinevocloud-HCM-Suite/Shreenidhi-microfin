package com.shreenidhi.microfin.ledger.handover.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Caller's own cash-in-hand and today's handover summary ({@code GET /api/cash-handovers/me}). */
public record MyCashResponse(
    LocalDate date,
    List<Long> branchIds,
    BigDecimal cashInHand,
    BigDecimal totalCashInHand,
    BigDecimal limit,
    boolean overLimit,
    BigDecimal openingBalance,
    BigDecimal cashCollected,
    HandoverRow today,
    List<CashReceiptItem> receipts
) {
}
