package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.group.members.domain.Member;
import org.springframework.data.jpa.domain.Specification;

/**
 * OWN-scope predicate for {@link Member}.
 *
 * <p>In T-41, OWN covers members created by the user within their allowed branches. T-42 (Centres) will extend this
 * predicate to also include members belonging to centres currently held by the user via {@code centre_agent}.
 */
final class MemberScope {

    private MemberScope() {
    }

    static Specification<Member> own(ScopeFilter filter) {
        return (root, query, cb) -> cb.equal(root.get("createdBy"), filter.userId());
    }
}

