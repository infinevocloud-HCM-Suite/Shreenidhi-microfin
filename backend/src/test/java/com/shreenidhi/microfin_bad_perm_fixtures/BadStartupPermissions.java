package com.shreenidhi.microfin_bad_perm_fixtures;

import com.shreenidhi.microfin.common.security.PermissionDef;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Negative startup fixture holding an invalid permission code for {@code InvalidPermissionStartupTest}. */
public final class BadStartupPermissions {

    @PermissionDef(kind = PermissionKind.API, label = "Invalid", loanType = RoleLoanType.BOTH, sortOrder = 1)
    public static final String BAD = "Invalid.Code";

    private BadStartupPermissions() {
    }
}

