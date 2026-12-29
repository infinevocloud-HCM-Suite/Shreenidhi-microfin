package com.shreenidhi.microfin.core.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Payload for {@code POST /api/auth/reset-password}. */
public record ResetPasswordRequest(
    @NotBlank @Size(max = 128) String token,
    @NotBlank @Size(max = 128) String newPassword
) {
}
