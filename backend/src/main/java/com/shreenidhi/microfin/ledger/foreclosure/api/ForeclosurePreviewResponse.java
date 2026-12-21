package com.shreenidhi.microfin.ledger.foreclosure.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Calculated foreclosure settlement breakdown returned by preview and stale-amount 409 errors (T-12 §6–7). */
public record ForeclosurePreviewResponse(
    Long loanId,
    String loanNumber,
    String borrowerName,
    String branchName,
    String productName,
    BigDecimal rebateCapPercent,
    LocalDate quoteDate,
    BigDecimal principalOutstanding,
    BigDecimal interestDueTillDate,
    BigDecimal interestRunningPeriodEarned,
    BigDecimal interestUnpaid,
    BigDecimal unearnedInterest,
    BigDecimal rebateCap,
    BigDecimal rebate,
    BigDecimal interestCharged,
    BigDecimal penaltyOutstanding,
    BigDecimal feeOutstanding,
    BigDecimal totalOutstanding,
    BigDecimal settlementAmount
) {
}
