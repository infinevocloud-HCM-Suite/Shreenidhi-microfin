package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Public session revocation service used by auth, admin endpoints, and T-24 (T-04 rule 10, §6). */
@Service
@RequiredArgsConstructor
public class SessionRevoker {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserLoginRepository userLoginRepository;
    private final UserRepository userRepository;
    private final SessionGuard sessionGuard;
    private final Clock clock;

    /**
     * Revokes every live refresh token for {@code loginId}, advances {@code sessions_valid_after},
     * and evicts the guard cache after commit so active JWTs are rejected immediately on this instance.
     */
    @Transactional
    public void revokeAll(Long loginId, RevokeReason reason) {
        LocalDateTime now = AppTime.now(clock);
        LocalDateTime cutOff = now.truncatedTo(ChronoUnit.SECONDS);
        UserLogin login = userLoginRepository.findForUpdateById(loginId).orElse(null);
        if (login != null) {
            login.setSessionsValidAfter(cutOff);
            userLoginRepository.save(login);
        }
        Long actor = CurrentUsers.find().map(CurrentUser::userId).orElse(SystemUser.ID);
        refreshTokenRepository.revokeLiveByLoginId(loginId, reason, now, actor);
        userRepository.findByLoginId(loginId).ifPresent(user -> evictAfterCommit(user.getId()));
    }

    /** Revokes a single live session family belonging to {@code loginId}. Returns {@code false} if none live. */
    @Transactional
    public boolean revokeSession(Long loginId, String familyId, RevokeReason reason) {
        LocalDateTime now = AppTime.now(clock);
        List<RefreshToken> live = refreshTokenRepository.findLiveByFamily(familyId, now).stream()
            .filter(rt -> loginId.equals(rt.getLoginId()))
            .toList();
        if (live.isEmpty()) {
            return false;
        }
        Long actor = CurrentUsers.find().map(CurrentUser::userId).orElse(SystemUser.ID);
        return refreshTokenRepository.revokeLiveByFamily(familyId, reason, now, actor) > 0;
    }

    /** Revokes every live session except {@code keepFamilyId} and sets {@code sessions_valid_after} for rule 7. */
    @Transactional
    public void revokeOthers(Long loginId, String keepFamilyId, RevokeReason reason) {
        LocalDateTime now = AppTime.now(clock);
        LocalDateTime cutOff = now.truncatedTo(ChronoUnit.SECONDS);
        UserLogin login = userLoginRepository.findForUpdateById(loginId).orElse(null);
        if (login != null) {
            login.setSessionsValidAfter(cutOff);
            userLoginRepository.save(login);
        }
        Long actor = CurrentUsers.find().map(CurrentUser::userId).orElse(SystemUser.ID);
        refreshTokenRepository.revokeOtherLiveFamilies(loginId, keepFamilyId, reason, now, actor);
        userRepository.findByLoginId(loginId).ifPresent(user -> evictAfterCommit(user.getId()));
    }

    private void evictAfterCommit(Long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sessionGuard.evict(userId);
                }
            });
        } else {
            sessionGuard.evict(userId);
        }
    }
}
