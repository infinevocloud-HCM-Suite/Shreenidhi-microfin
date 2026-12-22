package com.shreenidhi.microfin.ledger.foreclosure.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Settlement receipt payload for recording an approved foreclosure (T-12 rule 19). */
public record ForeclosureSettleDto(
    @NotBlank @Size(min = 8, max = 64) String requestId,
    @NotNull BigDecimal amount,
    @NotBlank String mode,
    @Size(max = 50) String reference
) {
}
