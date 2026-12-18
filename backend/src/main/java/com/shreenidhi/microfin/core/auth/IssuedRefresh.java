package com.shreenidhi.microfin.core.auth;

import java.time.OffsetDateTime;

/** Result of creating or rotating a refresh-token row (T-04 §6). */
public record IssuedRefresh(
    String familyId,
    String value,
    OffsetDateTime expiresAt
) {
}
