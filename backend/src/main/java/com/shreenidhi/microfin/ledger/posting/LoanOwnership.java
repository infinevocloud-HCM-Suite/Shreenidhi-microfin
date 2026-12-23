package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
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

    /** Inclusive held date range clipped to a query window for SQL history filtering (T-20 rule 11). */
    record HeldPeriod(Long loanId, LocalDate from, LocalDate to) {
    }

    /** Returns merged held periods within [from, to]; date D is inside iff holds(loanType, loanId, agentUserId, D). */
    default List<HeldPeriod> heldPeriods(LoanType loanType, Long agentUserId, LocalDate from, LocalDate to) {
        return List.of();
    }
}
