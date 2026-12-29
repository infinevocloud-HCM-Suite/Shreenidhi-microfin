package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetToken;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class ForgotPasswordServiceTest {

    private UserLoginRepository userLoginRepository;
    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private PasswordPolicy passwordPolicy;
    private PasswordEncoder passwordEncoder;
    private SessionRevoker sessionRevoker;
    private LoginAuditWriter loginAuditWriter;
    private AuditLogService auditLogService;
    private Mailer mailer;
    private AuthProperties authProperties;
    private Clock clock;
    private ForgotPasswordService service;

    @BeforeEach
    void setUp() {
        userLoginRepository = mock(UserLoginRepository.class);
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        passwordPolicy = mock(PasswordPolicy.class);
        passwordEncoder = mock(PasswordEncoder.class);
        sessionRevoker = mock(SessionRevoker.class);
        loginAuditWriter = mock(LoginAuditWriter.class);
        auditLogService = mock(AuditLogService.class);
        mailer = mock(Mailer.class);
        authProperties = new AuthProperties();
        clock = Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), AppTime.IST);
        service = new ForgotPasswordService(
            userLoginRepository,
            userRepository,
            tokenRepository,
            passwordPolicy,
            passwordEncoder,
            sessionRevoker,
            loginAuditWriter,
            auditLogService,
            mailer,
            authProperties,
            clock
        );
    }

    @Test
    void requestReset_unknownOrInactiveEmail_doesNotSaveOrSendMail() {
        when(userLoginRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        service.requestReset("missing@example.com", "127.0.0.1");

        UserLogin inactiveLogin = activeLogin(10L, "inactive@example.com");
        inactiveLogin.setActive(false);
        when(userLoginRepository.findByEmail("inactive@example.com")).thenReturn(Optional.of(inactiveLogin));
        service.requestReset("inactive@example.com", "127.0.0.1");

        verify(tokenRepository, never()).save(any());
        verify(mailer, never()).send(any());
    }

    @Test
    void requestReset_withinCooldown_doesNotSaveOrSendMail() {
        UserLogin login = activeLogin(10L, "agent@example.com");
        User user = activeUser(20L, 10L);
        when(userLoginRepository.findByEmail("agent@example.com")).thenReturn(Optional.of(login));
        when(userRepository.findByLoginId(10L)).thenReturn(Optional.of(user));
        when(tokenRepository.existsLiveCreatedAfter(eq(10L), any(), any())).thenReturn(true);

        service.requestReset("agent@example.com", "127.0.0.1");

        verify(tokenRepository, never()).save(any());
        verify(mailer, never()).send(any());
    }

    @Test
    void requestReset_validRequest_revokesOldTokensSavesHashAndSendsMail() {
        UserLogin login = activeLogin(10L, "agent@example.com");
        User user = activeUser(20L, 10L);
        when(userLoginRepository.findByEmail("agent@example.com")).thenReturn(Optional.of(login));
        when(userRepository.findByLoginId(10L)).thenReturn(Optional.of(user));
        when(tokenRepository.existsLiveCreatedAfter(eq(10L), any(), any())).thenReturn(false);

        service.requestReset("agent@example.com", "127.0.0.1");

        verify(tokenRepository).revokeUnusedByLoginId(eq(10L), any(), eq(1L));

        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        PasswordResetToken saved = tokenCaptor.getValue();
        assertThat(saved.getLoginId()).isEqualTo(10L);
        assertThat(saved.getTokenHash()).hasSize(64).matches("[0-9a-f]{64}");

        ArgumentCaptor<MailMessage> mailCaptor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailer).send(mailCaptor.capture());
        MailMessage sent = mailCaptor.getValue();
        assertThat(sent.to()).containsExactly("agent@example.com");
        assertThat(sent.templateCode()).isEqualTo("password-reset");
        assertThat(sent.model().get("resetUrl").toString()).contains("/reset-password?token=");
    }

    @Test
    void completeReset_expiredUsedOrRevokedToken_throwsResetTokenInvalid() {
        LocalDateTime now = AppTime.now(clock);

        PasswordResetToken expired = new PasswordResetToken();
        expired.setLoginId(10L);
        expired.setExpiresAt(now.minusMinutes(1));
        when(tokenRepository.findForUpdateByTokenHash(RefreshTokens.hash("tok-exp"))).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.completeReset("tok-exp", "Cedar2026forest", "127.0.0.1"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code")
            .isEqualTo(ForgotPasswordService.CODE_TOKEN_INVALID);

        PasswordResetToken used = new PasswordResetToken();
        used.setLoginId(10L);
        used.setExpiresAt(now.plusMinutes(10));
        used.setUsedAt(now.minusMinutes(1));
        when(tokenRepository.findForUpdateByTokenHash(RefreshTokens.hash("tok-used"))).thenReturn(Optional.of(used));

        assertThatThrownBy(() -> service.completeReset("tok-used", "Cedar2026forest", "127.0.0.1"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code")
            .isEqualTo(ForgotPasswordService.CODE_TOKEN_INVALID);

        PasswordResetToken revoked = new PasswordResetToken();
        revoked.setLoginId(10L);
        revoked.setExpiresAt(now.plusMinutes(10));
        revoked.setRevokedAt(now.minusMinutes(1));
        when(tokenRepository.findForUpdateByTokenHash(RefreshTokens.hash("tok-rev"))).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> service.completeReset("tok-rev", "Cedar2026forest", "127.0.0.1"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code")
            .isEqualTo(ForgotPasswordService.CODE_TOKEN_INVALID);
    }

    private static UserLogin activeLogin(Long id, String email) {
        UserLogin login = new UserLogin();
        login.setId(id);
        login.setUsername("agent1");
        login.setEmail(email);
        login.setPasswordHash("hash");
        login.setActive(true);
        return login;
    }

    private static User activeUser(Long id, Long loginId) {
        User user = new User();
        user.setId(id);
        user.setLoginId(loginId);
        user.setFirstName("Asha");
        user.setLastName("Rao");
        user.setActive(true);
        return user;
    }
}
