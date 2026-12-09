package com.shreenidhi.microfin.core.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Own password change payload (`POST /api/auth/password`). */
public record ChangePasswordRequest(
    @NotBlank @Size(max = 128) String currentPassword,
    @NotBlank @Size(max = 128) String newPassword
) {
}
