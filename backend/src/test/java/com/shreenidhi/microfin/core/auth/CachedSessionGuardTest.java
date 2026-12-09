package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository.SessionStateProjection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link CachedSessionGuard} caching, cut-off, and eviction (T-04 §11 U5). */
class CachedSessionGuardTest {

    private static SessionStateProjection row(boolean loginActive, boolean userActive, LocalDateTime validAfter) {
        return new SessionStateProjection() {
            @Override
            public boolean isLoginActive() {
                return loginActive;
            }

            @Override
            public boolean isUserActive() {
                return userActive;
            }

            @Override
            public LocalDateTime getSessionsValidAfter() {
                return validAfter;
            }
        };
    }

    @Test
    void cachesActiveStateFor30SecondsEnforcesWholeSecondCutoffAndSupportsEviction() {
        UserLoginRepository repo = mock(UserLoginRepository.class);
        AtomicLong nanos = new AtomicLong(0);
        CachedSessionGuard guard = new CachedSessionGuard(repo, Duration.ofSeconds(30), nanos::get);

        LocalDateTime cutOff = LocalDateTime.of(2026, 12, 5, 10, 0, 10);
        long cutOffSec = cutOff.atZone(AppTime.IST).toEpochSecond();

        when(repo.findSessionStateByUserId(7L)).thenReturn(Optional.of(row(true, true, null)));
        assertThat(guard.accepts(7L, cutOffSec)).isTrue();
        assertThat(guard.accepts(7L, cutOffSec)).isTrue();
        verify(repo, times(1)).findSessionStateByUserId(7L);

        guard.evict(7L);
        when(repo.findSessionStateByUserId(7L)).thenReturn(Optional.of(row(true, true, cutOff)));
        assertThat(guard.accepts(7L, cutOffSec - 1)).isFalse();
        assertThat(guard.accepts(7L, cutOffSec)).isTrue();
        verify(repo, times(2)).findSessionStateByUserId(7L);

        // Advance 31 seconds -> expires entry and hits DB again
        nanos.addAndGet(Duration.ofSeconds(31).toNanos());
        when(repo.findSessionStateByUserId(7L)).thenReturn(Optional.of(row(false, true, cutOff)));
        assertThat(guard.accepts(7L, cutOffSec + 5)).isFalse();
        verify(repo, times(3)).findSessionStateByUserId(7L);

        // Inactive user also refused
        when(repo.findSessionStateByUserId(8L)).thenReturn(Optional.of(row(true, false, null)));
        assertThat(guard.accepts(8L, cutOffSec)).isFalse();
    }
}
