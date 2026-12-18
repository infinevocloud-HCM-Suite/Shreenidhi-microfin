package com.shreenidhi.microfin.core.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Login credentials payload (`POST /api/auth/login`). */
public record LoginRequest(
    @NotBlank @Size(max = 120) String username,
    @NotBlank @Size(max = 128) String password
) {
}
