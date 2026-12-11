package com.shreenidhi.microfin.core.menu.api;

import com.shreenidhi.microfin.common.security.RoleLoanType;

/** Phone-bar eligible menu item offered for a role. */
public record PhoneBarOption(
    String key,
    String labelKey,
    String label,
    String icon,
    String permissionCode,
    RoleLoanType loanType
) {
}
