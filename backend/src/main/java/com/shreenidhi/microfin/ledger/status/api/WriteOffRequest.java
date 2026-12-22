package com.shreenidhi.microfin.ledger.status.api;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Request payload for {@code POST /api/loans/{loanId}/write-off}. */
public record WriteOffRequest(
    String comment,
    @NotNull BigDecimal expectedTotal
) {
}
