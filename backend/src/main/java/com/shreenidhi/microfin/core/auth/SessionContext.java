package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.core.identity.domain.RefreshToken;

/** Transport metadata and optional existing token row carried when opening or switching a session. */
public record SessionContext(
    ClientKind clientKind,
    String device,
    String ip,
    RefreshToken current
) {

    public static final int MAX_DEVICE_LENGTH = 120;

    public static SessionContext of(ClientKind clientKind, String userAgent, String ip) {
        return new SessionContext(
            clientKind == null ? ClientKind.WEB : clientKind,
            truncateDevice(userAgent),
            ip,
            null
        );
    }

    public static String truncateDevice(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return null;
        }
        String trimmed = userAgent.trim();
        return trimmed.length() > MAX_DEVICE_LENGTH ? trimmed.substring(0, MAX_DEVICE_LENGTH) : trimmed;
    }
}
