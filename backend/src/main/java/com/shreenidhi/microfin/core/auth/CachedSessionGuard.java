package com.shreenidhi.microfin.core.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository.SessionStateProjection;
import java.time.Duration;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Caches active status and {@code sessions_valid_after} per user for {@code app.auth.session-check-seconds}
 * (T-04 rule 11) so deactivation and cut-off stop requests within ~30s without a DB hit per request.
 */
@Component
public class CachedSessionGuard implements SessionGuard {

    private static final CachedState MISSING_USER = new CachedState(false, false, null);
    private static final int MAX_ENTRIES = 10_000;

    private final UserLoginRepository userLoginRepository;
    private final Cache<Long, CachedState> cache;

    @Autowired
    public CachedSessionGuard(UserLoginRepository userLoginRepository, AuthProperties authProperties) {
        this(userLoginRepository, Duration.ofSeconds(authProperties.getSessionCheckSeconds()), Ticker.systemTicker());
    }

    CachedSessionGuard(UserLoginRepository userLoginRepository, Duration ttl, Ticker ticker) {
        this.userLoginRepository = userLoginRepository;
        this.cache = Caffeine.newBuilder()
            .maximumSize(MAX_ENTRIES)
            .expireAfterWrite(ttl)
            .ticker(ticker)
            .build();
    }

    @Override
    public boolean accepts(long userId, long iatEpochSeconds) {
        CachedState state = cache.get(userId, this::loadState);
        if (state == null || !state.loginActive || !state.userActive) {
            return false;
        }
        return state.validAfterEpochSeconds == null || iatEpochSeconds >= state.validAfterEpochSeconds;
    }

    @Override
    public void evict(long userId) {
        cache.invalidate(userId);
    }

    private CachedState loadState(long userId) {
        return userLoginRepository.findSessionStateByUserId(userId)
            .map(CachedSessionGuard::toCachedState)
            .orElse(MISSING_USER);
    }

    private static CachedState toCachedState(SessionStateProjection row) {
        LocalDateTime cutOff = row.getSessionsValidAfter();
        Long validAfter = cutOff == null ? null : cutOff.atZone(AppTime.IST).toEpochSecond();
        return new CachedState(row.isLoginActive(), row.isUserActive(), validAfter);
    }

    private record CachedState(boolean loginActive, boolean userActive, Long validAfterEpochSeconds) {
    }
}
