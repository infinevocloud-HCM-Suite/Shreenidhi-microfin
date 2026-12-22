package com.shreenidhi.microfin.ledger.handover.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Request payload for {@code PUT /api/cash-handovers/me/declaration}. */
public record DeclareRequest(
    @NotNull Long branchId,
    @NotNull @DecimalMin("0.00") @DecimalMax("9999999.99") @Digits(integer = 7, fraction = 2) BigDecimal declaredAmount,
    @Size(max = 500) String remarks
) {
}
