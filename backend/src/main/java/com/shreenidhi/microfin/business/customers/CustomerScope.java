package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import org.springframework.data.jpa.domain.Specification;

/** JPA scope specifications for business customers (spec §2 rule 24, §8). */
public final class CustomerScope {

    private CustomerScope() {
    }

    public static Specification<Customer> viewSpec(LocalDate today) {
        return actionSpec(CustomerPermissions.VIEW, today);
    }

    public static Specification<Customer> actionSpec(String permissionCode, LocalDate today) {
        return ScopeSpecifications.of(
            DataScopes.filter(permissionCode),
            "branchId",
            f -> own(f, today)
        );
    }

    /**
     * OWN (rule 24): customers the user created, or with a business loan whose assignment row for the user
     * covers {@code today}. The date test is the same as T-36's {@code BusinessOwnLoans}, so an agent sees
     * exactly the customers of the loans they see.
     */
    public static Specification<Customer> own(ScopeFilter filter, LocalDate today) {
        return (root, query, cb) -> {
            var createdByMatch = cb.equal(root.get("createdBy"), filter.userId());
            Subquery<Long> sub = query.subquery(Long.class);
            Root<BusinessLoanAccount> loan = sub.from(BusinessLoanAccount.class);
            Root<AgentLoanAssignment> a = sub.from(AgentLoanAssignment.class);
            sub.select(cb.literal(1L)).where(
                cb.equal(a.get("loanId"), loan.get("id")),
                cb.equal(loan.get("borrowerId"), root.get("id")),
                cb.equal(a.get("agentUserId"), filter.userId()),
                cb.lessThanOrEqualTo(a.get("startDate"), today),
                cb.or(cb.isNull(a.get("endDate")), cb.greaterThanOrEqualTo(a.get("endDate"), today)),
                cb.or(cb.isNull(a.get("plannedEndDate")), cb.greaterThanOrEqualTo(a.get("plannedEndDate"), today))
            );
            return cb.or(createdByMatch, cb.exists(sub));
        };
    }
}
