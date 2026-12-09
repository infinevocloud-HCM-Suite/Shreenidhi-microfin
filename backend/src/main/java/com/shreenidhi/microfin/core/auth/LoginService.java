package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles password authentication, lockout serialization, and login/logout audit logging (T-01 rules 1–5, 16, 19–20).
 */
@Service
@RequiredArgsConstructor
public class LoginService {

    private final UserLoginRepository userLoginRepository;
    private final UserRepository userRepository;
    private final Workspaces workspaces;
    private final SessionService sessionService;
    private final LoginAuditWriter loginAuditWriter;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;
    private final AuthProperties authProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public LoginOutcome attempt(String loginId, String password, String ip) {
        String trimmed = loginId == null ? "" : loginId.trim();
        String rawPassword = password == null ? "" : password;
        try {
            return transactionTemplate.execute(status -> attemptInTx(trimmed, rawPassword, ip));
        } finally {
            JobActor.clear();
        }
    }

    @Transactional
    public void logout(CurrentUser currentUser, String ip) {
        Long loginId = userRepository.findById(currentUser.userId())
            .map(User::getLoginId)
            .orElse(null);
        loginAuditWriter.write(loginId, currentUser.username(), LoginEvent.LOGOUT, ip);
    }

    private LoginOutcome attemptInTx(String loginId, String password, String ip) {
        if (loginId.isEmpty()) {
            passwordEncoder.matches(password, dummyPasswordHash);
            JobActor.set(SystemUser.ID);
            loginAuditWriter.write(null, loginId, LoginEvent.LOGIN_FAIL, ip);
            return new LoginOutcome.BadCredentials();
        }

        Optional<UserLogin> found = loginId.contains("@")
            ? userLoginRepository.findForLoginByEmail(loginId)
            : userLoginRepository.findForLoginByUsername(loginId);

        if (found.isEmpty()) {
            passwordEncoder.matches(password, dummyPasswordHash);
            JobActor.set(SystemUser.ID);
            loginAuditWriter.write(null, loginId, LoginEvent.LOGIN_FAIL, ip);
            return new LoginOutcome.BadCredentials();
        }

        UserLogin login = found.get();
        User user = userRepository.findByLoginId(login.getId()).orElse(null);
        JobActor.set(user != null ? user.getId() : SystemUser.ID);

        LocalDateTime now = AppTime.now(clock);
        if (!login.getId().equals(SystemUser.ID) && login.getLockedUntil() != null && login.getLockedUntil().isAfter(now)) {
            passwordEncoder.matches(password, dummyPasswordHash);
            loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOGIN_FAIL, ip);
            return new LoginOutcome.Locked();
        }

        if (login.getId().equals(SystemUser.ID) || !login.isActive() || user == null || !user.isActive()) {
            passwordEncoder.matches(password, login.getPasswordHash());
            loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOGIN_FAIL, ip);
            return new LoginOutcome.BadCredentials();
        }

        if (!passwordEncoder.matches(password, login.getPasswordHash())) {
            loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOGIN_FAIL, ip);
            int nextAttempts = login.getFailedAttempts() + 1;
            int maxFailures = authProperties.getLockout().getMaxFailures();
            if (nextAttempts >= maxFailures) {
                login.setLockedUntil(now.plusMinutes(authProperties.getLockout().getLockMinutes()));
                login.setFailedAttempts(0);
                userLoginRepository.save(login);
                loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOCKED, ip);
                return new LoginOutcome.Locked();
            }
            login.setFailedAttempts(nextAttempts);
            userLoginRepository.save(login);
            return new LoginOutcome.BadCredentials();
        }

        if (workspaces.of(user.getId()).isEmpty()) {
            loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOGIN_FAIL, ip);
            return new LoginOutcome.NoAccess();
        }

        login.setFailedAttempts(0);
        login.setLockedUntil(null);
        login.setLastLoginAt(now);
        userLoginRepository.save(login);
        loginAuditWriter.write(login.getId(), loginId, LoginEvent.LOGIN_OK, ip);
        return new LoginOutcome.Success(sessionService.open(login, user));
    }
}
