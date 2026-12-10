package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.core.auth.api.SessionView;

/** Result of {@link RefreshService#refresh} returned to commit REUSE audits cleanly before HTTP mapping. */
public sealed interface RefreshOutcome {

    /** Refresh succeeded with rotated access and refresh tokens. */
    record Success(SessionView session) implements RefreshOutcome {
    }

    /** Presented token was missing or expired (401 {@code SESSION_EXPIRED}). */
    record Expired() implements RefreshOutcome {
    }

    /** Session or family is revoked (401 {@code SESSION_REVOKED}). */
    record Revoked() implements RefreshOutcome {
    }

    /** Another tab rotated this token within the reuse-grace window (409 {@code REFRESH_RACE}). */
    record Race() implements RefreshOutcome {
    }
}
