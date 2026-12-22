package com.shreenidhi.microfin.ledger.foreclosure;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for loan foreclosure (T-12, seeded in V21). */
public final class ForeclosurePermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Foreclosures: view requests and figures",
        loanType = RoleLoanType.BOTH,
        sortOrder = 580,
        scopeApplies = true
    )
    public static final String FORECLOSURE_VIEW = "foreclosure.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = FORECLOSURE_VIEW,
        label = "Preview and ask for foreclosure of a loan",
        loanType = RoleLoanType.BOTH,
        sortOrder = 581,
        scopeApplies = true
    )
    public static final String FORECLOSURE_REQUEST = "foreclosure.request";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = FORECLOSURE_VIEW,
        label = "Approve or reject a foreclosure",
        loanType = RoleLoanType.BOTH,
        sortOrder = 582,
        scopeApplies = true
    )
    public static final String FORECLOSURE_APPROVE = "foreclosure.approve";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = FORECLOSURE_VIEW,
        label = "Lower the foreclosure rebate (within the product cap, with a reason)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 583,
        scopeApplies = true
    )
    public static final String FORECLOSURE_REBATE_OVERRIDE = "foreclosure.rebate.override";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = FORECLOSURE_VIEW,
        label = "Record the foreclosure settlement receipt",
        loanType = RoleLoanType.BOTH,
        sortOrder = 584,
        scopeApplies = true
    )
    public static final String FORECLOSURE_SETTLE = "foreclosure.settle";

    private ForeclosurePermissions() {
    }
}
