package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for loan status and write-off (T-11, seeded in V17). */
public final class LoanStatusPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Loan status: status, days past due and history",
        loanType = RoleLoanType.BOTH,
        sortOrder = 550,
        scopeApplies = true
    )
    public static final String LOAN_STATUS_VIEW = "loan.status.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = LOAN_STATUS_VIEW,
        label = "Write off a loan with money still owed (with a comment)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 551,
        scopeApplies = true
    )
    public static final String LOAN_WRITE_OFF = "loan.write_off";

    private LoanStatusPermissions() {
    }
}
