package com.shreenidhi.microfin.core.auth.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.SupportedLanguage;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.time.OffsetDateTime;
import java.util.List;

/** Read-only profile view for the authenticated staff member (`GET /api/auth/me` and `PUT /api/auth/default-workspace`). */
public record ProfileView(
    Long id,
    String username,
    String firstName,
    String lastName,
    String displayName,
    String email,
    String phoneMasked,
    String employeeCode,
    String designation,
    List<LoanType> workspaces,
    LoanType workspace,
    LoanType defaultWorkspace,
    SupportedLanguage preferredLanguage,
    List<RoleRef> roles,
    List<BranchRef> branches,
    OffsetDateTime lastLoginAt
) {
    /** Active role summary. */
    public record RoleRef(String code, String name, RoleLoanType loanType) {
    }

    /** Active workspace branch summary. */
    public record BranchRef(Long id, String code, String name) {
    }
}
