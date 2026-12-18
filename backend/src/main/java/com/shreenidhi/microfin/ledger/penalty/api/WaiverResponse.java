package com.shreenidhi.microfin.ledger.penalty.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Response for {@code POST /api/loans/{loanId}/penalties/{chargeId}/waive}. */
public record WaiverResponse(
    Long waiverId,
    Long chargeId,
    BigDecimal amount,
    String reason,
    Long approvedBy,
    String approvedByName,
    LocalDate waivedOn,
    Long journalEntryId,
    BigDecimal unpaidTotalAfter
) {
}
