package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;

/** Result of posting a receipt reversal (T-38 §6). */
public record ReversalResult(
    Long reversalReceiptId,
    String reversalReceiptNumber,
    Long journalEntryId,
    Long bounceChargeId,
    Long bounceChargeJournalEntryId,
    BigDecimal outstandingAfter
) {
}
