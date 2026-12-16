package com.shreenidhi.microfin.business.agents;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import org.springframework.data.jpa.domain.Specification;

/** Reusable {@code OWN}-scope JPA specification for business loan queries (rule 17). */
public final class BusinessOwnLoans {

    private BusinessOwnLoans() {
    }

    public static Specification<BusinessLoanAccount> spec(ScopeFilter filter, LocalDate onDate) {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<AgentLoanAssignment> a = sub.from(AgentLoanAssignment.class);
            sub.select(cb.literal(1L));
            sub.where(
                cb.equal(a.get("loanId"), root.get("id")),
                cb.equal(a.get("agentUserId"), filter.userId()),
                cb.lessThanOrEqualTo(a.get("startDate"), onDate),
                cb.or(cb.isNull(a.get("endDate")), cb.greaterThanOrEqualTo(a.get("endDate"), onDate)),
                cb.or(cb.isNull(a.get("plannedEndDate")), cb.greaterThanOrEqualTo(a.get("plannedEndDate"), onDate))
            );
            return cb.exists(sub);
        };
    }
}
