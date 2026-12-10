package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.LoanType;
import java.time.OffsetDateTime;
import java.util.List;

/** Staff user detail with unmasked phone returned only by {@code GET /api/users/{id}/edit}. */
public record UserEditView(
    Long id,
    String username,
    String email,
    String phone,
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

    public UserEditView {
        roles = roles == null ? List.of() : List.copyOf(roles);
        branches = branches == null ? List.of() : List.copyOf(branches);
        workspaces = workspaces == null ? List.of() : List.copyOf(workspaces);
    }
}

