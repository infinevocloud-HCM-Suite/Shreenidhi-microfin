package com.shreenidhi.microfin.ledger.handover.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Request payload for {@code POST /api/cash-handovers/confirm}. */
public record ConfirmRequest(
    @NotNull Long agentUserId,
    @NotNull Long branchId,
    @NotNull @Digits(integer = 13, fraction = 2) BigDecimal expectedAmount,
    @NotNull @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal cashHanded,
    @Size(max = 500) String remarks
) {
}
