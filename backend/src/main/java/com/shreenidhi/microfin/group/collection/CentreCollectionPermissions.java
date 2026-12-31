package com.shreenidhi.microfin.group.collection;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for the Group Centre Collection Sheet screen and queries (T-53). */
public final class CentreCollectionPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Collection: view group centre collection sheet",
        loanType = RoleLoanType.GROUP,
        sortOrder = 405,
        scopeApplies = true
    )
    public static final String VIEW = "collection.centre_sheet.view";

    private CentreCollectionPermissions() {
    }
}
