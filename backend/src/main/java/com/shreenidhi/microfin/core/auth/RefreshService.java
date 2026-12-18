package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Exchanges and rotates a refresh token with reuse detection and 10s tab-race grace (T-04 rule 6). */
@Service
@RequiredArgsConstructor
public class RefreshService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserLoginRepository userLoginRepository;
    private final UserRepository userRepository;
    private final Workspaces workspaces;
    private final SessionService sessionService;
    private final SessionSettings sessionSettings;
    private final LoginAuditWriter loginAuditWriter;
    private final AuthProperties authProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public RefreshOutcome refresh(String rawToken, String ip) {
        if (rawToken == null || rawToken.isBlank()) {
            return new RefreshOutcome.Expired();
        }
        try {
            return transactionTemplate.execute(status -> refreshInTx(rawToken, ip));
        } finally {
            JobActor.clear();
        }
    }

    private RefreshOutcome refreshInTx(String rawToken, String ip) {
        String tokenHash = RefreshTokens.hash(rawToken);
        // Lock order (T-04 §8): user_login first, then the token row, same as SessionRevoker, so a concurrent
        // revokeAll and a refresh for the same person serialise instead of deadlocking.
        Optional<Long> owner = refreshTokenRepository.findLoginIdByTokenHash(tokenHash);
        if (owner.isEmpty()) {
            return new RefreshOutcome.Expired();
        }
        UserLogin login = userLoginRepository.findForUpdateById(owner.get()).orElse(null);
        Optional<RefreshToken> found = refreshTokenRepository.findByTokenHashForUpdate(tokenHash);
        if (found.isEmpty()) {
            return new RefreshOutcome.Expired();
        }

        RefreshToken token = found.get();
        User user = userRepository.findByLoginId(token.getLoginId()).orElse(null);
        Long actor = user != null ? user.getId() : SystemUser.ID;
        JobActor.set(actor);

        LocalDateTime now = AppTime.now(clock);

        if (token.getRevokedAt() != null) {
            if (token.getRevokeReason() == RevokeReason.ROTATED) {
                Duration sinceRotate = Duration.between(token.getRevokedAt(), now);
                Duration grace = Duration.ofSeconds(authProperties.getRefresh().getReuseGraceSeconds());
                if (sinceRotate.compareTo(grace) < 0) {
                    return new RefreshOutcome.Race();
                }
                refreshTokenRepository.revokeLiveByFamily(token.getFamilyId(), RevokeReason.REUSE, now, actor);
                if (login != null) {
                    loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.TOKEN_REUSE, ip);
                }
            }
            return new RefreshOutcome.Revoked();
        }

        if (!token.getExpiresAt().isAfter(now)) {
            return new RefreshOutcome.Expired();
        }

        if (login == null
            || login.getId().equals(SystemUser.ID)
            || !login.isActive()
            || user == null
            || !user.isActive()
            || login.isMustResetPassword()) {
            refreshTokenRepository.revokeLiveByFamily(token.getFamilyId(), RevokeReason.ACCESS_CHANGED, now, actor);
            return new RefreshOutcome.Revoked();
        }

        List<LoanType> allowed = workspaces.of(user.getId());
        if (allowed.isEmpty() || (token.getWorkspace() != null && !allowed.contains(token.getWorkspace()))) {
            refreshTokenRepository.revokeLiveByFamily(token.getFamilyId(), RevokeReason.ACCESS_CHANGED, now, actor);
            return new RefreshOutcome.Revoked();
        }

        LocalDateTime nextExpiry = sessionSettings.computeExpiry(
            now, token.getSessionStartedAt(), token.getClientKind());
        if (!nextExpiry.isAfter(now)) {
            return new RefreshOutcome.Expired();
        }

        SessionView view = sessionService.refreshSession(login, user, token, ip);
        return new RefreshOutcome.Success(view);
    }
}
