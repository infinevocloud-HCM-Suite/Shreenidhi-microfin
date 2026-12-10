package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.LoanType;
import java.time.OffsetDateTime;
import java.util.List;

/** Staff user detail returned by user view and write endpoints (phone masked). */
public record UserDetail(
    Long id,
    String username,
    String email,
    String phoneMasked,
    String firstName,
    String lastName,
    String employeeCode,
    String designation,
    boolean active,
    boolean mustResetPassword,
    OffsetDateTime lockedUntil,
    OffsetDateTime lastLoginAt,
    List<RoleRef> roles,
    List<BranchRef> branches,
    Long primaryBranchId,
    List<LoanType> workspaces
) {

    public UserDetail {
        roles = roles == null ? List.of() : List.copyOf(roles);
        branches = branches == null ? List.of() : List.copyOf(branches);
        workspaces = workspaces == null ? List.of() : List.copyOf(workspaces);
    }
}

