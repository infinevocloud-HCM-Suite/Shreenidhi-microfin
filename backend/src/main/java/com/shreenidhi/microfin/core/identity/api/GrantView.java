package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.security.DataScope;

/** Permission grant view inside {@link RoleDetail}. */
public record GrantView(String code, DataScope dataScope) {
}

