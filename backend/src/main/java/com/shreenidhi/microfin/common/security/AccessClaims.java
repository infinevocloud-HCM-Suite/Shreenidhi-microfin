package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Map;
import java.util.Set;

/** Access-token claims contract shared between grant resolution (T-03) and token filter/issuer (T-01, T-04). */
public record AccessClaims(
    Long userId,
    LoanType workspace,
    Set<Long> branchIds,
    Map<String, DataScope> grants
) {

    public AccessClaims {
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        grants = grants == null ? Map.of() : Map.copyOf(grants);
    }
}

