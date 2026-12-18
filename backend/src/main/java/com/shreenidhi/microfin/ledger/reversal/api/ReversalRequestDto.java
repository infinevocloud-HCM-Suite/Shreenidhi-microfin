package com.shreenidhi.microfin.ledger.reversal.api;

import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request payload to create a receipt reversal or cheque bounce request (T-38 §6). */
public record ReversalRequestDto(
    @NotNull ReversalKind kind,
    @NotBlank @Size(max = 500) String reason
) {
}
