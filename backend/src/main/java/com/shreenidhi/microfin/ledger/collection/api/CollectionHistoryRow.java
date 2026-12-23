package com.shreenidhi.microfin.ledger.collection.api;

import com.shreenidhi.microfin.ledger.posting.api.ReceiptSummary;

/** One cross-loan receipt row in Collection History (T-20 §6). */
public record CollectionHistoryRow(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    ReceiptSummary receipt
) {
}
