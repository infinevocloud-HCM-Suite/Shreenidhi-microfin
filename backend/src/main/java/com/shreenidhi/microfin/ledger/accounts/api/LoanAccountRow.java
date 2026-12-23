package com.shreenidhi.microfin.ledger.accounts.api;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Summary row returned by {@code GET /api/loans}. */
public record LoanAccountRow(
    Long loanId,
    String loanNumber,
    Long borrowerId,
    String borrowerNumber,
    String borrowerName,
    String borrowerPhone,
    Long branchId,
    String branchName,
    Long productId,
    String productName,
    Long agentUserId,
    String agentName,
    BigDecimal principal,
    BigDecimal interestRate,
    RateBasis rateBasis,
    int tenureMonths,
    RepaymentFrequency repaymentFrequency,
    BigDecimal instalmentAmount,
    LocalDate disbursedOn,
    LocalDate endDate,
    LocalDate closedOn,
    LoanStatus status,
    BigDecimal instalmentOutstanding,
    BigDecimal overdueAmount,
    BigDecimal notYetDueAmount,
    BigDecimal penaltyOutstanding,
    BigDecimal bounceOutstanding,
    BigDecimal feeOutstanding,
    BigDecimal chargesOutstanding,
    BigDecimal totalOutstanding,
    BigDecimal totalCollected,
    BigDecimal totalRebated,
    BigDecimal totalWrittenOff,
    int dpd
) {
}
