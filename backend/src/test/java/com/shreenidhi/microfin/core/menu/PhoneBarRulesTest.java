package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.menu.PhoneBarRules.MenuItemMeta;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for role phone-bar shortcut validation rules (T-06 U4). */
class PhoneBarRulesTest {

    private static final Map<String, MenuItemMeta> ITEMS = Map.of(
        "home", new MenuItemMeta("home", MenuItemKind.ITEM, true, RoleLoanType.BOTH, "home.view"),
        "admin", new MenuItemMeta("admin", MenuItemKind.GROUP, false, RoleLoanType.BOTH, null),
        "users", new MenuItemMeta("users", MenuItemKind.ITEM, false, RoleLoanType.BOTH, "user.view"),
        "biz", new MenuItemMeta("biz", MenuItemKind.ITEM, true, RoleLoanType.BUSINESS, "biz.view"),
        "grp", new MenuItemMeta("grp", MenuItemKind.ITEM, true, RoleLoanType.GROUP, "grp.view"),
        "extra1", new MenuItemMeta("extra1", MenuItemKind.ITEM, true, RoleLoanType.BOTH, "extra1.view"),
        "extra2", new MenuItemMeta("extra2", MenuItemKind.ITEM, true, RoleLoanType.BOTH, "extra2.view")
    );

    @Test
    void reportsEachRuleViolationAndCollectsMultipleErrorsTogether() {
        Set<String> allGranted = Set.of("home.view", "user.view", "biz.view", "grp.view", "extra1.view", "extra2.view");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.BOTH, allGranted, List.of("home", "biz", "grp", "extra1", "extra2"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_TOO_MANY");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.BOTH, allGranted, List.of("home", "home"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_DUPLICATE");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.BOTH, allGranted, List.of("admin"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_UNKNOWN");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.BOTH, allGranted, List.of("users"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_NOT_ALLOWED");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.GROUP, allGranted, List.of("biz"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_LOAN_TYPE");

        assertThat(PhoneBarRules.validate(
            RoleLoanType.BOTH, Set.of(), List.of("home"), ITEMS
        )).extracting(FieldValidationError::code).containsExactly("PHONE_BAR_NOT_GRANTED");

        List<FieldValidationError> multi = PhoneBarRules.validate(
            RoleLoanType.GROUP,
            Set.of("user.view"),
            List.of("users", "admin", "biz"),
            ITEMS
        );
        assertThat(multi).extracting(FieldValidationError::code)
            .containsExactlyInAnyOrder(
                "PHONE_BAR_NOT_ALLOWED",
                "PHONE_BAR_UNKNOWN",
                "PHONE_BAR_LOAN_TYPE",
                "PHONE_BAR_NOT_GRANTED"
            );
    }
}
