package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import java.util.Set;

/**
 * Implicit account permission constants (T-01 rule 9).
 * Granted automatically by {@link ImplicitGrants} according to token stage, and also seeded to ADMIN in V4.
 */
public final class AccountPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "My account",
        loanType = RoleLoanType.BOTH,
        sortOrder = 800,
        scopeApplies = false
    )
    public static final String ACCOUNT_VIEW = ImplicitGrants.ACCOUNT_VIEW;

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Change own password",
        loanType = RoleLoanType.BOTH,
        sortOrder = 801,
        scopeApplies = false
    )
    public static final String ACCOUNT_PASSWORD_CHANGE = ImplicitGrants.ACCOUNT_PASSWORD_CHANGE;

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Pick or switch the workspace",
        loanType = RoleLoanType.BOTH,
        sortOrder = 802,
        scopeApplies = false
    )
    public static final String ACCOUNT_WORKSPACE_PICK = ImplicitGrants.ACCOUNT_WORKSPACE_PICK;

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Log out",
        loanType = RoleLoanType.BOTH,
        sortOrder = 803,
        scopeApplies = false
    )
    public static final String ACCOUNT_LOGOUT = ImplicitGrants.ACCOUNT_LOGOUT;

    public static final Set<String> IMPLICIT = ImplicitGrants.ALL_CODES;

    private AccountPermissions() {
    }
}
