package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.PasswordPolicy.PolicyViolation;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Handles own password change and admin password reset with immediate session cut-off (T-01 rules 13–15; T-04 rules 7, 10). */
@Service
@RequiredArgsConstructor
public class PasswordService {

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final TemporaryPasswords temporaryPasswords;
    private final SessionService sessionService;
    private final SessionStore sessionStore;
    private final SessionRevoker sessionRevoker;
    private final LoginAuditWriter loginAuditWriter;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional
    public SessionView changeOwn(
        CurrentUser currentUser,
        String sid,
        String currentPassword,
        String newPassword,
        SessionContext baseCtx
    ) {
        User user = userRepository.findById(currentUser.userId())
            .filter(User::isActive)
            .orElseThrow(() -> new NotFoundException("User", currentUser.userId()));
        UserLogin login = userLoginRepository.findForUpdateById(user.getLoginId())
            .filter(UserLogin::isActive)
            .orElseThrow(() -> new NotFoundException("UserLogin", user.getLoginId()));

        if (!passwordEncoder.matches(currentPassword, login.getPasswordHash())) {
            throw new RuleViolationException("CURRENT_PASSWORD_WRONG", "Current password is incorrect");
        }

        List<PolicyViolation> violations = passwordPolicy.check(
            newPassword, login.getUsername(), login.getEmail(), login.getPasswordHash());
        if (!violations.isEmpty()) {
            throw new FieldValidationException(PasswordPolicy.toFieldErrors(violations));
        }

        login.setPasswordHash(passwordEncoder.encode(newPassword));
        login.setMustResetPassword(false);
        login.setFailedAttempts(0);
        login.setLockedUntil(null);
        userLoginRepository.save(login);

        loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.PASSWORD_RESET, baseCtx.ip());

        if (sid == null || sid.isBlank()) {
            // Leaving PWD stage: revoke any prior tokens, set cut-off before issuing, enforce limit, start session.
            sessionRevoker.revokeAll(login.getId(), RevokeReason.PASSWORD_CHANGED);
            sessionStore.enforceLimit(login.getId(), login.getUsername(), baseCtx.ip());
            return currentUser.loanType() == null
                ? sessionService.open(login, user, baseCtx)
                : sessionService.pick(user.getId(), currentUser.loanType(), null, baseCtx);
        }

        RefreshToken current = refreshTokenRepository.findLiveByFamily(sid, AppTime.now(clock)).stream()
            .filter(rt -> login.getId().equals(rt.getLoginId()))
            .findFirst()
            .orElseThrow(() -> new UnauthenticatedException("SESSION_REVOKED", "Session has been ended"));

        sessionRevoker.revokeOthers(login.getId(), sid, RevokeReason.PASSWORD_CHANGED);
        SessionContext rotatedCtx = new SessionContext(
            current.getClientKind(), current.getDevice(), baseCtx.ip(), current);
        return currentUser.loanType() == null
            ? sessionService.open(login, user, rotatedCtx)
            : sessionService.pick(user.getId(), currentUser.loanType(), sid, rotatedCtx);
    }

    @Transactional
    public String adminReset(Long targetUserId, CurrentUser admin, String ip) {
        if (targetUserId == null || targetUserId.equals(SystemUser.ID)) {
            throw new NotFoundException("User", targetUserId);
        }
        User target = userRepository.findById(targetUserId)
            .filter(User::isActive)
            .orElseThrow(() -> new NotFoundException("User", targetUserId));
        UserLogin login = userLoginRepository.findForUpdateById(target.getLoginId())
            .filter(ul -> ul.isActive() && !ul.getId().equals(SystemUser.ID))
            .orElseThrow(() -> new NotFoundException("User", targetUserId));

        if (target.getId().equals(admin.userId())) {
            throw new RuleViolationException("RESET_OWN_PASSWORD", "Use change-password for your own account");
        }

        Map<String, Object> before = snapshotState(login);

        String temporaryPassword = temporaryPasswords.generate();
        login.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        login.setMustResetPassword(true);
        login.setFailedAttempts(0);
        login.setLockedUntil(null);
        userLoginRepository.save(login);

        sessionRevoker.revokeAll(login.getId(), RevokeReason.PASSWORD_RESET);

        loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.PASSWORD_RESET, ip);
        auditLogService.record(new AuditEvent(
            "sn_core",
            "user_login",
            login.getId(),
            AuditAction.UPDATE,
            before,
            snapshotState(login),
            "admin password reset"
        ));

        return temporaryPassword;
    }

    private static Map<String, Object> snapshotState(UserLogin login) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mustResetPassword", login.isMustResetPassword());
        map.put("lockedUntil", login.getLockedUntil() == null ? null : login.getLockedUntil().toString());
        return map;
    }
}
