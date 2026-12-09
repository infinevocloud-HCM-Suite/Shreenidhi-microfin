package com.shreenidhi.microfin.core.identity.api;

/** One-time temporary password returned by admin reset (`POST /api/users/{id}/password-reset`). */
public record TemporaryPasswordView(String temporaryPassword) {
}
