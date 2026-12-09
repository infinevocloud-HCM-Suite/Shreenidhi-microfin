package com.shreenidhi.microfin.common.security.token;

/** Fast active-account and {@code sessions_valid_after} check run after JWT verification (T-04 rule 11). */
public interface SessionGuard {

    boolean accepts(long userId, long iatEpochSeconds);

    void evict(long userId);
}
