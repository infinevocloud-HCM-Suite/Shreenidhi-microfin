package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import java.util.Set;

/**
 * Implicit account permission constants (T-01 rule 9).
 * Declared independently of {@code common.security.token.ImplicitGrants} (verified equal by U6)
 * and seeded to ADMIN in V6.
 */
public final class AccountPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "My account",
        loanType = RoleLoanType.BOTH,
        sortOrder = 800,
        scopeApplies = false
    )
    public static final String ACCOUNT_VIEW = "account.view";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Change own password",
        loanType = RoleLoanType.BOTH,
        sortOrder = 801,
        scopeApplies = false
    )
    public static final String ACCOUNT_PASSWORD_CHANGE = "account.password.change";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Pick or switch the workspace",
        loanType = RoleLoanType.BOTH,
        sortOrder = 802,
        scopeApplies = false
    )
    public static final String ACCOUNT_WORKSPACE_PICK = "account.workspace.pick";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Log out",
        loanType = RoleLoanType.BOTH,
        sortOrder = 803,
        scopeApplies = false
    )
    public static final String ACCOUNT_LOGOUT = "account.logout";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Load own menu and phone bar",
        loanType = RoleLoanType.BOTH,
        sortOrder = 804,
        scopeApplies = false
    )
    public static final String ACCOUNT_MENU_VIEW = "account.menu.view";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "List my branches (filters)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 805,
        scopeApplies = false
    )
    public static final String ACCOUNT_BRANCHES = "account.branches";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Open a signed document link",
        loanType = RoleLoanType.BOTH,
        sortOrder = 806,
        scopeApplies = false
    )
    public static final String ACCOUNT_FILE_VIEW = "account.file.view";

    @PermissionDef(
        kind = PermissionKind.API,
        parent = ACCOUNT_VIEW,
        label = "Change own preferred language",
        loanType = RoleLoanType.BOTH,
        sortOrder = 807,
        scopeApplies = false
    )
    public static final String ACCOUNT_LANGUAGE_CHANGE = "account.language.change";

    public static final Set<String> IMPLICIT = Set.of(
        ACCOUNT_VIEW,
        ACCOUNT_PASSWORD_CHANGE,
        ACCOUNT_WORKSPACE_PICK,
        ACCOUNT_LOGOUT,
        ACCOUNT_MENU_VIEW,
        ACCOUNT_LANGUAGE_CHANGE
    );

    public static final Set<String> IMPLICIT_FULL = Set.of(
        ACCOUNT_BRANCHES,
        ACCOUNT_FILE_VIEW
    );

    private AccountPermissions() {
    }
}
