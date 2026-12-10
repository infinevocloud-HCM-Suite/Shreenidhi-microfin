package com.shreenidhi.microfin.core.identity.api;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.auth.ClientKind;
import java.time.OffsetDateTime;

/** Live session summary returned by admin session endpoints (never carries token values or hashes). */
public record SessionInfo(
    String sessionId,
    ClientKind clientKind,
    String device,
    String ip,
    OffsetDateTime startedAt,
    OffsetDateTime lastActiveAt,
    OffsetDateTime expiresAt,
    LoanType workspace
) {
}
