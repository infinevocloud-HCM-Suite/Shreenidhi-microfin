package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Right-pane loan row showing loan details and current assignment state. */
public record AssignmentLoanRow(
    Long loanId,
    String loanNumber,
    String borrowerName,
    Long branchId,
    String branchName,
    LoanStatus status,
    BigDecimal instalmentAmount,
    BigDecimal cachedOutstanding,
    Long agentUserId,
    String agentName,
    AssignmentKind kind,
    LocalDate startDate,
    LocalDate plannedEndDate,
    Long revertToAgentUserId,
    String revertToAgentName
) {
}
