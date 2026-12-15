package com.shreenidhi.microfin.ledger.penalty.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload for {@code POST /api/loans/{loanId}/penalties/{chargeId}/waive}. */
public record WaiveRequestDto(
    @NotBlank @Size(min = 5, max = 200) String reason
) {
}
