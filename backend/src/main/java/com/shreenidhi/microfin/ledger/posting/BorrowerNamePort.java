package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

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
}
