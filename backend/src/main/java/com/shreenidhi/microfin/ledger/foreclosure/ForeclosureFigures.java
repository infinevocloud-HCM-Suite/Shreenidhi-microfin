package com.shreenidhi.microfin.ledger.foreclosure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/** Pure computed foreclosure breakdown as of {@code quoteDate} (T-12 rules 5–9). */
public record ForeclosureFigures(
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
    BigDecimal settlementAmount,
    Map<Long, BigDecimal> withheldByInstalment
) {
}
