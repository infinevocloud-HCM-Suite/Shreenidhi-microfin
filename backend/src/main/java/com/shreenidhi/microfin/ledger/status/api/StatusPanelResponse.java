package com.shreenidhi.microfin.ledger.status.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Loan status panel payload returned by {@code GET /api/loans/{loanId}/status}. */
public record StatusPanelResponse(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    String productName,
    LoanStatus status,
    LocalDateTime statusSince,
    int dpd,
    int overdueAfterDays,
    int npaAfterDays,
    BigDecimal outstanding,
    LocalDate closedOn,
    boolean canWriteOff,
    boolean canRequestForeclosure,
    Long openForeclosureId,
    List<StatusHistoryRow> history
) {
}
