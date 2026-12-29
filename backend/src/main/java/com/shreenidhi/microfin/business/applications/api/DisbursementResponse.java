package com.shreenidhi.microfin.business.applications.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Response payload for {@code POST /api/business/applications/{id}/disbursement}. */
public record DisbursementResponse(
    Long applicationId,
    Long loanId,
    String loanNumber,
    BigDecimal disbursedAmount,
    LocalDate disbursedOn,
    String mode,
    Long collectionAgentUserId,
    String currentStage,
    String stageStatus,
    String status
) {
}
