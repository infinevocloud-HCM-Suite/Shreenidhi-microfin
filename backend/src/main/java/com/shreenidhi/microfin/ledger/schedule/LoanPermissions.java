package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Permission constants for loan EMI quotes and rate overrides seeded in V11. */
public final class LoanPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "EMI Calculator: quote instalments before applying",
        loanType = RoleLoanType.BOTH,
        sortOrder = 300,
        scopeApplies = false
    )
    public static final String LOAN_QUOTE = "loan.quote";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Quote or apply with a rate other than the product rate",
        loanType = RoleLoanType.BOTH,
        sortOrder = 301,
        scopeApplies = false
    )
    public static final String LOAN_RATE_OVERRIDE = "loan.rate.override";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Override fee percent or disbursed amount",
        loanType = RoleLoanType.BOTH,
        sortOrder = 302,
        scopeApplies = false
    )
    public static final String LOAN_OVERRIDE_TERMS = "loan.override_terms";

    private LoanPermissions() {
    }
}
