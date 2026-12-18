package com.shreenidhi.microfin.ledger.reversal;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for receipt reversals and cheque bounces (T-38, seeded in V19). */
public final class ReversalPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Receipt reversals: view requests",
        loanType = RoleLoanType.BOTH,
        sortOrder = 560,
        scopeApplies = true
    )
    public static final String COLLECTION_REVERSAL_VIEW = "collection.reversal.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = COLLECTION_REVERSAL_VIEW,
        label = "Ask to reverse a receipt or report a cheque bounce",
        loanType = RoleLoanType.BOTH,
        sortOrder = 561,
        scopeApplies = true
    )
    public static final String COLLECTION_REVERSAL_REQUEST = "collection.reversal.request";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = COLLECTION_REVERSAL_VIEW,
        label = "Approve or reject a receipt reversal",
        loanType = RoleLoanType.BOTH,
        sortOrder = 562,
        scopeApplies = true
    )
    public static final String COLLECTION_REVERSAL_APPROVE = "collection.reversal.approve";

    private ReversalPermissions() {
    }
}
