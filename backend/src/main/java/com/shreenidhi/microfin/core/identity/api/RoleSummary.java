package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.math.BigDecimal;

/** Summary row returned by {@code GET /api/roles}. */
public record RoleSummary(
    Long id,
    String code,
    String name,
    RoleLoanType appliesTo,
    boolean systemRole,
    boolean singleBranch,
    BigDecimal penaltyWaiveLimit,
    boolean active,
    long activeUserCount,
    int grantCount
) {
}

