package com.shreenidhi.microfin.ledger.foreclosure.api;

import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Full foreclosure detail returned by detail, loan-history, and workflow actions (T-12 §6). */
public record ForeclosureResponse(
    Long id,
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    String productName,
    ForeclosureStatus status,
    LocalDate requestedOn,
    Long requestedBy,
    String requestedByName,
    LocalDateTime requestedAt,
    String requestRemarks,
    LocalDate quoteDate,
    BigDecimal principalOutstanding,
    BigDecimal interestUnpaid,
    BigDecimal unearnedInterest,
    BigDecimal rebateComputed,
    BigDecimal rebateAmount,
    BigDecimal penaltyOutstanding,
    BigDecimal feeOutstanding,
    BigDecimal totalOutstanding,
    BigDecimal settlementAmount,
    boolean rebateOverridden,
    String overrideReason,
    LocalDate approvedOn,
    Long decidedBy,
    String decidedByName,
    LocalDateTime decidedAt,
    String decisionNote,
    Long receiptId,
    String receiptNumber,
    Long rebateChargeId,
    Long settledBy,
    String settledByName,
    LocalDateTime settledAt,
    boolean canApprove,
    boolean canSettle,
    boolean canWithdraw,
    boolean expired,
    ForeclosurePreviewResponse currentFigures
) {
}
