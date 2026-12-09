package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ends the current session family on logout and appends a {@code LOGOUT} audit row (T-04 rule 9). */
@Service
@RequiredArgsConstructor
public class LogoutService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginAuditWriter loginAuditWriter;
    private final Clock clock;

    @Transactional
    public void logout(CurrentUser currentUser, String sid, String ip) {
        Long loginId = userRepository.findById(currentUser.userId())
            .map(User::getLoginId)
            .orElse(null);
        if (sid != null && !sid.isBlank()) {
            refreshTokenRepository.revokeLiveByFamily(
                sid, RevokeReason.LOGOUT, AppTime.now(clock), currentUser.userId());
        }
        loginAuditWriter.write(loginId, currentUser.username(), LoginEvent.LOGOUT, ip);
    }
}
