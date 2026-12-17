package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.time.LocalDate;

/** Domain event published inside the loan transaction whenever {@code loan_account.status} changes (A4). */
public record LoanStatusChanged(
    LoanType loanType,
    Long loanId,
    LoanStatus fromStatus,
    LoanStatus toStatus,
    LocalDate changedOn,
    Long changedBy,
    String reason,
    int dpd
) {
}
