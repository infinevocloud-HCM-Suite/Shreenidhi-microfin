package com.shreenidhi.microfin.ledger.reversal.api;

import jakarta.validation.constraints.Size;

/** Request payload to approve or reject a receipt reversal request (T-38 §6). */
public record DecisionDto(
    @Size(max = 500) String note
) {
}
