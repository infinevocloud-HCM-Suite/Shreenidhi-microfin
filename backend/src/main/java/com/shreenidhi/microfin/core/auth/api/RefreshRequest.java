package com.shreenidhi.microfin.core.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Refresh token exchange payload ({@code POST /api/auth/refresh}). */
public record RefreshRequest(
    @NotBlank @Size(max = 128) @Pattern(regexp = "\\S+", message = "Refresh token must not contain whitespace") String refreshToken
) {
}
