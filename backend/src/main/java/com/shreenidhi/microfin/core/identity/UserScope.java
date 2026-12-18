package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enforces row-level data scope on {@link User} queries and single-user actions (T-24 rule 20).
 */
@Service
@RequiredArgsConstructor
public class UserScope {

    private final UserBranchRepository userBranchRepository;

    /** Builds a JPA specification restricting visible users to {@code filter} and excluding {@code id = 1}. */
    public Specification<User> visible(ScopeFilter filter) {
        Specification<User> excludeSystem = (root, query, cb) -> cb.notEqual(root.get("id"), SystemUser.ID);
        if (filter.isAll()) {
            return excludeSystem;
        }
        if (filter.isOwn()) {
            return excludeSystem.and((root, query, cb) -> cb.equal(root.get("id"), filter.userId()));
        }
        // BRANCH scope: user must hold at least one branch in filter.branchIds()
        return excludeSystem.and((root, query, cb) -> {
            if (filter.branchIds().isEmpty()) {
                return cb.disjunction();
            }
            Subquery<Long> sub = query.subquery(Long.class);
            Root<UserBranch> ub = sub.from(UserBranch.class);
            sub.select(ub.get("id"))
                .where(
                    cb.equal(ub.get("userId"), root.get("id")),
                    ub.get("branchId").in(filter.branchIds())
                );
            return cb.exists(sub);
        });
    }

    /** Throws {@link ForbiddenException} when {@code targetUserId} is outside the caller's scope for {@code code}. */
    @Transactional(readOnly = true)
    public void assertVisible(String permissionCode, Long targetUserId) {
        ScopeFilter filter = DataScopes.filter(permissionCode);
        if (filter.isAll()) {
            return;
        }
        if (filter.isOwn()) {
            if (!targetUserId.equals(filter.userId())) {
                throw new ForbiddenException("Access denied outside own scope");
            }
            return;
        }
        if (filter.branchIds().isEmpty()
            || !userBranchRepository.existsByUserIdAndBranchIdIn(targetUserId, filter.branchIds())) {
            throw new ForbiddenException("Access denied outside branch scope");
        }
    }
}

