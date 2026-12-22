package com.shreenidhi.microfin.ledger.posting;

import java.math.BigDecimal;

/** Command payload passed to {@link PostingService#postSettlement} for a foreclosure settlement (T-12 §6). */
public record SettlementCommand(
    String requestId,
    BigDecimal amount,
    String mode,
    String reference
) {
}
