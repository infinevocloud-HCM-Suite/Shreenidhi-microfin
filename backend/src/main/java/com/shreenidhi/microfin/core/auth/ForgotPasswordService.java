package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.PasswordPolicy.PolicyViolation;
import com.shreenidhi.microfin.core.auth.RefreshTokens.NewToken;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetToken;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Self-service forgot-password request and token-based reset (T-40). */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForgotPasswordService {

    public static final String TEMPLATE_CODE = "password-reset";
    public static final String CODE_TOKEN_INVALID = "RESET_TOKEN_INVALID";

    private static final int MAX_IP_LEN = 45;

    private final UserLoginRepository userLoginRepository;
    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordPolicy passwordPolicy;
    private final PasswordEncoder passwordEncoder;
    private final SessionRevoker sessionRevoker;
    private final LoginAuditWriter loginAuditWriter;
    private final AuditLogService auditLogService;
    private final Mailer mailer;
    private final AuthProperties authProperties;
    private final Clock clock;

    /**
     * Issues a single-use reset token and emails the reset link after commit when {@code email} belongs
     * to an active, non-system user outside the cooldown window. Never reveals account existence.
     */
    @Transactional
    public void requestReset(String email, String ip) {
        if (email == null || email.isBlank()) {
            return;
        }
        String normalized = email.trim();
        UserLogin login = userLoginRepository.findByEmail(normalized).orElse(null);
        if (login == null || !login.isActive() || SystemUser.ID == login.getId()) {
            return;
        }
        User user = userRepository.findByLoginId(login.getId()).orElse(null);
        if (user == null || !user.isActive()) {
            return;
        }

        LocalDateTime now = AppTime.now(clock);
        long cooldownSeconds = authProperties.getPasswordReset().getCooldownSeconds();
        if (cooldownSeconds > 0
            && tokenRepository.existsLiveCreatedAfter(login.getId(), now.minusSeconds(cooldownSeconds), now)) {
            return;
        }

        JobActor.set(SystemUser.ID);
        try {
            tokenRepository.revokeUnusedByLoginId(login.getId(), now, SystemUser.ID);

            NewToken generated = RefreshTokens.generate();
            long ttlMinutes = authProperties.getPasswordReset().getTtlMinutes();

            PasswordResetToken row = new PasswordResetToken();
            row.setLoginId(login.getId());
            row.setTokenHash(generated.hash());
            row.setExpiresAt(now.plusMinutes(ttlMinutes));
            row.setRequestedIp(truncateIp(ip));
            tokenRepository.save(row);

            String resetUrl = buildResetUrl(generated.value());
            String displayName = displayNameOf(user, login);
            MailMessage message = new MailMessage(
                List.of(login.getEmail()),
                "Shreenidhi Finance — Reset your password",
                TEMPLATE_CODE,
                Map.of(
                    "displayName", displayName,
                    "resetUrl", resetUrl,
                    "ttlMinutes", ttlMinutes
                ),
                List.of()
            );
            sendAfterCommit(message);
        } finally {
            JobActor.clear();
        }
    }

    /**
     * Validates the reset token, enforces the password policy, updates the password, clears any lockout,
     * revokes all live sessions, and records audit entries.
     */
    @Transactional
    public void completeReset(String rawToken, String newPassword, String ip) {
        if (rawToken == null || rawToken.isBlank()) {
            throw invalidTokenException();
        }
        String tokenHash = RefreshTokens.hash(rawToken.trim());
        PasswordResetToken token = tokenRepository.findForUpdateByTokenHash(tokenHash)
            .orElseThrow(ForgotPasswordService::invalidTokenException);

        LocalDateTime now = AppTime.now(clock);
        if (token.getUsedAt() != null || token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw invalidTokenException();
        }

        UserLogin login = userLoginRepository.findForUpdateById(token.getLoginId())
            .filter(ul -> ul.isActive() && !ul.getId().equals(SystemUser.ID))
            .orElseThrow(ForgotPasswordService::invalidTokenException);
        User user = userRepository.findByLoginId(login.getId())
            .filter(User::isActive)
            .orElseThrow(ForgotPasswordService::invalidTokenException);

        List<PolicyViolation> violations = passwordPolicy.check(
            newPassword, login.getUsername(), login.getEmail(), login.getPasswordHash());
        if (!violations.isEmpty()) {
            throw new FieldValidationException(PasswordPolicy.toFieldErrors(violations));
        }

        JobActor.set(user.getId());
        try {
            Map<String, Object> before = snapshotState(login);

            login.setPasswordHash(passwordEncoder.encode(newPassword));
            login.setMustResetPassword(false);
            login.setFailedAttempts(0);
            login.setLockedUntil(null);
            userLoginRepository.save(login);

            token.setUsedAt(now);
            token.setUsedIp(truncateIp(ip));
            tokenRepository.save(token);

            sessionRevoker.revokeAll(login.getId(), RevokeReason.PASSWORD_RESET);

            loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.PASSWORD_RESET, ip);
            auditLogService.record(new AuditEvent(
                "sn_core",
                "user_login",
                login.getId(),
                AuditAction.UPDATE,
                before,
                snapshotState(login),
                "forgot password reset"
            ));
        } finally {
            JobActor.clear();
        }
    }

    private void sendAfterCommit(MailMessage message) {
        Runnable sender = () -> {
            try {
                mailer.send(message);
            } catch (RuntimeException ex) {
                log.warn("Failed to send password reset email: {}", ex.getClass().getSimpleName());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sender.run();
                }
            });
        } else {
            sender.run();
        }
    }

    private String buildResetUrl(String rawToken) {
        String base = authProperties.getPasswordReset().getBaseUrl();
        String trimmed = (base == null || base.isBlank()) ? "http://localhost:5173" : base.trim();
        String normalizedBase = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        return normalizedBase + "/reset-password?token=" + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
    }

    private static String displayNameOf(User user, UserLogin login) {
        String first = user.getFirstName() == null ? "" : user.getFirstName().trim();
        String last = user.getLastName() == null ? "" : user.getLastName().trim();
        String full = (first + " " + last).trim();
        return full.isEmpty() ? login.getUsername() : full;
    }

    private static String truncateIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        return ip.length() > MAX_IP_LEN ? ip.substring(0, MAX_IP_LEN) : ip;
    }

    private static Map<String, Object> snapshotState(UserLogin login) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mustResetPassword", login.isMustResetPassword());
        map.put("lockedUntil", login.getLockedUntil() == null ? null : login.getLockedUntil().toString());
        return map;
    }

    private static RuleViolationException invalidTokenException() {
        return new RuleViolationException(CODE_TOKEN_INVALID, "This password reset link is invalid or has expired");
    }
}
