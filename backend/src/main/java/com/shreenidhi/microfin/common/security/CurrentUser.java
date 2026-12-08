package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Authenticated actor placed in the Spring SecurityContext; the sole source of identity, permissions, and scope. */
public record CurrentUser(
    Long userId,
    String username,
    String displayName,
    LoanType loanType,
    Set<Long> branchIds,
    Map<String, DataScope> grants
) {

    public CurrentUser {
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        grants = grants == null ? Map.of() : Map.copyOf(grants);
    }

    /** Convenience constructor for callers/tests supplying raw action codes (default scope ALL). */
    public CurrentUser(
        Long userId,
        String username,
        String displayName,
        LoanType loanType,
        Set<Long> branchIds,
        Set<String> actions
    ) {
        this(
            userId,
            username,
            displayName,
            loanType,
            branchIds,
            actions == null
                ? Map.of()
                : actions.stream().collect(Collectors.toUnmodifiableMap(a -> a, a -> DataScope.ALL))
        );
    }

    public Set<String> actions() {
        return grants.keySet();
    }

    public boolean hasAction(String action) {
        return action != null && grants.containsKey(action);
    }

    public Optional<DataScope> scopeOf(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(grants.get(code));
    }
}
