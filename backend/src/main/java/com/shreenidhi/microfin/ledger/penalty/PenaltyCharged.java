package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import java.math.BigDecimal;

/** Domain event published when a penalty charge is written. */
public record PenaltyCharged(
    LoanType loanType,
    Long loanId,
    Long chargeId,
    Long installmentId,
    String periodKey,
    BigDecimal amount,
    Long dpd,
    PenaltyRuleType ruleType
) {
}
