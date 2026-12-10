package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Role reference in user detail and user form options. */
public record RoleRef(
    Long id,
    String code,
    String name,
    RoleLoanType appliesTo,
    boolean active
) {
}

