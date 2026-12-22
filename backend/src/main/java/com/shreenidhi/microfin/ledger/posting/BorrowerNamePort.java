package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Port resolving borrower display names without importing {@code business} or {@code group} modules. */
public interface BorrowerNamePort {

    Optional<String> nameOf(LoanType loanType, Long borrowerId);

    default Map<Long, String> namesOf(LoanType loanType, Collection<Long> borrowerIds) {
        if (borrowerIds == null || borrowerIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> result = new LinkedHashMap<>();
        for (Long borrowerId : borrowerIds) {
            if (borrowerId != null && !result.containsKey(borrowerId)) {
                nameOf(loanType, borrowerId).ifPresent(name -> result.put(borrowerId, name));
            }
        }
        return result;
    }

    /** Lightweight borrower summary returned in batch by {@link #detailsOf}. */
    record BorrowerSummary(Long id, String customerNumber, String name, String phone) {
    }

    /** Batch, one query; ids with no borrower are absent from the map. Null/empty input -&gt; Map.of(), no query. */
    default Map<Long, BorrowerSummary> detailsOf(LoanType loanType, Collection<Long> borrowerIds) {
        return Map.of();
    }

    /** Borrower ids matching a search text; at most 500 ids; blank or unsupported loan type -&gt; Set.of(). */
    default Set<Long> matchingIds(LoanType loanType, String q) {
        return Set.of();
    }
}
