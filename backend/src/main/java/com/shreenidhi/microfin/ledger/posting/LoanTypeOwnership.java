package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-loan-type implementation of {@link LoanOwnership}, registered by each loan module (business/group). */
public interface LoanTypeOwnership {

    LoanType loanType();

    boolean holds(Long loanId, Long userId, LocalDate on);

    default Set<Long> heldLoanIds(Long userId, LocalDate on) {
        return Set.of();
    }

    default Map<Long, LoanOwnership.LoanHolder> holdersOf(Collection<Long> loanIds, LocalDate onDate) {
        return Map.of();
    }

    default List<LoanOwnership.HeldPeriod> heldPeriods(Long agentUserId, LocalDate from, LocalDate to) {
        return List.of();
    }

    default List<LoanOwnership.AgentHeldPeriod> holdersBetween(Collection<Long> loanIds, LocalDate from, LocalDate to) {
        return List.of();
    }
}
