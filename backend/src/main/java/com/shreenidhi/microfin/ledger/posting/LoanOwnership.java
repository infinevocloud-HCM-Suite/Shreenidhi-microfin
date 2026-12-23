package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/** Port checking whether a staff user owns/covers a loan on a given date for {@code OWN} data scope. */
public interface LoanOwnership {

    boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on);

    default Set<Long> heldLoanIds(LoanType loanType, Long userId, LocalDate on) {
        return Set.of();
    }

    /** Current holder summary returned in batch by {@link #holdersOf}. */
    record LoanHolder(Long agentUserId, String agentName) {
    }

    /** Batch: the holder of each loan on onDate; loans nobody holds are absent. Null/empty -&gt; Map.of(), no query. */
    default Map<Long, LoanHolder> holdersOf(LoanType loanType, Collection<Long> loanIds, LocalDate onDate) {
        return Map.of();
    }
}
