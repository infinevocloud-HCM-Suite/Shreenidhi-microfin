package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission catalogue constants for geographic location masters (T-23, seeded in V13). */
public final class LocationPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Locations",
        loanType = RoleLoanType.BOTH,
        sortOrder = 840,
        scopeApplies = false
    )
    public static final String LOCATION_VIEW = "location.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = LOCATION_VIEW,
        label = "Add, edit, deactivate states, regions and branches",
        loanType = RoleLoanType.BOTH,
        sortOrder = 841,
        scopeApplies = false
    )
    public static final String LOCATION_EDIT = "location.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read states, regions and branches (pickers)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 845,
        scopeApplies = false
    )
    public static final String LOCATION_READ = "location.read";

    private LocationPermissions() {
    }
}
