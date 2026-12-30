package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import org.springframework.data.jpa.domain.Specification;

/**
 * OWN-scope predicate for {@link Centre}.
 *
 * <p>Covers centres created by the user or currently held by the user via {@code centre_agent}.
 */
final class CentreScope {

    private CentreScope() {
    }

    static Specification<Centre> own(ScopeFilter filter) {
        return (root, query, cb) -> {
            var createdByMe = cb.equal(root.get("createdBy"), filter.userId());
            if (query == null) {
                return createdByMe;
            }
            var sub = query.subquery(Long.class);
            var ca = sub.from(CentreAgent.class);
            sub.select(ca.get("centreId"))
                .where(
                    cb.equal(ca.get("centreId"), root.get("id")),
                    cb.isNull(ca.get("endDate")),
                    cb.equal(ca.get("agentUserId"), filter.userId())
                );
            return cb.or(createdByMe, cb.exists(sub));
        };
    }
}
