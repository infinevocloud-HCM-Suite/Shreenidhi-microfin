package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Domain event published when a foreclosure is approved (T-12 rule 14, §6). */
public record ForeclosureApproved(
    LoanType loanType,
    Long foreclosureId,
    Long loanId,
    Long requestedBy,
    Long decidedBy,
    LocalDate approvedOn,
    BigDecimal rebateComputed,
    BigDecimal rebateAmount,
    boolean rebateOverridden,
    String overrideReason,
    boolean selfApproved,
    BigDecimal settlementAmount,
    String decisionNote
) {
}
