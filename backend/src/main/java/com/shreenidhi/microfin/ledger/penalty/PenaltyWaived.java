package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;

/** Domain event published when a penalty charge is waived. */
public record PenaltyWaived(
    LoanType loanType,
    Long loanId,
    Long chargeId,
    Long waiverId,
    BigDecimal amount,
    String reason,
    Long approvedBy
) {
}
