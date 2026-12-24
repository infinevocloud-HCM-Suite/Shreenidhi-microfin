package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission catalogue constants for group member and nominee management. */
public final class MemberPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Members: list, profile and files",
        loanType = RoleLoanType.GROUP,
        sortOrder = 310,
        scopeApplies = true
    )
    public static final String VIEW = "member.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Members: add a member and nominee",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 311,
        scopeApplies = true
    )
    public static final String CREATE = "member.create";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Members: edit profile, nominee, and files",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 312,
        scopeApplies = true
    )
    public static final String EDIT = "member.edit";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Members: change identity details (member and nominee)",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 313,
        scopeApplies = true
    )
    public static final String EDIT_IDENTITY = "member.edit_identity";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Members: set active, inactive or blacklisted",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 314,
        scopeApplies = true
    )
    public static final String STATUS = "member.status";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        label = "Members: see full Aadhaar and PAN",
        loanType = RoleLoanType.GROUP,
        parent = VIEW,
        sortOrder = 315,
        scopeApplies = false
    )
    public static final String VIEW_FULL_ID = "member.view_full_id";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Members: look up by Aadhaar or phone (all branches)",
        loanType = RoleLoanType.GROUP,
        sortOrder = 317,
        scopeApplies = false
    )
    public static final String LOOKUP = "member.lookup";

    private MemberPermissions() {
    }
}
