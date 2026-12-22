package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Published inside the transaction when an agent declares today's cash handover. */
public record CashHandoverDeclared(
    LoanType loanType,
    Long handoverId,
    Long agentUserId,
    Long branchId,
    LocalDate handoverDate,
    BigDecimal previousDeclaredAmount,
    BigDecimal declaredAmount,
    HandoverStatus status,
    Long actorId,
    String previousRemarks,
    String remarks
) {
}
