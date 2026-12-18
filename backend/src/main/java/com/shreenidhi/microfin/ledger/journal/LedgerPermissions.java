package com.shreenidhi.microfin.ledger.journal;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for general-ledger reporting seeded in V12. */
public final class LedgerPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Ledger: trial balance",
        loanType = RoleLoanType.BOTH,
        sortOrder = 410,
        scopeApplies = false
    )
    public static final String TRIAL_BALANCE_VIEW = "ledger.trial_balance.view";

    private LedgerPermissions() {
    }
}
