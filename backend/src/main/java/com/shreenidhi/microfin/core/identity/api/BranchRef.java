package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Branch assignment reference in user detail and user form options. */
public record BranchRef(
    Long id,
    String code,
    String name,
    RoleLoanType branchType,
    boolean active,
    boolean primary
) {
}

