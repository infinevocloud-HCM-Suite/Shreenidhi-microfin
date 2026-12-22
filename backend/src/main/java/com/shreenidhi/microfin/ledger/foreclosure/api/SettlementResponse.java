package com.shreenidhi.microfin.ledger.foreclosure.api;

import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;

/** Combined foreclosure and settlement receipt returned by {@code POST /api/foreclosures/{id}/settle}. */
public record SettlementResponse(
    ForeclosureResponse foreclosure,
    ReceiptResponse receipt
) {
}
