package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.members.domain.Member;
import org.springframework.data.jpa.domain.Specification;

/**
 * OWN-scope predicate for {@link Member}.
 *
 * <p>Covers members created by the user or actively belonging to centres currently held by the user via
 * {@code centre_agent} (T-42).
 */
final class MemberScope {

    private MemberScope() {
    }

    static Specification<Member> own(ScopeFilter filter) {
        return (root, query, cb) -> {
            var createdByMe = cb.equal(root.get("createdBy"), filter.userId());
            if (query == null) {
                return createdByMe;
            }
            var sub = query.subquery(Long.class);
            var cm = sub.from(CentreMember.class);
            var ca = sub.from(CentreAgent.class);
            sub.select(cm.get("memberId"))
                .where(
                    cb.equal(cm.get("memberId"), root.get("id")),
                    cb.isNull(cm.get("leftOn")),
                    cb.equal(ca.get("centreId"), cm.get("centreId")),
                    cb.isNull(ca.get("endDate")),
                    cb.equal(ca.get("agentUserId"), filter.userId())
                );
            return cb.or(createdByMe, cb.exists(sub));
        };
    }
}
