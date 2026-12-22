package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.LoanType;

/** Domain event published when a foreclosure is rejected or withdrawn by the requester (T-12 §6). */
public record ForeclosureRejected(
    LoanType loanType,
    Long foreclosureId,
    Long loanId,
    Long requestedBy,
    Long decidedBy,
    boolean withdrawn,
    boolean selfApproved,
    String decisionNote
) {
}
