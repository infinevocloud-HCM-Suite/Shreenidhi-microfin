package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.core.settings.AppSettings;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads {@code session.*} limits from {@link AppSettings} and computes token expiry (T-04 rules 5, 8, 16). */
@Component
@RequiredArgsConstructor
public class SessionSettings {

    public static final String KEY_IDLE_OFFICE = "session.idle_minutes_office";
    public static final String KEY_IDLE_APP = "session.idle_minutes_app";
    public static final String KEY_MAX_HOURS = "session.max_hours";
    public static final String KEY_MAX_ACTIVE = "session.max_active";

    private final AppSettings appSettings;

    public Duration idle(ClientKind kind) {
        return Duration.ofMinutes(idleMinutes(kind));
    }

    public int idleMinutes(ClientKind kind) {
        String key = kind == ClientKind.APP ? KEY_IDLE_APP : KEY_IDLE_OFFICE;
        return Math.toIntExact(appSettings.getLong(key));
    }

    public Duration maxLife() {
        return Duration.ofHours(appSettings.getLong(KEY_MAX_HOURS));
    }

    public int maxActive() {
        return Math.toIntExact(appSettings.getLong(KEY_MAX_ACTIVE));
    }

    /** Computes {@code min(issuedAt + idle(kind), sessionStartedAt + maxLife())} (T-04 rule 5). */
    public LocalDateTime computeExpiry(
        LocalDateTime issuedAt,
        LocalDateTime sessionStartedAt,
        ClientKind kind
    ) {
        LocalDateTime idleCap = issuedAt.plus(idle(kind));
        LocalDateTime hardCap = sessionStartedAt.plus(maxLife());
        return idleCap.isBefore(hardCap) ? idleCap : hardCap;
    }
}
