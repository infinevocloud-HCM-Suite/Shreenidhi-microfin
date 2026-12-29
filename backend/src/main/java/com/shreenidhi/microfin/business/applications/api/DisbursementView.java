package com.shreenidhi.microfin.business.applications.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Disbursement preview or completed record for a business loan application. */
public record DisbursementView(
    Long applicationId,
    Long version,
    BigDecimal sanctionedAmount,
    int backdateLimitDays,
    Long suggestedAgentUserId,
    boolean disbursed,
    Long loanId,
    String loanNumber,
    BigDecimal disbursedAmount,
    LocalDate disbursedOn,
    String mode,
    String reference,
    String remarks,
    Long proofFileId,
    Long collectionAgentUserId,
    Long disbursedBy
) {
}
