package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Core platform permission constants seeded by V3/V6/V7/V9 and verified against {@code sn_core.permission}. */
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
        kind = PermissionKind.SCREEN,
        label = "Roles",
        loanType = RoleLoanType.BOTH,
        sortOrder = 820,
        scopeApplies = false
    )
    public static final String ROLE_VIEW = "role.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = ROLE_VIEW,
        label = "Add, edit, deactivate roles and their permissions",
        loanType = RoleLoanType.BOTH,
        sortOrder = 821,
        scopeApplies = false
    )
    public static final String ROLE_EDIT = "role.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ROLE_VIEW,
        label = "Read the permission catalogue (Roles)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 20,
        scopeApplies = false
    )
    public static final String PERMISSION_VIEW = "permission.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Users",
        loanType = RoleLoanType.BOTH,
        sortOrder = 830,
        scopeApplies = true
    )
    public static final String USER_VIEW = "user.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = USER_VIEW,
        label = "Add and edit users, their roles and branches",
        loanType = RoleLoanType.BOTH,
        sortOrder = 831,
        scopeApplies = true
    )
    public static final String USER_EDIT = "user.edit";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = USER_VIEW,
        label = "Deactivate and reactivate users",
        loanType = RoleLoanType.BOTH,
        sortOrder = 832,
        scopeApplies = true
    )
    public static final String USER_DEACTIVATE = "user.deactivate";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = USER_VIEW,
        label = "Reset a user's password and unlock the account",
        loanType = RoleLoanType.BOTH,
        sortOrder = 810,
        scopeApplies = false
    )
    public static final String USER_PASSWORD_RESET = "user.password.reset";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = USER_VIEW,
        label = "See a user's active sessions",
        loanType = RoleLoanType.BOTH,
        sortOrder = 811,
        scopeApplies = false
    )
    public static final String USER_SESSION_VIEW = "user.session.view";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = USER_VIEW,
        label = "End a user's sessions",
        loanType = RoleLoanType.BOTH,
        sortOrder = 812,
        scopeApplies = false
    )
    public static final String USER_SESSION_END = "user.session.end";

    private CorePermissions() {
    }
}
