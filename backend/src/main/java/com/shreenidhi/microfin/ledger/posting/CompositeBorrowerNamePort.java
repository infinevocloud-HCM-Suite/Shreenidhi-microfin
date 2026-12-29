package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Routes {@link BorrowerNamePort} lookups to the matching {@link BorrowerNameSource} by {@link LoanType}. */
@Primary
@Component
public class CompositeBorrowerNamePort implements BorrowerNamePort {

    private final Map<LoanType, BorrowerNameSource> sources = new EnumMap<>(LoanType.class);

    public CompositeBorrowerNamePort(List<BorrowerNameSource> delegates) {
        if (delegates != null) {
            for (BorrowerNameSource source : delegates) {
                sources.put(source.supports(), source);
            }
        }
    }

    @Override
    public Optional<String> nameOf(LoanType loanType, Long borrowerId) {
        if (loanType == null || borrowerId == null) {
            return Optional.empty();
        }
        BorrowerNameSource source = sources.get(loanType);
        return source == null ? Optional.empty() : source.nameOf(borrowerId);
    }

    @Override
    public Map<Long, String> namesOf(LoanType loanType, Collection<Long> borrowerIds) {
        if (loanType == null || borrowerIds == null || borrowerIds.isEmpty()) {
            return Collections.emptyMap();
        }
        BorrowerNameSource source = sources.get(loanType);
        return source == null ? Collections.emptyMap() : source.namesOf(borrowerIds);
    }

    @Override
    public Map<Long, BorrowerSummary> detailsOf(LoanType loanType, Collection<Long> borrowerIds) {
        if (loanType == null || borrowerIds == null || borrowerIds.isEmpty()) {
            return Map.of();
        }
        BorrowerNameSource source = sources.get(loanType);
        return source == null ? Map.of() : source.detailsOf(borrowerIds);
    }

    @Override
    public Set<Long> matchingIds(LoanType loanType, String q) {
        if (loanType == null || q == null || q.isBlank()) {
            return Set.of();
        }
        BorrowerNameSource source = sources.get(loanType);
        return source == null ? Set.of() : source.matchingIds(q);
    }
}
