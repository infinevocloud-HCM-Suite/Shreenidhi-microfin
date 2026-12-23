package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import java.util.Set;

/** Port checking whether a staff user owns/covers a loan on a given date for {@code OWN} data scope. */
public interface LoanOwnership {

    boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on);

    default Set<Long> heldLoanIds(LoanType loanType, Long userId, LocalDate on) {
        return Set.of();
    }
}
