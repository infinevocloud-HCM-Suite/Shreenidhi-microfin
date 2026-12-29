package com.shreenidhi.microfin.core.auth.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Payload for {@code POST /api/auth/forgot-password}. */
public record ForgotPasswordRequest(
    @NotBlank @Email @Size(max = 120) String email
) {
}
