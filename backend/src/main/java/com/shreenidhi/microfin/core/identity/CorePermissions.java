package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Core platform permission constants seeded by V3 and verified against {@code sn_core.permission}. */
public final class CorePermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Home",
        loanType = RoleLoanType.BOTH,
        sortOrder = 10,
        scopeApplies = false
    )
    public static final String HOME_VIEW = "home.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read the permission catalogue (Roles)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 20,
        scopeApplies = false
    )
    public static final String PERMISSION_VIEW = "permission.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Reset a user's password and unlock the account",
        loanType = RoleLoanType.BOTH,
        sortOrder = 810,
        scopeApplies = false
    )
    public static final String USER_PASSWORD_RESET = "user.password.reset";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "See a user's active sessions",
        loanType = RoleLoanType.BOTH,
        sortOrder = 811,
        scopeApplies = false
    )
    public static final String USER_SESSION_VIEW = "user.session.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "End a user's sessions",
        loanType = RoleLoanType.BOTH,
        sortOrder = 812,
        scopeApplies = false
    )
    public static final String USER_SESSION_END = "user.session.end";

    private CorePermissions() {
    }
}

