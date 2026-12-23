package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;

/** Result returned by {@link PostingService#postSettlement} containing the saved settlement receipt response. */
public record SettlementPosted(
    ReceiptResponse receipt,
    Long journalEntryId
) {
}
