package com.shreenidhi.microfin.reports;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Scoped permission action codes for the unified Home dashboard sections (T-22 rule 1, seeded in V34). */
public final class DashboardPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = "home.view",
        label = "Home: portfolio cards (open loans, outstanding, overdue, penalty due)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 11,
        scopeApplies = true
    )
    public static final String PORTFOLIO_VIEW = "dashboard.portfolio.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = "home.view",
        label = "Home: collection cards (expected, collected, efficiency for a period)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 12,
        scopeApplies = true
    )
    public static final String COLLECTION_VIEW = "dashboard.collection.view";

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        parent = "home.view",
        label = "Home: pipeline cards (applications by stage, submitted, disbursed, rejected)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 13,
        scopeApplies = true
    )
    public static final String PIPELINE_VIEW = "dashboard.pipeline.view";

    private DashboardPermissions() {
    }
}

