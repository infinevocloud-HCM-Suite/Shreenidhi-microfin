package com.shreenidhi.microfin.core.menu.api;

import java.util.List;

/** Role's configured phone bottom-bar shortcuts and all eligible items for its loan type. */
public record RolePhoneBarView(
    Long roleId,
    List<String> itemKeys,
    List<PhoneBarOption> options
) {
}
