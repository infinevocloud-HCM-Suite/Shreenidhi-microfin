package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Loan products and settings permission constants seeded by V5 and verified against {@code sn_core.permission}. */
public final class SettingsPermissions {

    @PermissionDef(
        kind = PermissionKind.SCREEN,
        label = "Loan Settings: view",
        loanType = RoleLoanType.BOTH,
        sortOrder = 900,
        scopeApplies = false
    )
    public static final String SETTINGS_VIEW = "settings.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Loan Settings: add and edit products",
        loanType = RoleLoanType.BOTH,
        parent = SETTINGS_VIEW,
        sortOrder = 901,
        scopeApplies = false
    )
    public static final String SETTINGS_PRODUCT_EDIT = "settings.product.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Loan Settings: edit global settings",
        loanType = RoleLoanType.BOTH,
        parent = SETTINGS_VIEW,
        sortOrder = 902,
        scopeApplies = false
    )
    public static final String SETTINGS_APP_EDIT = "settings.app.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Loan Settings: holidays and financial years",
        loanType = RoleLoanType.BOTH,
        parent = SETTINGS_VIEW,
        sortOrder = 903,
        scopeApplies = false
    )
    public static final String SETTINGS_CALENDAR_EDIT = "settings.calendar.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Loan Settings: edit lists",
        loanType = RoleLoanType.BOTH,
        parent = SETTINGS_VIEW,
        sortOrder = 904,
        scopeApplies = false
    )
    public static final String SETTINGS_LOOKUP_EDIT = "settings.lookup.edit";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Loan Settings: change history",
        loanType = RoleLoanType.BOTH,
        parent = SETTINGS_VIEW,
        sortOrder = 905,
        scopeApplies = false
    )
    public static final String SETTINGS_HISTORY_VIEW = "settings.history.view";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read offered products (application forms)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 906,
        scopeApplies = false
    )
    public static final String PRODUCT_READ = "product.read";

    @PermissionDef(
        kind = PermissionKind.API,
        label = "Read lists (all forms)",
        loanType = RoleLoanType.BOTH,
        sortOrder = 907,
        scopeApplies = false
    )
    public static final String LOOKUP_READ = "lookup.read";

    private SettingsPermissions() {
    }
}
