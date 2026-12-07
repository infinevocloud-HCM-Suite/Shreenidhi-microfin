package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Set;

/** Authenticated actor placed in the Spring SecurityContext; the sole source of identity and permissions. */
public record CurrentUser(
    Long userId,
    String username,
    String displayName,
    LoanType loanType,
    Set<Long> branchIds,
    Set<String> actions
) {

    public CurrentUser {
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        actions = actions == null ? Set.of() : Set.copyOf(actions);
    }

    public boolean hasAction(String action) {
        return action != null && actions.contains(action);
    }
}

