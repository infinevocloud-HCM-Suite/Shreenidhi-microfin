package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for penalty viewing and waiving seeded in V15. */
public final class PenaltyPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Penalties of a loan",
        loanType = RoleLoanType.BOTH,
        sortOrder = 540,
        scopeApplies = true
    )
    public static final String PENALTY_VIEW = "penalty.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = PENALTY_VIEW,
        label = "Waive a penalty (within the role limit)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 541,
        scopeApplies = true
    )
    public static final String PENALTY_WAIVE = "penalty.waive";

    private PenaltyPermissions() {
    }
}
