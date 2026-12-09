package com.shreenidhi.microfin.core.auth;

/** Recorded cause when a refresh token row is revoked (T-04 §5 CHECK constraint). */
public enum RevokeReason {
    ROTATED,
    LOGOUT,
    SESSION_LIMIT,
    REUSE,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    ADMIN_ENDED,
    DEACTIVATED,
    ACCESS_CHANGED
}
