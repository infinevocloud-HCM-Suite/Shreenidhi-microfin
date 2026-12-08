package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import java.util.Set;

/** Effective data scope and branch constraints for a single permission check. */
public record ScopeFilter(
    String code,
    DataScope scope,
    Long userId,
    Set<Long> branchIds
) {

    public ScopeFilter {
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
    }

    public boolean isAll() {
        return scope == DataScope.ALL;
    }

    public boolean isBranch() {
        return scope == DataScope.BRANCH;
    }

    public boolean isOwn() {
        return scope == DataScope.OWN;
    }

    public boolean allowsBranch(Long branchId) {
        return isAll() || (branchId != null && branchIds.contains(branchId));
    }

    public void assertBranch(Long branchId) {
        if (!allowsBranch(branchId)) {
            throw new ForbiddenException("Access denied outside branch scope");
        }
    }

    /** Returns non-empty branch id set suitable for SQL/JPQL {@code IN (:branchIds)} predicates. */
    public Set<Long> branchParam() {
        return branchIds.isEmpty() ? Set.of(-1L) : branchIds;
    }

    /** Intersects this scope with an optional user-supplied branch filter; never widens access. */
    public ScopeFilter narrowToBranch(Long branchId) {
        if (branchId == null) {
            return this;
        }
        if (isAll()) {
            return new ScopeFilter(code, DataScope.BRANCH, userId, Set.of(branchId));
        }
        if (allowsBranch(branchId)) {
            return new ScopeFilter(code, scope, userId, Set.of(branchId));
        }
        return new ScopeFilter(code, scope, userId, Set.of());
    }
}

