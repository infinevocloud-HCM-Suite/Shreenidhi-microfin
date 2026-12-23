package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Published inside the transaction when a branch confirmer records a cash handover. */
public record CashHandoverConfirmed(
    LoanType loanType,
    Long handoverId,
    Long agentUserId,
    Long branchId,
    LocalDate handoverDate,
    BigDecimal openingBalance,
    BigDecimal cashCollected,
    BigDecimal expected,
    BigDecimal cashHanded,
    BigDecimal shortfall,
    HandoverStatus status,
    Long journalEntryId,
    Long actorId,
    String remarks
) {
}
