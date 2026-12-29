package com.shreenidhi.microfin.core.auth.api;

/** Neutral response for {@code POST /api/auth/forgot-password} (anti-enumeration). */
public record ForgotPasswordResponse(boolean accepted) {
}
