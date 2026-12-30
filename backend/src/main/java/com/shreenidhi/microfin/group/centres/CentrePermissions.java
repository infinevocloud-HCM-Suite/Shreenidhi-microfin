package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission catalogue constants for group centre management (T-42). */
public final class CentrePermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Centres: list, details, members and history",
        loanType = RoleLoanType.GROUP,
        sortOrder = 320,
        scopeApplies = true
    )
    public static final String VIEW = "centre.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Centres: create a centre",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 321,
        scopeApplies = true
    )
    public static final String CREATE = "centre.create";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Centres: edit details, status and agent",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 322,
        scopeApplies = true
    )
    public static final String EDIT = "centre.edit";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Centres: add/remove members and set leader",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 323,
        scopeApplies = true
    )
    public static final String MANAGE_MEMBERS = "centre.members.manage";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Centres: request size increase",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 324,
        scopeApplies = true
    )
    public static final String SIZE_REQUEST = "centre.size.request";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Centres: approve or reject size requests",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 325,
        scopeApplies = true
    )
    public static final String SIZE_APPROVE = "centre.size.approve";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Centres: hold as collection agent",
        loanType = RoleLoanType.GROUP,
        sortOrder = 326,
        scopeApplies = false
    )
    public static final String HOLD = "centre.hold";

    private CentrePermissions() {
    }
}
