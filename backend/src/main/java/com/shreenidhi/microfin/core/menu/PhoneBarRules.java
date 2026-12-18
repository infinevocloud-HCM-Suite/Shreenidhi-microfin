package com.shreenidhi.microfin.core.menu;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.RoleRules;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure validation rules for per-role phone bottom-bar shortcuts (T-06 rule 16). */
final class PhoneBarRules {

    static final int MAX_SLOTS = 4;
    private static final String FIELD = "itemKeys";

    private PhoneBarRules() {
    }

    static List<FieldValidationError> validate(
        RoleLoanType roleLoanType,
        Set<String> grantedCodes,
        List<String> itemKeys,
        Map<String, MenuItemMeta> itemsByKey
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        if (itemKeys.size() > MAX_SLOTS) {
            errors.add(new FieldValidationError(
                FIELD,
                "PHONE_BAR_TOO_MANY",
                "At most " + MAX_SLOTS + " phone bar shortcuts are allowed"
            ));
        }

        Set<String> seen = new HashSet<>();
        for (String key : itemKeys) {
            if (!seen.add(key)) {
                errors.add(new FieldValidationError(
                    FIELD,
                    "PHONE_BAR_DUPLICATE",
                    "Duplicate shortcut menu item: " + key
                ));
                continue;
            }
            MenuItemMeta item = itemsByKey.get(key);
            if (item == null || item.kind() != MenuItemKind.ITEM) {
                errors.add(new FieldValidationError(
                    FIELD,
                    "PHONE_BAR_UNKNOWN",
                    "Unknown or non-screen menu item: " + key
                ));
                continue;
            }
            if (!item.phoneBarAllowed()) {
                errors.add(new FieldValidationError(
                    FIELD,
                    "PHONE_BAR_NOT_ALLOWED",
                    "Menu item is not allowed on the phone bottom bar: " + key
                ));
            }
            if (!RoleRules.fits(roleLoanType, item.loanType())) {
                errors.add(new FieldValidationError(
                    FIELD,
                    "PHONE_BAR_LOAN_TYPE",
                    "Menu item " + key + " (" + item.loanType() + ") does not fit role loan type " + roleLoanType
                ));
            }
            if (item.permissionCode() == null || !grantedCodes.contains(item.permissionCode())) {
                errors.add(new FieldValidationError(
                    FIELD,
                    "PHONE_BAR_NOT_GRANTED",
                    "Role does not grant permission for menu item: " + key
                ));
            }
        }
        return List.copyOf(errors);
    }

    record MenuItemMeta(
        String key,
        MenuItemKind kind,
        boolean phoneBarAllowed,
        RoleLoanType loanType,
        String permissionCode
    ) {
    }
}
