package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;

/** Per-loan-type implementation of {@link LoanOwnership}, registered by each loan module (business/group). */
public interface LoanTypeOwnership {

    LoanType loanType();

    boolean holds(Long loanId, Long userId, LocalDate on);
}
