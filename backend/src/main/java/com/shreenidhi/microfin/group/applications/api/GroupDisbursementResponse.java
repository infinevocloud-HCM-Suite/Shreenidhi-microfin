package com.shreenidhi.microfin.group.applications.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Response payload for {@code POST /api/group/applications/{id}/disbursement}. */
public record GroupDisbursementResponse(
    Long applicationId,
    Long loanId,
    String loanNumber,
    BigDecimal disbursedAmount,
    LocalDate disbursedOn,
    LocalDate firstDueDate,
    String mode,
    Long centreAgentUserId,
    String currentStage,
    String stageStatus,
    String status
) {
}

