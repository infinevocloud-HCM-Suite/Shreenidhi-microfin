package com.shreenidhi.microfin.ledger.posting.api;

import com.shreenidhi.microfin.ledger.posting.AllocationPlan;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Loan dues summary and optional allocation preview returned by {@code GET /api/loans/{loanId}/dues}. */
public record DuesResponse(
    Long loanId,
    String loanNumber,
    LocalDate asOf,
    BigDecimal instalmentDue,
    BigDecimal instalmentOutstanding,
    BigDecimal chargesDue,
    BigDecimal totalDue,
    BigDecimal maxCollectible,
    BigDecimal emiOnlyCap,
    LocalDate nextDueDate,
    int overdueInstalments,
    AllocationPlan plan
) {
}
