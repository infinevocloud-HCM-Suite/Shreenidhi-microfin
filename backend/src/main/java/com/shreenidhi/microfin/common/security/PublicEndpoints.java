package com.shreenidhi.microfin.common.security;

import java.util.List;

/**
 * Single source of truth for unauthenticated API paths (spec T-01 rule 11).
 * Used by {@link SecurityConfig} and T-03 endpoint security / PreAuthorize tests.
 */
public final class PublicEndpoints {

    public static final List<String> PATHS = List.of(
        "/api/auth/login",
        "/api/auth/refresh",
        "/api/auth/forgot-password",
        "/api/auth/reset-password"
    );

    private PublicEndpoints() {
    }
}
