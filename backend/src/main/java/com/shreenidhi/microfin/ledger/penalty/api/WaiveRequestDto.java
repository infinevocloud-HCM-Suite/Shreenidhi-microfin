package com.shreenidhi.microfin.ledger.penalty.api;

/**
 * Request payload for {@code POST /api/loans/{loanId}/penalties/{chargeId}/waive}. The reason (trimmed, 5-200
 * characters) is checked by {@code PenaltyService.waive}, after the action check, so it carries no bean-validation
 * annotations (rule 18, {@code WAIVE_REASON_REQUIRED}).
 */
public record WaiveRequestDto(String reason) {
}
