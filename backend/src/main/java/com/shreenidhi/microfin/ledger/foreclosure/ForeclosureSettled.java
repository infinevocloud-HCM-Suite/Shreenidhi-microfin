package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Domain event published inside the settlement transaction after receipt, rebate, and loan closure (T-12 rule 25). */
public record ForeclosureSettled(
    LoanType loanType,
    Long foreclosureId,
    Long loanId,
    Long receiptId,
    String receiptNumber,
    Long rebateChargeId,
    Long settledBy,
    LocalDate settledOn,
    BigDecimal principalOutstanding,
    BigDecimal interestCharged,
    BigDecimal penaltyOutstanding,
    BigDecimal feeOutstanding,
    BigDecimal rebateAmount,
    BigDecimal settlementAmount
) {
}
