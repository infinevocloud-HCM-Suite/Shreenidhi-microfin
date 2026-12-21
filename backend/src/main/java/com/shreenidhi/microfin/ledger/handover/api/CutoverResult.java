package com.shreenidhi.microfin.ledger.handover.api;

import java.math.BigDecimal;

/** Summary returned by {@code CashHandoverService.closeMigratedCash}. */
public record CutoverResult(
    int agents,
    BigDecimal total,
    int skippedNegative,
    int skippedNoReceipt
) {
}
