package com.shreenidhi.microfin.ledger.foreclosure.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Maker request payload for initiating a loan foreclosure (T-12 rule 10). */
public record ForeclosureRequestDto(
    @NotNull BigDecimal expectedSettlement,
    @Size(max = 500) String remarks
) {
}
