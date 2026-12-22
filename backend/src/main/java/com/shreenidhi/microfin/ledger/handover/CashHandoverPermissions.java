package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for daily cash handovers (T-37, seeded in V21). */
public final class CashHandoverPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Cash handover: cash in hand, handovers and shortfalls",
        loanType = RoleLoanType.BOTH,
        sortOrder = 570,
        scopeApplies = true
    )
    public static final String CASH_HANDOVER_VIEW = "cash.handover.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = CASH_HANDOVER_VIEW,
        label = "Declare my cash handover for today",
        loanType = RoleLoanType.BOTH,
        sortOrder = 571,
        scopeApplies = false
    )
    public static final String CASH_HANDOVER_SUBMIT = "cash.handover.submit";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = CASH_HANDOVER_VIEW,
        label = "Confirm cash received from an agent (count and record)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 572,
        scopeApplies = true
    )
    public static final String CASH_HANDOVER_CONFIRM = "cash.handover.confirm";

    private CashHandoverPermissions() {
    }
}
