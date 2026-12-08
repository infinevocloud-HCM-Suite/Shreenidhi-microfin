package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import java.util.Map;
import java.util.Set;

/** Resolved permissions and active workspace branches for a staff user. */
public record Grants(
    Long userId,
    LoanType workspace,
    Set<Long> branchIds,
    Map<String, DataScope> grants
) {

    public Grants {
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        grants = grants == null ? Map.of() : Map.copyOf(grants);
    }

    public AccessClaims toClaims() {
        return new AccessClaims(userId, workspace, branchIds, grants);
    }
}

