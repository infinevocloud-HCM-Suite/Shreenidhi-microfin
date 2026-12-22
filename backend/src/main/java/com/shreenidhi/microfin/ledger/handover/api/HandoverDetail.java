package com.shreenidhi.microfin.ledger.handover.api;

import java.util.List;

/** Full handover detail returned by {@code GET /api/cash-handovers/{id}}. */
public record HandoverDetail(
    HandoverRow handover,
    List<CashReceiptItem> receipts,
    Long journalEntryId
) {
}
