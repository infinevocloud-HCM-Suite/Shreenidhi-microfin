package com.shreenidhi.microfin.ledger.accounts;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission action codes for Loan Accounts list, statement, and exports (T-21, seeded in V23). */
public final class LoanAccountPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Loan Accounts: list loans and view loan statement",
        loanType = RoleLoanType.BOTH,
        sortOrder = 530,
        scopeApplies = true
    )
    public static final String LOAN_ACCOUNT_VIEW = "loan.account.view";

    @PermissionDef(
        kind = PermissionKind.BUTTON,
        parent = LOAN_ACCOUNT_VIEW,
        label = "Loan Accounts: export list and loan statement (Excel / PDF)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 531,
        scopeApplies = false
    )
    public static final String LOAN_ACCOUNT_EXPORT = "loan.account.export";

    private LoanAccountPermissions() {
    }
}
