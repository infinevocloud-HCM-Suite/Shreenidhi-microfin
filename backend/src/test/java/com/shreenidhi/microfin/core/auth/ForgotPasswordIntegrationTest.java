package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.mail.MailMessage;
import com.shreenidhi.microfin.common.mail.MailTemplates;
import com.shreenidhi.microfin.common.mail.Mailer;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetToken;
import com.shreenidhi.microfin.core.identity.domain.PasswordResetTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** Integration tests for T-40 (I1–I6) against Testcontainers MySQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ForgotPasswordIntegrationTest.TestConfig.class})
@ActiveProfiles("test")
class ForgotPasswordIntegrationTest {

    private static final String TEST_SECRET = generateSecret();
    private static final String OLD_PASS = "Tulip2026river";
    private static final String NEW_PASS = "Cedar2026forest";

    @TestConfiguration(proxyBeanMethods = false)
    static class TestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.parse("2026-12-28T06:00:00Z"));
        }

        @Bean
        @Primary
        CapturingMailer capturingMailer(MailTemplates templates) {
            return new CapturingMailer(templates);
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> ref;

        MutableClock(Instant initial) {
            this.ref = new AtomicReference<>(initial);
        }

        void advance(Duration duration) {
            ref.updateAndGet(i -> i.plus(duration));
        }

        void set(Instant instant) {
            ref.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return AppTime.IST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ref.get();
        }
    }

    static class CapturingMailer implements Mailer {
        private final MailTemplates templates;
        final List<MailMessage> sent = new CopyOnWriteArrayList<>();

        CapturingMailer(MailTemplates templates) {
            this.templates = templates;
        }

        @Override
        public void send(MailMessage msg) {
            // Render the Thymeleaf template too so template errors fail tests immediately.
            templates.render(msg.templateCode(), msg.model());
            sent.add(msg);
        }
    }

    private static String generateSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @DynamicPropertySource
    static void registerJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("app.auth.token.secret", () -> TEST_SECRET);
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired MutableClock mutableClock;
    @Autowired CapturingMailer capturingMailer;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PasswordResetTokenRepository tokenRepository;
    @Autowired PasswordResetPurgeJob purgeJob;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserRoleRepository userRoleRepository;

    @BeforeEach
    void setUp() {
        mutableClock.set(Instant.parse("2026-12-28T06:00:00Z"));
        capturingMailer.sent.clear();
        cleanFixtures();
        JobActor.set(SystemUser.ID);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
    }

    @Test
    void I1_I2_forgotPassword_sendsMailForActiveEmail_andIsNeutralForUnknown() throws Exception {
        UserLogin login = createActiveStaff("t40user", "t40user@example.com", false);

        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "t40user@example.com"))))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.accepted").value(true));

        assertThat(capturingMailer.sent).hasSize(1);
        List<PasswordResetToken> tokens = tokenRepository.findAll().stream()
            .filter(t -> t.getLoginId().equals(login.getId()))
            .toList();
        assertThat(tokens).hasSize(1);
        assertThat(tokens.getFirst().getTokenHash()).matches("[0-9a-f]{64}");

        // Unknown email still returns 200 accepted=true and sends no mail
        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "nobody@example.com"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accepted").value(true));
        assertThat(capturingMailer.sent).hasSize(1);
        assertThat(tokenRepository.count()).isEqualTo(1);

        // Invalid email format -> 400 VALIDATION_FAILED
        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "not-an-email"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void I3_I4_I5_resetPassword_validatesPolicy_unlocksAndRevokesSessions_andBlocksReuse() throws Exception {
        UserLogin login = createActiveStaff("t40locked", "t40locked@example.com", true);

        // Log in first? Locked user cannot log in; simulate an existing refresh token to verify revocation.
        jdbcTemplate.update(
            "INSERT INTO sn_core.refresh_token (login_id, family_id, client_kind, workspace, token_hash, device, "
                + "issued_at, session_started_at, expires_at, created_at, created_by) "
                + "VALUES (?, 'fam-t40', 'WEB', 'BUSINESS', ?, 'test', NOW(3), NOW(3), DATE_ADD(NOW(3), INTERVAL 1 HOUR), NOW(3), 1)",
            login.getId(), RefreshTokens.hash("existing-rt"));

        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "t40locked@example.com"))))
            .andExpect(status().isOk());

        assertThat(capturingMailer.sent).hasSize(1);
        String resetUrl = capturingMailer.sent.getFirst().model().get("resetUrl").toString();
        String rawToken = URI.create(resetUrl).getQuery().replace("token=", "");

        // I3: weak password -> 400 VALIDATION_FAILED, token still unused
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", rawToken, "newPassword", "short"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(tokenRepository.findAll().getFirst().getUsedAt()).isNull();

        // I4: valid password -> 204, unlocks account, revokes sessions, writes audit, allows login
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", rawToken, "newPassword", NEW_PASS))))
            .andExpect(status().isNoContent())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        UserLogin updated = userLoginRepository.findById(login.getId()).orElseThrow();
        assertThat(updated.getLockedUntil()).isNull();
        assertThat(updated.getFailedAttempts()).isZero();
        assertThat(updated.isMustResetPassword()).isFalse();
        assertThat(passwordEncoder.matches(NEW_PASS, updated.getPasswordHash())).isTrue();

        Integer liveRtCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sn_core.refresh_token WHERE login_id = ? AND revoked_at IS NULL",
            Integer.class, login.getId());
        assertThat(liveRtCount).isZero();

        Integer auditCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = ?",
            Integer.class, login.getId(), LoginEvent.PASSWORD_RESET.name());
        assertThat(auditCount).isEqualTo(1);

        Integer auditLogCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE schema_name = 'sn_core' AND table_name = 'user_login' "
                + "AND row_id = ? AND action = 'UPDATE' AND reason = 'forgot password reset'",
            Integer.class, login.getId());
        assertThat(auditLogCount).isEqualTo(1);

        var usedToken = tokenRepository.findAll().stream()
            .filter(t -> t.getLoginId().equals(login.getId()))
            .findFirst().orElseThrow();
        assertThat(usedToken.getUsedAt()).isNotNull();
        assertThat(usedToken.getUsedIp()).isNotBlank();

        // Login with new password succeeds
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("username", "t40locked", "password", NEW_PASS))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // I5: reusing same token -> 400 RESET_TOKEN_INVALID
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", rawToken, "newPassword", "Another2026pass"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(ForgotPasswordService.CODE_TOKEN_INVALID));
    }

    @Test
    void I6_purgeJob_deletesOnlyTokensExpiredMoreThan30Days() {
        UserLogin login = createActiveStaff("t40purge", "t40purge@example.com", false);

        PasswordResetToken oldToken = new PasswordResetToken();
        oldToken.setLoginId(login.getId());
        oldToken.setTokenHash(RefreshTokens.hash("old-token"));
        oldToken.setExpiresAt(AppTime.now(mutableClock).minusDays(31));
        tokenRepository.save(oldToken);

        PasswordResetToken recentToken = new PasswordResetToken();
        recentToken.setLoginId(login.getId());
        recentToken.setTokenHash(RefreshTokens.hash("recent-token"));
        recentToken.setExpiresAt(AppTime.now(mutableClock).minusDays(5));
        tokenRepository.save(recentToken);

        purgeJob.run();

        assertThat(tokenRepository.findAll()).extracting(PasswordResetToken::getTokenHash)
            .containsExactly(recentToken.getTokenHash());
    }

    private UserLogin createActiveStaff(String username, String email, boolean locked) {
        Role role = roleRepository.findByCode("T40_AGENT").orElseGet(() -> {
            Role r = new Role();
            r.setCode("T40_AGENT");
            r.setName("T40 Agent");
            r.setLoanType(RoleLoanType.BUSINESS);
            r.setActive(true);
            Role saved = roleRepository.save(r);
            Permission perm = permissionRepository.findByCode("home.view").orElseThrow();
            RolePermission rp = new RolePermission();
            rp.setRoleId(saved.getId());
            rp.setPermissionId(perm.getId());
            rp.setScope(DataScope.ALL);
            rolePermissionRepository.save(rp);
            return saved;
        });

        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setEmail(email);
        login.setPasswordHash(passwordEncoder.encode(OLD_PASS));
        login.setMustResetPassword(false);
        login.setActive(true);
        if (locked) {
            login.setFailedAttempts(5);
            login.setLockedUntil(AppTime.now(mutableClock).plusMinutes(15));
        }
        UserLogin savedLogin = userLoginRepository.save(login);

        User user = new User();
        user.setLoginId(savedLogin.getId());
        user.setFirstName("Test");
        user.setLastName("User");
        user.setActive(true);
        User savedUser = userRepository.save(user);

        UserRole ur = new UserRole();
        ur.setUserId(savedUser.getId());
        ur.setRoleId(role.getId());
        userRoleRepository.save(ur);

        return savedLogin;
    }

    private void cleanFixtures() {
        jdbcTemplate.update("DELETE FROM sn_core.job_run_log WHERE job_name = ?", PasswordResetPurgeJob.JOB_NAME);
        jdbcTemplate.update("DELETE FROM sn_core.password_reset_token");
        jdbcTemplate.update("DELETE FROM sn_core.refresh_token");
        jdbcTemplate.update("DELETE FROM sn_core.login_audit");
        jdbcTemplate.update("DELETE FROM sn_core.audit_log WHERE table_name = 'user_login' AND reason = 'forgot password reset'");
        jdbcTemplate.update("DELETE FROM sn_core.user_branch");
        jdbcTemplate.update("DELETE FROM sn_core.user_role");
        jdbcTemplate.update("DELETE FROM sn_core.users WHERE id <> 1");
        jdbcTemplate.update("DELETE FROM sn_core.user_login WHERE id <> 1");
        jdbcTemplate.update("DELETE FROM sn_core.role_permission WHERE role_id IN (SELECT id FROM sn_core.roles WHERE code = 'T40_AGENT')");
        jdbcTemplate.update("DELETE FROM sn_core.roles WHERE code = 'T40_AGENT'");
    }
}
