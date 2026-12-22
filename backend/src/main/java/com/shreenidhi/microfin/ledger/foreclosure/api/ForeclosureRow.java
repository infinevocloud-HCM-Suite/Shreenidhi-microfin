package com.shreenidhi.microfin.ledger.foreclosure.api;

import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Summary row for the Foreclosures queue list (T-12 §6, §9). */
public record ForeclosureRow(
    Long id,
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    ForeclosureStatus status,
    LocalDate requestedOn,
    Long requestedBy,
    String requestedByName,
    LocalDateTime requestedAt,
    LocalDate approvedOn,
    BigDecimal rebateAmount,
    BigDecimal settlementAmount,
    boolean expired,
    boolean canApprove,
    boolean canSettle,
    boolean canWithdraw
) {
}
