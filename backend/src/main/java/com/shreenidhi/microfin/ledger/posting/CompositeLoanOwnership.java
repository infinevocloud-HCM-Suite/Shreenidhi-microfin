package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Single {@link LoanOwnership} bean delegating to the {@link LoanTypeOwnership} registered for each {@link LoanType}.
 * Returns {@code false} when no provider is registered for the requested loan type (fail-closed).
 */
@Component
public class CompositeLoanOwnership implements LoanOwnership {

    private final Map<LoanType, LoanTypeOwnership> delegates = new EnumMap<>(LoanType.class);

    public CompositeLoanOwnership(List<LoanTypeOwnership> providers) {
        for (LoanTypeOwnership provider : providers) {
            delegates.put(provider.loanType(), provider);
        }
    }

    @Override
    public boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on) {
        if (loanType == null || loanId == null || userId == null || on == null) {
            return false;
        }
        LoanTypeOwnership delegate = delegates.get(loanType);
        return delegate != null && delegate.holds(loanId, userId, on);
    }

    @Override
    public Set<Long> heldLoanIds(LoanType loanType, Long userId, LocalDate on) {
        if (loanType == null || userId == null || on == null) {
            return Set.of();
        }
        LoanTypeOwnership delegate = delegates.get(loanType);
        return delegate == null ? Set.of() : delegate.heldLoanIds(userId, on);
    }

    @Override
    public Map<Long, LoanHolder> holdersOf(LoanType loanType, Collection<Long> loanIds, LocalDate onDate) {
        if (loanType == null || loanIds == null || loanIds.isEmpty() || onDate == null) {
            return Map.of();
        }
        LoanTypeOwnership delegate = delegates.get(loanType);
        return delegate == null ? Map.of() : delegate.holdersOf(loanIds, onDate);
    }

    @Override
    public List<HeldPeriod> heldPeriods(LoanType loanType, Long agentUserId, LocalDate from, LocalDate to) {
        if (loanType == null || agentUserId == null || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        LoanTypeOwnership delegate = delegates.get(loanType);
        return delegate == null ? List.of() : delegate.heldPeriods(agentUserId, from, to);
    }

    @Override
    public List<AgentHeldPeriod> holdersBetween(
        LoanType loanType, Collection<Long> loanIds, LocalDate from, LocalDate to
    ) {
        if (loanType == null || loanIds == null || loanIds.isEmpty() || from == null || to == null || from.isAfter(to)) {
            return List.of();
        }
        LoanTypeOwnership delegate = delegates.get(loanType);
        return delegate == null ? List.of() : delegate.holdersBetween(loanIds, from, to);
    }
}
