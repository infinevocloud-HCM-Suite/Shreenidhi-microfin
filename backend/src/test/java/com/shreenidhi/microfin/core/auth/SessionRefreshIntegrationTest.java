package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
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
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** End-to-end integration tests for T-04 (I1–I27) against Testcontainers MySQL 8.4. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SessionRefreshIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class SessionRefreshIntegrationTest {

    private static final String TEST_SECRET = generateSecret();
    private static final String USER_PASS = "Cedar2026river";
    private static final String NEW_PASS = "Banyan2026creek";

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock sessionMutableClock() {
            return new MutableClock(Instant.parse("2026-12-05T03:30:00Z"));
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> ref;

        MutableClock(Instant initial) {
            this.ref = new AtomicReference<>(initial);
        }

        void set(Instant instant) {
            ref.set(instant);
        }

        void advance(Duration duration) {
            ref.updateAndGet(i -> i.plus(duration));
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

    private static String generateSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.token.secret", () -> TEST_SECRET);
        registry.add("app.auth.bootstrap-admin.username", () -> "");
        registry.add("app.auth.bootstrap-admin.password", () -> "");
    }

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired MutableClock mutableClock;
    @Autowired ObjectMapper objectMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired SessionGuard sessionGuard;
    @Autowired RefreshTokenPurgeJob refreshTokenPurgeJob;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger appLogger;
    private final List<String> capturedSecrets = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mutableClock.set(Instant.parse("2026-12-05T03:30:00Z"));
        capturedSecrets.clear();
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        appLogger = (Logger) LoggerFactory.getLogger("com.shreenidhi.microfin");
        logAppender = new ListAppender<>();
        logAppender.start();
        appLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        try {
            assertNoSecretsInLogs();
        } finally {
            if (appLogger != null && logAppender != null) {
                appLogger.detachAppender(logAppender);
            }
            JobActor.clear();
            cleanFixtures();
        }
    }

    private void cleanFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.refresh_token");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code <> 'ADMIN'");
        jdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.login_audit");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.job_run_log WHERE job_name = ?", RefreshTokenPurgeJob.JOB_NAME);
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '30', version = 0 WHERE setting_key = 'session.idle_minutes_office'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '720', version = 0 WHERE setting_key = 'session.idle_minutes_app'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '12', version = 0 WHERE setting_key = 'session.max_hours'");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '2', version = 0 WHERE setting_key = 'session.max_active'");
    }

    @Test // I1
    void flywayV7CreatesColumnsChecksSettingsAndAdminPermissions() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        Integer rtCols = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM information_schema.columns
             WHERE table_schema = 'sn_core' AND table_name = 'refresh_token'
               AND column_name IN ('family_id','client_kind','workspace','session_started_at','revoke_reason','ip')
            """,
            Integer.class);
        assertThat(rtCols).isEqualTo(6);

        Integer validAfterCol = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM information_schema.columns
             WHERE table_schema = 'sn_core' AND table_name = 'user_login'
               AND column_name = 'sessions_valid_after'
            """,
            Integer.class);
        assertThat(validAfterCol).isEqualTo(1);

        User staff = createStaff("check.u", USER_PASS, false, true, true);

        // revoke_reason CHECK
        assertThatThrownBy(() -> jdbc.update(
            """
            INSERT INTO sn_core.refresh_token
              (login_id, family_id, client_kind, token_hash, session_started_at, issued_at, expires_at,
               revoked_at, revoke_reason, created_at, created_by)
            VALUES (?, ?, 'WEB', 'h1', NOW(3), NOW(3), DATE_ADD(NOW(3), INTERVAL 1 HOUR), NOW(3), 'X', NOW(3), 1)
            """,
            staff.getLoginId(), UUID.randomUUID().toString()))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_refresh_token_reason");

        // paired revoked_at / revoke_reason CHECK
        assertThatThrownBy(() -> jdbc.update(
            """
            INSERT INTO sn_core.refresh_token
              (login_id, family_id, client_kind, token_hash, session_started_at, issued_at, expires_at,
               revoked_at, revoke_reason, created_at, created_by)
            VALUES (?, ?, 'WEB', 'h2', NOW(3), NOW(3), DATE_ADD(NOW(3), INTERVAL 1 HOUR), NOW(3), NULL, NOW(3), 1)
            """,
            staff.getLoginId(), UUID.randomUUID().toString()))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_refresh_token_revoked");

        // login_audit TOKEN_REUSE accepted, 'X' rejected
        jdbc.update(
            "INSERT INTO sn_core.login_audit (login_id, username_tried, event, at, created_at, created_by) "
                + "VALUES (?, 'check.u', 'TOKEN_REUSE', NOW(3), NOW(3), 1)",
            staff.getLoginId());
        assertThatThrownBy(() -> jdbc.update(
            "INSERT INTO sn_core.login_audit (login_id, username_tried, event, at, created_at, created_by) "
                + "VALUES (?, 'check.u', 'X', NOW(3), NOW(3), 1)",
            staff.getLoginId()))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_login_audit_event");

        assertThat(jdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'session.idle_minutes_office'",
            String.class)).isEqualTo("30");
        assertThat(jdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'session.idle_minutes_app'",
            String.class)).isEqualTo("720");
        assertThat(jdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'session.max_hours'",
            String.class)).isEqualTo("12");
        assertThat(jdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'session.max_active'",
            String.class)).isEqualTo("2");

        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        List<RolePermission> adminGrants = rolePermissionRepository.findByRoleId(adminRole.getId());
        for (String code : List.of(CorePermissions.USER_SESSION_VIEW, CorePermissions.USER_SESSION_END)) {
            Permission p = permissionRepository.findAll().stream()
                .filter(perm -> code.equals(perm.getCode()))
                .findFirst()
                .orElseThrow();
            assertThat(adminGrants)
                .filteredOn(rp -> p.getId().equals(rp.getPermissionId()))
                .singleElement()
                .satisfies(rp -> assertThat(rp.getScope()).isEqualTo(DataScope.ALL));
        }
    }

    @Test // I2, I3, I4, I5, I6, I7, I8, I9, I10, I27
    void loginRefreshRotationExpiryCapRaceReuseValidationAndLogSafety() throws Exception {
        Role role = createRole("BIZ_SESS", RoleLoanType.BUSINESS);
        User asha = createStaff("asha.s", USER_PASS, false, true, true);
        assignRole(asha.getId(), role.getId());

        // I2: WEB login with User-Agent
        String ua = "Mozilla/5.0 " + "x".repeat(130);
        Instant startInstant = mutableClock.instant();
        JsonNode webLogin = login("asha.s", USER_PASS, "WEB", ua);
        String webAccess = trackSecret(webLogin.get("accessToken").asString());
        String webRefresh = trackSecret(webLogin.get("refreshToken").asString());
        assertThat(webRefresh).hasSize(43);
        assertThat(webLogin.get("idleMinutes").asInt()).isEqualTo(30);
        assertThat(Instant.parse(webLogin.get("expiresAt").asString())).isEqualTo(startInstant.plus(Duration.ofMinutes(15)));
        assertThat(Instant.parse(webLogin.get("refreshExpiresAt").asString())).isEqualTo(startInstant.plus(Duration.ofMinutes(30)));

        DecodedToken decodedWeb = accessTokenCodec.decode(webAccess);
        RefreshToken dbWebRow = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(webRefresh)).orElseThrow();
        trackSecret(dbWebRow.getTokenHash());
        assertThat(dbWebRow.getTokenHash()).isNotEqualTo(webRefresh);
        assertThat(dbWebRow.getClientKind()).isEqualTo(ClientKind.WEB);
        assertThat(dbWebRow.getWorkspace()).isEqualTo(LoanType.BUSINESS);
        assertThat(dbWebRow.getDevice()).hasSize(120);
        assertThat(decodedWeb.sid()).isEqualTo(dbWebRow.getFamilyId());

        // I3: APP login
        JsonNode appLogin = login("asha.s", USER_PASS, "APP", "Capacitor/1.0");
        trackSecret(appLogin.get("accessToken").asString());
        String appRefresh = trackSecret(appLogin.get("refreshToken").asString());
        assertThat(appLogin.get("idleMinutes").asInt()).isEqualTo(720);
        assertThat(Instant.parse(appLogin.get("refreshExpiresAt").asString()))
            .isEqualTo(startInstant.plus(Duration.ofHours(12)));

        // I4: Refresh WEB at +10 min (even with an ignored Bearer header -> rule 18)
        mutableClock.advance(Duration.ofMinutes(10));
        Instant t1 = mutableClock.instant();
        MvcResult refreshedRes = mockMvc.perform(post("/api/auth/refresh")
                .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-should-be-ignored")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(webRefresh)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode refreshed = objectMapper.readTree(refreshedRes.getResponse().getContentAsString());
        String rotatedAccess = trackSecret(refreshed.get("accessToken").asString());
        String rotatedRefresh = trackSecret(refreshed.get("refreshToken").asString());
        assertThat(rotatedRefresh).isNotEqualTo(webRefresh);
        assertThat(Instant.parse(refreshed.get("refreshExpiresAt").asString()))
            .isEqualTo(t1.plus(Duration.ofMinutes(30)));
        RefreshToken oldDbWeb = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(webRefresh)).orElseThrow();
        RefreshToken newDbWeb = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rotatedRefresh)).orElseThrow();
        trackSecret(newDbWeb.getTokenHash());
        assertThat(oldDbWeb.getRevokeReason()).isEqualTo(RevokeReason.ROTATED);
        assertThat(newDbWeb.getFamilyId()).isEqualTo(oldDbWeb.getFamilyId());
        // Old access token still works until its 15 min exp
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + webAccess))
            .andExpect(status().isOk());

        // I7: Reuse old rotated token 5s later -> 409 REFRESH_RACE, successor intact
        mutableClock.advance(Duration.ofSeconds(5));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(webRefresh)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFRESH_RACE"));
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rotatedRefresh)).orElseThrow().getRevokedAt())
            .isNull();

        // I8: Reuse old rotated token 60s later -> 401 SESSION_REVOKED, successor revoked REUSE, TOKEN_REUSE audit
        mutableClock.advance(Duration.ofSeconds(60));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(webRefresh)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
        RefreshToken afterReuse = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rotatedRefresh)).orElseThrow();
        assertThat(afterReuse.getRevokeReason()).isEqualTo(RevokeReason.REUSE);
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(rotatedRefresh)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = 'TOKEN_REUSE'",
            Integer.class, asha.getLoginId())).isEqualTo(1);

        // I10: Expired rotatedAccess at +16 min -> TOKEN_EXPIRED; tampered -> UNAUTHENTICATED
        mutableClock.advance(Duration.ofMinutes(16));
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + rotatedAccess))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
        String[] jwtParts = rotatedAccess.split("\\.");
        String tampered = jwtParts[0] + "." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"uid\":1,\"st\":\"FULL\"}".getBytes(StandardCharsets.UTF_8)) + "." + jwtParts[2];
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // I5: Create fresh WEB session, advance +31 min -> SESSION_EXPIRED
        JsonNode idleTestLogin = login("asha.s", USER_PASS, "WEB", null);
        String idleRefresh = trackSecret(idleTestLogin.get("refreshToken").asString());
        mutableClock.advance(Duration.ofMinutes(31));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(idleRefresh)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

        // I9: Unknown, whitespace, and >128 chars
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"completely_unknown_token_value\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"has space\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted("a".repeat(200))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // I6: Refresh every 20 min for 12 h on a fresh session -> hits hard 12h cap
        Instant capStart = mutableClock.instant();
        JsonNode capLogin = login("asha.s", USER_PASS, "WEB", null);
        String capRefresh = trackSecret(capLogin.get("refreshToken").asString());
        Instant lastExpiresAt = Instant.parse(capLogin.get("refreshExpiresAt").asString());
        for (int step = 0; step < 35; step++) {
            mutableClock.advance(Duration.ofMinutes(20));
            MvcResult res = mockMvc.perform(post("/api/auth/refresh")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"refreshToken\":\"%s\"}".formatted(capRefresh)))
                .andExpect(status().isOk())
                .andReturn();
            JsonNode body = objectMapper.readTree(res.getResponse().getContentAsString());
            capRefresh = trackSecret(body.get("refreshToken").asString());
            lastExpiresAt = Instant.parse(body.get("refreshExpiresAt").asString());
        }
        assertThat(lastExpiresAt).isEqualTo(capStart.plus(Duration.ofHours(12)));
        // Now at 11h40m; advance 25 min -> past 12h cap
        mutableClock.advance(Duration.ofMinutes(25));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(capRefresh)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

        // Silence check for unused appRefresh
        assertThat(appRefresh).isNotBlank();

        // I27: no plaintext refresh token, hash, or JWT leaked to logs
        assertNoSecretsInLogs();
    }

    @Test // I11, I12, I13, I14, I15
    void logoutLimitAdminResetOwnPasswordChangeAndMustResetFlow() throws Exception {
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        User admin = createStaff("admin.s", USER_PASS, false, true, true);
        assignRole(admin.getId(), adminRole.getId());
        User staff = createStaff("staff.s", USER_PASS, false, true, true);
        assignRole(staff.getId(), adminRole.getId());

        // Login admin and pick workspace
        JsonNode adminWs = login("admin.s", USER_PASS, "WEB", null);
        MvcResult adminPick = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminWs.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"BUSINESS\"}"))
            .andExpect(status().isOk())
            .andReturn();
        String adminJwt = objectMapper.readTree(adminPick.getResponse().getContentAsString()).get("accessToken").asString();

        // I11: Logout revokes session and writes LOGOUT row
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        JsonNode s1 = loginAsBusiness("staff.s", USER_PASS);
        String s1Jwt = s1.get("accessToken").asString();
        String s1Ref = s1.get("refreshToken").asString();
        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + s1Jwt))
            .andExpect(status().isNoContent());
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(s1Ref)).orElseThrow().getRevokeReason())
            .isEqualTo(RevokeReason.LOGOUT);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = 'LOGOUT'",
            Integer.class, staff.getLoginId())).isEqualTo(1);
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(s1Ref)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        // I12: 3 logins with max_active=2 -> 1st evicted SESSION_LIMIT
        mutableClock.advance(Duration.ofSeconds(1));
        JsonNode d1 = loginAsBusiness("staff.s", USER_PASS);
        mutableClock.advance(Duration.ofSeconds(1));
        JsonNode d2 = loginAsBusiness("staff.s", USER_PASS);
        mutableClock.advance(Duration.ofSeconds(1));
        JsonNode d3 = loginAsBusiness("staff.s", USER_PASS);

        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(d1.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.SESSION_LIMIT);
        assertThat(refreshTokenRepository.findLiveByLoginId(staff.getLoginId(), AppTime.now(mutableClock))
            .stream().map(RefreshToken::getFamilyId).distinct()).hasSize(2);
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(d1.get("refreshToken").asString())))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = 'SESSION_ENDED'",
            Integer.class, staff.getLoginId())).isEqualTo(1);

        // I14: own password change with 2 live sessions (d2, d3) from d2 -> d3 cut at once, d2 rotated continues
        mutableClock.advance(Duration.ofSeconds(2));
        MvcResult ownChanged = mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + d2.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(USER_PASS, NEW_PASS)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode ownChangedNode = trackSessionSecrets(objectMapper.readTree(ownChanged.getResponse().getContentAsString()));
        String afterOwnJwt = ownChangedNode.get("accessToken").asString();
        String afterOwnRefresh = ownChangedNode.get("refreshToken").asString();
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(d3.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.PASSWORD_CHANGED);
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + d3.get("accessToken").asString()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + afterOwnJwt))
            .andExpect(status().isOk());

        // I13: Admin password reset while target has 2 sessions -> both revoked PASSWORD_RESET, access cut immediately
        mutableClock.advance(Duration.ofSeconds(2));
        JsonNode r2 = loginAsBusiness("staff.s", NEW_PASS);
        mutableClock.advance(Duration.ofSeconds(2));
        MvcResult resetRes = mockMvc.perform(post("/api/users/" + staff.getId() + "/password-reset")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isOk())
            .andReturn();
        String tempPass = objectMapper.readTree(resetRes.getResponse().getContentAsString())
            .get("temporaryPassword").asString();
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(afterOwnRefresh))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.PASSWORD_RESET);
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(r2.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.PASSWORD_RESET);
        assertThat(userLoginRepository.findById(staff.getLoginId()).orElseThrow().getSessionsValidAfter())
            .isNotNull();
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + r2.get("accessToken").asString()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + afterOwnJwt))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        // I15: Login with mustResetPassword -> null refreshToken, change password -> starts session & applies max_active
        JsonNode pwdStage = login("staff.s", tempPass, "WEB", null);
        assertThat(pwdStage.get("mustResetPassword").asBoolean()).isTrue();
        assertThat(pwdStage.get("refreshToken").isNull()).isTrue();
        // two live sessions already exist: the change out of PWD (spec §8) ends them (PASSWORD_CHANGED) and the
        // new session is the only live one, so max_active is respected
        LocalDateTime i15Now = AppTime.now(mutableClock);
        RefreshToken olderLive = makeHistoricalRow(staff.getLoginId(), RefreshTokens.hash("i15-older"), i15Now.plusMinutes(20));
        olderLive.setIssuedAt(i15Now.minusMinutes(10));
        RefreshToken newerLive = makeHistoricalRow(staff.getLoginId(), RefreshTokens.hash("i15-newer"), i15Now.plusMinutes(25));
        newerLive.setIssuedAt(i15Now.minusMinutes(5));
        JobActor.set(SystemUser.ID);
        try {
            refreshTokenRepository.saveAll(List.of(olderLive, newerLive));
        } finally {
            JobActor.clear();
        }
        mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdStage.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(tempPass, USER_PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            .andExpect(jsonPath("$.refreshToken").isString());
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("i15-older")).orElseThrow().getRevokeReason())
            .isEqualTo(RevokeReason.PASSWORD_CHANGED);
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash("i15-newer")).orElseThrow().getRevokeReason())
            .isEqualTo(RevokeReason.PASSWORD_CHANGED);
        assertThat(refreshTokenRepository.findLiveByLoginId(staff.getLoginId(), AppTime.now(mutableClock))
            .stream().map(RefreshToken::getFamilyId).distinct()).hasSize(1);
    }

    @Test // I16, I17, I18
    void sqlDeactivationRoleGrantChangeAndWorkspaceSwitch() throws Exception {
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        User multi = createStaff("multi.s", USER_PASS, false, true, true);
        Role biz = createRole("BIZ_MULTI", RoleLoanType.BUSINESS);
        Role grp = createRole("GRP_MULTI", RoleLoanType.GROUP);
        Permission settingsView = permissionRepository.findAll().stream()
            .filter(p -> "settings.view".equals(p.getCode()))
            .findFirst().orElseThrow();
        Permission productRead = permissionRepository.findAll().stream()
            .filter(p -> "product.read".equals(p.getCode()))
            .findFirst().orElseThrow();
        grantPermission(biz.getId(), settingsView.getId());
        grantPermission(biz.getId(), productRead.getId());
        grantPermission(grp.getId(), productRead.getId());
        assignRole(multi.getId(), biz.getId());
        assignRole(multi.getId(), grp.getId());

        // I18: Login WS -> pick GROUP -> switch BUSINESS, same family throughout
        JsonNode wsLogin = login("multi.s", USER_PASS, "WEB", null);
        assertThat(wsLogin.get("workspace").isNull()).isTrue();
        String wsFamily = refreshTokenRepository
            .findByTokenHash(RefreshTokens.hash(wsLogin.get("refreshToken").asString()))
            .orElseThrow().getFamilyId();

        MvcResult pickGrp = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsLogin.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"GROUP\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("GROUP"))
            .andReturn();
        JsonNode grpNode = objectMapper.readTree(pickGrp.getResponse().getContentAsString());
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(grpNode.get("refreshToken").asString()))
            .orElseThrow().getFamilyId()).isEqualTo(wsFamily);
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(wsLogin.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.ROTATED);

        MvcResult pickBiz = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + grpNode.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"BUSINESS\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andReturn();
        JsonNode bizNode = objectMapper.readTree(pickBiz.getResponse().getContentAsString());
        String bizJwt = bizNode.get("accessToken").asString();
        String bizRefresh = bizNode.get("refreshToken").asString();
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(bizRefresh))
            .orElseThrow().getFamilyId()).isEqualTo(wsFamily);
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(grpNode.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.ROTATED);

        // I17: Remove settings.view by SQL -> refresh drops it from actions & /api/settings/products returns 403
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.role_permission WHERE role_id = ? AND permission_id = ?",
            biz.getId(), settingsView.getId());
        MvcResult afterGrantDrop = mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(bizRefresh)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode droppedNode = objectMapper.readTree(afterGrantDrop.getResponse().getContentAsString());
        List<String> actions = objectMapper.convertValue(
            droppedNode.get("actions"), objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        assertThat(actions).doesNotContain("settings.view").contains("product.read");
        mockMvc.perform(get("/api/settings/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + droppedNode.get("accessToken").asString()))
            .andExpect(status().isForbidden());

        // Ensure cache warmed for I16
        String droppedJwt = droppedNode.get("accessToken").asString();
        String droppedRefresh = droppedNode.get("refreshToken").asString();
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + droppedJwt))
            .andExpect(status().isOk());

        // I16: Deactivate by SQL -> cached during 30s, then 401 SESSION_REVOKED after +31s; refresh revokes ACCESS_CHANGED
        jdbc.update("UPDATE sn_core.users SET active = 0 WHERE id = ?", multi.getId());
        sessionGuard.evict(multi.getId()); // confirm immediate effect once cache expires
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + droppedJwt))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(droppedRefresh)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(droppedRefresh))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.ACCESS_CHANGED);

        assertThat(adminRole).isNotNull();
    }

    @Test // I19, I20, I21, I22, I23
    void adminSessionEndpointsListEndOneEndAllAndPermissionChecks() throws Exception {
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        Role plainRole = createRole("PLAIN_SESS", RoleLoanType.BUSINESS);
        User admin = createStaff("admin.sess", USER_PASS, false, true, true);
        assignRole(admin.getId(), adminRole.getId());
        User target = createStaff("target.sess", USER_PASS, false, true, true);
        assignRole(target.getId(), plainRole.getId());
        User other = createStaff("other.sess", USER_PASS, false, true, true);
        assignRole(other.getId(), plainRole.getId());

        JsonNode adminWs = login("admin.sess", USER_PASS, "WEB", null);
        MvcResult adminPick = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminWs.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"BUSINESS\"}"))
            .andExpect(status().isOk())
            .andReturn();
        String adminJwt = objectMapper.readTree(adminPick.getResponse().getContentAsString()).get("accessToken").asString();

        // I19: target has 2 live and 1 revoked session -> GET returns only the 2 live sessions, newest first
        JsonNode revokedEarly = login("target.sess", USER_PASS, "WEB", "Safari");
        mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + revokedEarly.get("accessToken").asString()))
            .andExpect(status().isNoContent());
        mutableClock.advance(Duration.ofSeconds(1));
        JsonNode t1 = login("target.sess", USER_PASS, "WEB", "Chrome/130");
        mutableClock.advance(Duration.ofSeconds(1));
        JsonNode t2 = login("target.sess", USER_PASS, "APP", "Capacitor/2.0");
        JsonNode otherSession = login("other.sess", USER_PASS, "WEB", "Firefox");
        String otherSid = accessTokenCodec.decode(otherSession.get("accessToken").asString()).sid();

        MvcResult listRes = mockMvc.perform(get("/api/users/" + target.getId() + "/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].sessionId").isString())
            .andExpect(jsonPath("$[0].clientKind").value("APP"))
            .andExpect(jsonPath("$[0].device").value("Capacitor/2.0"))
            .andExpect(jsonPath("$[0].ip").isString())
            .andExpect(jsonPath("$[0].startedAt").isString())
            .andExpect(jsonPath("$[0].lastActiveAt").isString())
            .andExpect(jsonPath("$[0].expiresAt").isString())
            .andExpect(jsonPath("$[0].workspace").value("BUSINESS"))
            .andExpect(jsonPath("$[1].clientKind").value("WEB"))
            .andExpect(jsonPath("$[1].device").value("Chrome/130"))
            .andReturn();
        String listJson = listRes.getResponse().getContentAsString();
        assertThat(listJson).doesNotContain("tokenHash").doesNotContain("refreshToken");

        // I23: target lacking user.session.* receives 403
        String targetJwt1 = t1.get("accessToken").asString();
        String targetSid1 = accessTokenCodec.decode(targetJwt1).sid();
        mockMvc.perform(get("/api/users/" + target.getId() + "/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + targetJwt1))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions/" + targetSid1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + targetJwt1))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + targetJwt1))
            .andExpect(status().isForbidden());

        // I20: endOne -> 204, repeat -> 404, another user's sid -> 404
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions/" + targetSid1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions/" + targetSid1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions/" + otherSid)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound());

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'user_login' AND action = 'UPDATE' AND reason = 'admin ended sessions'",
            Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = 'SESSION_ENDED'",
            Integer.class, target.getLoginId())).isEqualTo(1);

        // I21: endAll -> 204, targetJwt2 cut off immediately, ADMIN_ENDED + audits verified
        mutableClock.advance(Duration.ofSeconds(2));
        mockMvc.perform(delete("/api/users/" + target.getId() + "/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNoContent());
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokens.hash(t2.get("refreshToken").asString()))
            .orElseThrow().getRevokeReason()).isEqualTo(RevokeReason.ADMIN_ENDED);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.login_audit WHERE login_id = ? AND event = 'SESSION_ENDED'",
            Integer.class, target.getLoginId())).isEqualTo(2);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'user_login' AND action = 'UPDATE' "
                + "AND reason = 'admin ended sessions' AND JSON_EXTRACT(after_json, '$.liveSessions') = 0",
            Integer.class)).isEqualTo(1);
        mockMvc.perform(get("/api/users/" + target.getId() + "/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + t2.get("accessToken").asString()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        // I22: id = 1 and unknown id -> 404
        mockMvc.perform(get("/api/users/1/sessions").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/users/999999/sessions").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound());
    }

    @Test // I24, I25, I26
    void parallelRefreshPurgeJobAndAppSettingsRangeValidation() throws Exception {
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        User u = createStaff("par.sess", USER_PASS, false, true, true);
        assignRole(u.getId(), adminRole.getId());

        // I26: AppSettings validation + effect on subsequent login
        JsonNode ws = login("par.sess", USER_PASS, "WEB", null);
        MvcResult pickRes = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ws.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"BUSINESS\"}"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode picked = objectMapper.readTree(pickRes.getResponse().getContentAsString());
        String adminJwt = picked.get("accessToken").asString();
        String refreshToken = picked.get("refreshToken").asString();

        mockMvc.perform(put("/api/settings/app/session.idle_minutes_office")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"4\",\"version\":0}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put("/api/settings/app/session.idle_minutes_office")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"10\",\"version\":0}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value").value("10"));

        // I24: 20 parallel refreshes -> 1x200, 19x409 REFRESH_RACE, 1 live row
        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                statuses.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return mockMvc.perform(post("/api/auth/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"%s\"}".formatted(refreshToken)))
                        .andReturn().getResponse().getStatus();
                }));
            }
            ready.await();
            go.countDown();
            int okCount = 0;
            int raceCount = 0;
            for (Future<Integer> f : statuses) {
                int st = f.get();
                if (st == 200) okCount++;
                else if (st == 409) raceCount++;
            }
            assertThat(okCount).isEqualTo(1);
            assertThat(raceCount).isEqualTo(19);
        }
        String famId = refreshTokenRepository.findByTokenHash(RefreshTokens.hash(refreshToken))
            .orElseThrow().getFamilyId();
        assertThat(refreshTokenRepository.findLiveByFamily(famId, AppTime.now(mutableClock))).hasSize(1);

        // New login picks up idleMinutes = 10 from I26
        JsonNode updatedLogin = login("par.sess", USER_PASS, "WEB", null);
        assertThat(updatedLogin.get("idleMinutes").asInt()).isEqualTo(10);

        // I25: Purge job deletes rows expired 31d ago, keeps 29d ago, and skips repeat same day
        LocalDateTime now = AppTime.now(mutableClock);
        RefreshToken expired31 = makeHistoricalRow(u.getLoginId(), "hash-31d", now.minusDays(31));
        RefreshToken expired29 = makeHistoricalRow(u.getLoginId(), "hash-29d", now.minusDays(29));
        JobActor.set(SystemUser.ID);
        try {
            refreshTokenRepository.saveAll(List.of(expired31, expired29));
        } finally {
            JobActor.clear();
        }

        JobResult firstRun = refreshTokenPurgeJob.run();
        assertThat(firstRun.isRan()).isTrue();
        assertThat(refreshTokenRepository.findByTokenHash("hash-31d")).isEmpty();
        assertThat(refreshTokenRepository.findByTokenHash("hash-29d")).isPresent();
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.job_run_log WHERE job_name = ? AND status = 'SUCCESS'",
            Integer.class, RefreshTokenPurgeJob.JOB_NAME)).isEqualTo(1);

        JobResult secondRun = refreshTokenPurgeJob.run();
        assertThat(secondRun.isSkipped()).isTrue();
    }

    private RefreshToken makeHistoricalRow(Long loginId, String hash, LocalDateTime expiresAt) {
        RefreshToken rt = new RefreshToken();
        rt.setLoginId(loginId);
        rt.setFamilyId(UUID.randomUUID().toString());
        rt.setClientKind(ClientKind.WEB);
        rt.setTokenHash(hash);
        rt.setSessionStartedAt(expiresAt.minusHours(12));
        rt.setIssuedAt(expiresAt.minusMinutes(30));
        rt.setExpiresAt(expiresAt);
        return rt;
    }

    private JsonNode login(String username, String password, String clientKind, String userAgent) throws Exception {
        var req = post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password));
        if (clientKind != null) {
            req.header("X-Client", clientKind);
        }
        if (userAgent != null) {
            req.header(HttpHeaders.USER_AGENT, userAgent);
        }
        MvcResult res = mockMvc.perform(req).andExpect(status().isOk()).andReturn();
        return trackSessionSecrets(objectMapper.readTree(res.getResponse().getContentAsString()));
    }

    private JsonNode loginAsBusiness(String username, String password) throws Exception {
        JsonNode ws = login(username, password, "WEB", null);
        MvcResult pick = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ws.get("accessToken").asString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"BUSINESS\"}"))
            .andExpect(status().isOk())
            .andReturn();
        return trackSessionSecrets(objectMapper.readTree(pick.getResponse().getContentAsString()));
    }

    private JsonNode trackSessionSecrets(JsonNode node) {
        if (node.hasNonNull("accessToken")) {
            trackSecret(node.get("accessToken").asString());
        }
        if (node.hasNonNull("refreshToken")) {
            String rt = trackSecret(node.get("refreshToken").asString());
            trackSecret(RefreshTokens.hash(rt));
        }
        return node;
    }

    private String trackSecret(String secret) {
        if (secret != null && !secret.isBlank()) {
            capturedSecrets.add(secret);
        }
        return secret;
    }

    private void assertNoSecretsInLogs() {
        for (ILoggingEvent event : logAppender.list) {
            String msg = event.getFormattedMessage();
            for (String secret : capturedSecrets) {
                assertThat(msg).doesNotContain(secret);
            }
        }
    }

    private User createStaff(
        String username,
        String rawPassword,
        boolean mustReset,
        boolean loginActive,
        boolean userActive
    ) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setPasswordHash(passwordEncoder.encode(rawPassword));
        ul.setMustResetPassword(mustReset);
        ul.setActive(loginActive);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName(username);
        u.setActive(userActive);
        return userRepository.save(u);
    }

    private Role createRole(String code, RoleLoanType loanType) {
        JobActor.set(SystemUser.ID);
        Role r = new Role();
        r.setCode(code);
        r.setName(code);
        r.setLoanType(loanType);
        r.setActive(true);
        return roleRepository.save(r);
    }

    private void grantPermission(Long roleId, Long permissionId) {
        JobActor.set(SystemUser.ID);
        RolePermission rp = new RolePermission();
        rp.setRoleId(roleId);
        rp.setPermissionId(permissionId);
        rp.setScope(DataScope.ALL);
        rolePermissionRepository.save(rp);
    }

    private void assignRole(Long userId, Long roleId) {
        JobActor.set(SystemUser.ID);
        UserRole ur = new UserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        userRoleRepository.save(ur);
    }
}
