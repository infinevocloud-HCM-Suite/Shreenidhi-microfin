package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.core.settings.AppSettings;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SessionSettings} idle vs 12h cap calculation (T-04 §11 U2). */
class SessionSettingsTest {

    @Test
    void computesIdleOrMaxHardCapExpiry() {
        AppSettings appSettings = mock(AppSettings.class);
        when(appSettings.getLong(SessionSettings.KEY_IDLE_OFFICE)).thenReturn(30L);
        when(appSettings.getLong(SessionSettings.KEY_IDLE_APP)).thenReturn(720L);
        when(appSettings.getLong(SessionSettings.KEY_MAX_HOURS)).thenReturn(12L);
        when(appSettings.getLong(SessionSettings.KEY_MAX_ACTIVE)).thenReturn(2L);

        SessionSettings settings = new SessionSettings(appSettings);
        LocalDateTime start = LocalDateTime.of(2026, 12, 5, 9, 0);

        assertThat(settings.computeExpiry(LocalDateTime.of(2026, 12, 5, 10, 0), start, ClientKind.WEB))
            .isEqualTo(LocalDateTime.of(2026, 12, 5, 10, 30));

        assertThat(settings.computeExpiry(LocalDateTime.of(2026, 12, 5, 10, 0), start, ClientKind.APP))
            .isEqualTo(LocalDateTime.of(2026, 12, 5, 21, 0));

        assertThat(settings.computeExpiry(LocalDateTime.of(2026, 12, 5, 20, 45), start, ClientKind.WEB))
            .isEqualTo(LocalDateTime.of(2026, 12, 5, 21, 0));
    }
}
