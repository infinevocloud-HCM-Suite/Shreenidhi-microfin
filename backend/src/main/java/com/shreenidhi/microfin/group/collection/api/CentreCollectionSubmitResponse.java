package com.shreenidhi.microfin.group.collection.api;

import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Response returned after atomically posting a centre collection batch (T-53). */
public record CentreCollectionSubmitResponse(
    Long centreId,
    String centreNumber,
    String centreName,
    LocalDate receiptDate,
    int collectedCount,
    BigDecimal totalCollectedAmount,
    boolean replayed,
    List<ReceiptResponse> receipts
) {
}
