package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

/** JPA scope specifications for business customers (spec §2 rule 24, §8). */
public final class CustomerScope {

    private CustomerScope() {
    }

    public static Specification<Customer> viewSpec() {
        return ScopeSpecifications.of(
            DataScopes.filter(CustomerPermissions.VIEW),
            "branchId",
            CustomerScope::own
        );
    }

    public static Specification<Customer> actionSpec(String permissionCode) {
        return ScopeSpecifications.of(
            DataScopes.filter(permissionCode),
            "branchId",
            CustomerScope::own
        );
    }

    public static Specification<Customer> own(ScopeFilter filter) {
        return (root, query, cb) -> {
            var createdByMatch = cb.equal(root.get("createdBy"), filter.userId());
            Subquery<Long> sub = query.subquery(Long.class);
            Root<BusinessLoanAccount> loan = sub.from(BusinessLoanAccount.class);
            Root<AgentLoanAssignment> assignment = sub.from(AgentLoanAssignment.class);
            sub.select(cb.literal(1L)).where(
                cb.equal(assignment.get("loanId"), loan.get("id")),
                cb.equal(loan.get("borrowerId"), root.get("id")),
                cb.equal(assignment.get("agentUserId"), filter.userId()),
                cb.isNull(assignment.get("endedAt"))
            );
            return cb.or(createdByMatch, cb.exists(sub));
        };
    }
}
