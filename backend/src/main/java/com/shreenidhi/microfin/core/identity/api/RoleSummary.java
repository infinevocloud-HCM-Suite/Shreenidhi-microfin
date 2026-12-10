package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Summary row returned by {@code GET /api/roles}. */
public record RoleSummary(
    Long id,
    String code,
    String name,
    RoleLoanType appliesTo,
    boolean systemRole,
    boolean singleBranch,
    boolean active,
    long activeUserCount,
    int grantCount
) {
}

