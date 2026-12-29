package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import com.shreenidhi.microfin.common.security.token.AccessTokenProperties;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginAudit;
import com.shreenidhi.microfin.core.identity.domain.LoginAuditRepository;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

/**
 * End-to-end integration tests for T-01 (I1–I16, I19, I21) against Testcontainers MySQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AuthIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class AuthIntegrationTest {

    private static final String TEST_SECRET = generateSecret();
    private static final String USER_PASS = "Tulip2026river";
    private static final String NEW_PASS = "Cedar2026forest";

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.parse("2026-12-05T04:00:00Z"));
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
    static void registerJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("app.auth.token.secret", () -> TEST_SECRET);
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired MutableClock mutableClock;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired AccessTokenProperties tokenProperties;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoginAuditRepository loginAuditRepository;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger appLogger;

    @BeforeEach
    void setUp() {
        mutableClock.set(Instant.parse("2026-12-05T04:00:00Z"));
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        appLogger = (Logger) LoggerFactory.getLogger("com.shreenidhi.microfin");
        logAppender = new ListAppender<>();
        logAppender.start();
        appLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        if (appLogger != null && logAppender != null) {
            appLogger.detachAppender(logAppender);
        }
        JobActor.clear();
        cleanFixtures();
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
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test
    void migrationV6SeedsPermissionsAndCheckConstraintAndNoUsers() {
        List<String> codes = permissionRepository.findAllByOrderBySortOrderAscCodeAsc().stream()
            .map(Permission::getCode)
            .toList();
        // T-32 (V5) seeds its own settings.* / product.read / lookup.read rows; exactness against the code
        // catalogue is PermissionCatalogueConsistencyTest's job, so assert T-01's rows and their order only.
        assertThat(codes).containsSubsequence(
            "home.view",
            "permission.view",
            "pipeline.stage.view",
            "pipeline.history.view",
            "pipeline.apply.act",
            "pipeline.documents.act",
            "pipeline.tele_verification.act",
            "pipeline.fee.act",
            "pipeline.shop_verification.act",
            "pipeline.disbursement.act",
            "account.view",
            "account.password.change",
            "account.workspace.pick",
            "account.logout",
            "user.password.reset"
        );
        Permission accountView = permissionRepository.findAll().stream()
            .filter(p -> "account.view".equals(p.getCode()))
            .findFirst()
            .orElseThrow();
        assertThat(accountView.getParentId()).isNull();
        for (String childCode : List.of("account.password.change", "account.workspace.pick", "account.logout")) {
            Permission child = permissionRepository.findAll().stream()
                .filter(p -> childCode.equals(p.getCode()))
                .findFirst()
                .orElseThrow();
            assertThat(child.getParentId()).isEqualTo(accountView.getId());
        }
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        List<RolePermission> adminGrants = rolePermissionRepository.findByRoleId(adminRole.getId());
        for (String t01Code : List.of("account.view", "account.password.change", "account.workspace.pick", "account.logout", "user.password.reset")) {
            Long permId = permissionRepository.findAll().stream()
                .filter(p -> t01Code.equals(p.getCode()))
                .findFirst()
                .orElseThrow()
                .getId();
            assertThat(adminGrants)
                .filteredOn(rp -> permId.equals(rp.getPermissionId()))
                .singleElement()
                .satisfies(rp -> assertThat(rp.getScope()).isEqualTo(DataScope.ALL));
        }
        assertThat(userLoginRepository.findAll()).extracting(UserLogin::getId).containsExactly(1L);

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThatThrownBy(() -> jdbc.update(
            "INSERT INTO sn_core.login_audit (username_tried, event, at, created_at, created_by) VALUES ('x', 'X', NOW(3), NOW(3), 1)"))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_login_audit_event");
    }

    @Test
    void loginByUsernameAndTrimmedEmailAndLockoutAndIdenticalBadCredentials() throws Exception {
        Role bizRole = createRole("BIZ_OFFICER", RoleLoanType.BUSINESS, true);
        User asha = createStaff("asha.k", "asha.k@example.test", "9000012345", USER_PASS, false, true, true);
        assignRole(asha.getId(), bizRole.getId());

        // I2: login by username
        MvcResult okRes = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            // BIZ_OFFICER holds no permission, so actions = the 8 implicit FULL account codes (T-01 + T-06 + T-25 + T-49)
            .andExpect(jsonPath("$.actions").value(contains(
                "account.branches",
                "account.file.view",
                "account.language.change",
                "account.logout",
                "account.menu.view",
                "account.password.change",
                "account.view",
                "account.workspace.pick")))
            .andReturn();

        JsonNode okJson = objectMapper.readTree(okRes.getResponse().getContentAsString());
        String jwt = okJson.get("accessToken").asString();
        DecodedToken decoded = accessTokenCodec.decode(jwt);
        assertThat(decoded.stage()).isEqualTo(TokenStage.FULL);

        UserLogin updatedLogin = userLoginRepository.findById(asha.getLoginId()).orElseThrow();
        assertThat(updatedLogin.getLastLoginAt()).isNotNull();
        assertThat(loginAuditRepository.findAll())
            .anySatisfy(a -> {
                assertThat(a.getEvent()).isEqualTo(LoginEvent.LOGIN_OK);
                assertThat(a.getLoginId()).isEqualTo(asha.getLoginId());
                assertThat(a.getUsernameTried()).isEqualTo("asha.k");
                assertThat(a.getIp()).isNotBlank();
            });

        // I3: login with trimmed uppercase email
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"  Asha.K@Example.TEST  ","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"));

        // I4: wrong password increments failed_attempts and records LOGIN_FAIL
        MvcResult wrongRes = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"wrong-password"}
                    """))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
            .andReturn();
        assertThat(userLoginRepository.findById(asha.getLoginId()).orElseThrow().getFailedAttempts()).isEqualTo(1);
        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.LOGIN_FAIL && asha.getLoginId().equals(a.getLoginId()))
            .hasSize(1);

        // I5: 4 more wrong attempts -> 5th locks; right password locked; +15 min unlocks
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"username":"asha.k","password":"wrong-password"}
                        """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        }
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"wrong-password"}
                    """))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        UserLogin lockedInDb = userLoginRepository.findById(asha.getLoginId()).orElseThrow();
        assertThat(lockedInDb.getFailedAttempts()).isZero();
        assertThat(lockedInDb.getLockedUntil()).isNotNull();

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.LOCKED && asha.getLoginId().equals(a.getLoginId()))
            .hasSize(1);
        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.LOGIN_FAIL && asha.getLoginId().equals(a.getLoginId()))
            .hasSize(6);

        // Combined locked + disabled account must still report ACCOUNT_LOCKED (spec §8 step 3 before step 4)
        User lockedAndDisabled = createStaff("locked.disabled", null, null, USER_PASS, false, false, true);
        assignRole(lockedAndDisabled.getId(), bizRole.getId());
        JobActor.set(SystemUser.ID);
        UserLogin ldLogin = userLoginRepository.findById(lockedAndDisabled.getLoginId()).orElseThrow();
        ldLogin.setLockedUntil(AppTime.now(mutableClock).plusMinutes(10));
        userLoginRepository.save(ldLogin);
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"locked.disabled","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        mutableClock.advance(Duration.ofMinutes(15));
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk());
        UserLogin unlockedInDb = userLoginRepository.findById(asha.getLoginId()).orElseThrow();
        assertThat(unlockedInDb.getLockedUntil()).isNull();
        assertThat(unlockedInDb.getFailedAttempts()).isZero();

        // I6: identical BAD_CREDENTIALS body (except requestId) for unknown, inactive login, inactive user, system
        User inactiveLogin = createStaff("inact.login", null, null, USER_PASS, false, false, true);
        assignRole(inactiveLogin.getId(), bizRole.getId());
        User inactiveUser = createStaff("inact.user", null, null, USER_PASS, false, true, false);
        assignRole(inactiveUser.getId(), bizRole.getId());

        String expectedDetail = objectMapper.readTree(wrongRes.getResponse().getContentAsString()).get("detail").asString();
        for (String id : List.of("missing.user", "inact.login", "inact.user", "system")) {
            MvcResult r = mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"username":"%s","password":"%s"}
                        """.formatted(id, USER_PASS)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value(expectedDetail))
                .andReturn();
            assertThat(objectMapper.readTree(r.getResponse().getContentAsString()).get("status").asInt()).isEqualTo(401);
        }
        List<LoginAudit> auditsAfterI6 = loginAuditRepository.findAll();
        assertThat(auditsAfterI6)
            .anySatisfy(a -> {
                assertThat(a.getEvent()).isEqualTo(LoginEvent.LOGIN_FAIL);
                assertThat(a.getUsernameTried()).isEqualTo("missing.user");
                assertThat(a.getLoginId()).isNull();
            });
        for (Long failLoginId : List.of(inactiveLogin.getLoginId(), inactiveUser.getLoginId(), SystemUser.ID)) {
            assertThat(auditsAfterI6)
                .anySatisfy(a -> {
                    assertThat(a.getEvent()).isEqualTo(LoginEvent.LOGIN_FAIL);
                    assertThat(a.getLoginId()).isEqualTo(failLoginId);
                });
        }

        // I21: captured logs contain no secret/password/hash/jwt
        assertNoSecretsInLogs(List.of(USER_PASS, jwt, TEST_SECRET, "$2a$", "$2b$"));
    }

    @Test
    void noActiveRoleAndPwdStageAndPasswordChangeAndWorkspacePickAndMeAndLogout() throws Exception {
        // I7: inactive role -> 403 NO_ACCESS, counter stays 0
        Role inactiveRole = createRole("INACT_ROLE", RoleLoanType.BUSINESS, false);
        User noRoleUser = createStaff("norole.u", null, null, USER_PASS, false, true, true);
        assignRole(noRoleUser.getId(), inactiveRole.getId());
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"norole.u","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("NO_ACCESS"));
        assertThat(userLoginRepository.findById(noRoleUser.getLoginId()).orElseThrow().getFailedAttempts()).isZero();
        assertThat(loginAuditRepository.findAll())
            .anySatisfy(a -> {
                assertThat(a.getEvent()).isEqualTo(LoginEvent.LOGIN_FAIL);
                assertThat(a.getLoginId()).isEqualTo(noRoleUser.getLoginId());
                assertThat(a.getUsernameTried()).isEqualTo("norole.u");
            });

        // I8 + I10 + I11 + I13 + I14: mustResetPassword + BOTH + GROUP roles + branches
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        Role groupRole = createRole("GRP_OFFICER", RoleLoanType.GROUP, true);
        User staff = createStaff("multi.ws", "multi@example.test", "9000012345", USER_PASS, true, true, true);
        assignRole(staff.getId(), adminRole.getId());
        assignRole(staff.getId(), groupRole.getId());

        State st = new State();
        st.setCode("KA");
        st.setName("Karnataka");
        st = stateRepository.save(st);
        Region rg = new Region();
        rg.setStateId(st.getId());
        rg.setCode("BLR");
        rg.setName("Bengaluru");
        rg = regionRepository.save(rg);
        Branch bizBranch = createBranch(rg.getId(), "B001", RoleLoanType.BUSINESS);
        Branch grpBranch = createBranch(rg.getId(), "G001", RoleLoanType.GROUP);
        assignBranch(staff.getId(), bizBranch.getId());
        assignBranch(staff.getId(), grpBranch.getId());

        MvcResult pwdLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"multi.ws","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(true))
            .andExpect(jsonPath("$.workspace").value(nullValue()))
            .andReturn();
        String pwdJwt = objectMapper.readTree(pwdLogin.getResponse().getContentAsString()).get("accessToken").asString();

        // In PWD stage, even ADMIN cannot access /api/permissions or /api/auth/workspace
        mockMvc.perform(get("/api/permissions").header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdJwt))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Change own password -> moves from PWD to WS stage
        MvcResult changedRes = mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"%s","newPassword":"%s"}
                    """.formatted(USER_PASS, NEW_PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            .andExpect(jsonPath("$.workspace").value(nullValue()))
            .andExpect(jsonPath("$.user.branchIds").isEmpty())
            .andReturn();
        String wsJwt = objectMapper.readTree(changedRes.getResponse().getContentAsString()).get("accessToken").asString();
        UserLogin afterPwdChange = userLoginRepository.findById(staff.getLoginId()).orElseThrow();
        assertThat(afterPwdChange.isMustResetPassword()).isFalse();
        assertThat(afterPwdChange.getFailedAttempts()).isZero();
        assertThat(afterPwdChange.getLockedUntil()).isNull();
        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.PASSWORD_RESET && staff.getLoginId().equals(a.getLoginId()))
            .hasSize(1);

        // Pick GROUP -> FULL stage with GROUP branch
        MvcResult grpRes = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"GROUP"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("GROUP"))
            .andExpect(jsonPath("$.user.branchIds[0]").value(grpBranch.getId()))
            .andReturn();
        String grpJwt = objectMapper.readTree(grpRes.getResponse().getContentAsString()).get("accessToken").asString();

        // Switch from FULL GROUP to BUSINESS
        MvcResult bizRes = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + grpJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.user.branchIds[0]").value(bizBranch.getId()))
            .andReturn();
        String bizJwt = objectMapper.readTree(bizRes.getResponse().getContentAsString()).get("accessToken").asString();

        // I9: own password validation checks and happy-path password change on FULL token
        mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"wrong","newPassword":"%s"}
                    """.formatted(NEW_PASS)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_WRONG"));
        mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"%s","newPassword":"short1"}
                    """.formatted(NEW_PASS)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].code").value("PASSWORD_LENGTH"));
        mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"%s","newPassword":"%s"}
                    """.formatted(NEW_PASS, NEW_PASS)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].code").value("PASSWORD_REUSED"));

        String rotatedPass = "Maple2026breeze";
        MvcResult fullChanged = mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"%s","newPassword":"%s"}
                    """.formatted(NEW_PASS, rotatedPass)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            .andReturn();
        String rotatedJwt = objectMapper.readTree(fullChanged.getResponse().getContentAsString()).get("accessToken").asString();
        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.PASSWORD_RESET && staff.getLoginId().equals(a.getLoginId()))
            .hasSize(2);
        // Old password refused at login; new password accepted
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"multi.ws","password":"%s"}
                    """.formatted(NEW_PASS)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"multi.ws","password":"%s"}
                    """.formatted(rotatedPass)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value(nullValue()));

        // I11: user with BUSINESS only refused GROUP workspace
        Role bizOnly = createRole("BIZ_ONLY", RoleLoanType.BUSINESS, true);
        User singleWs = createStaff("single.ws", null, null, USER_PASS, false, true, true);
        assignRole(singleWs.getId(), bizOnly.getId());
        MvcResult singleRes = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"single.ws","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk())
            .andReturn();
        String singleJwt = objectMapper.readTree(singleRes.getResponse().getContentAsString()).get("accessToken").asString();
        mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + singleJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"GROUP"}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("WORKSPACE_NOT_ALLOWED"));

        // I13: /api/auth/me returns masked phone, no passwordHash, active roles, branches of the BUSINESS workspace
        MvcResult meRes = mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.phoneMasked").value("••••••2345"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.workspaces").value(contains("BUSINESS", "GROUP")))
            .andExpect(jsonPath("$.roles[*].code").value(containsInAnyOrder("ADMIN", "GRP_OFFICER")))
            .andExpect(jsonPath("$.branches.length()").value(1))
            .andExpect(jsonPath("$.branches[0].code").value("B001"))
            .andReturn();
        assertThat(meRes.getResponse().getContentAsString()).doesNotContain("900001");

        // I14: /api/auth/logout writes LOGOUT row with login_id and username_tried
        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt))
            .andExpect(status().isNoContent());
        assertThat(loginAuditRepository.findAll())
            .anySatisfy(a -> {
                assertThat(a.getEvent()).isEqualTo(LoginEvent.LOGOUT);
                assertThat(a.getLoginId()).isEqualTo(staff.getLoginId());
                assertThat(a.getUsernameTried()).isEqualTo("multi.ws");
                assertThat(a.getIp()).isNotBlank();
            });

        // I12: invalid/expired/tampered/alg-none tokens -> 401 UNAUTHENTICATED
        String[] parts = bizJwt.split("\\.");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"uid\":999,\"st\":\"FULL\"}".getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        String algNone = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "." + parts[1] + ".";
        AccessTokenProperties otherProps = new AccessTokenProperties();
        otherProps.setSecret(generateSecret());
        String otherKeyJwt = new AccessTokenCodec(otherProps, mutableClock).encode(
            TokenStage.PWD, staff.getId(), "multi.ws", "multi.ws", null).token();

        for (String bad : List.of("garbage", tampered, algNone, otherKeyJwt)) {
            mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + bad))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }

        mutableClock.advance(Duration.ofMinutes(721));
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + bizJwt))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));

        assertNoSecretsInLogs(List.of(USER_PASS, NEW_PASS, rotatedPass, pwdJwt, wsJwt, grpJwt, bizJwt, rotatedJwt, TEST_SECRET, "$2a$", "$2b$"));
    }

    @Test
    void adminResetUnlocksForcesChangeAndAuditsWithoutLeakingPassword() throws Exception {
        // I15 + I16
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        User admin = createStaff("admin.u", null, null, USER_PASS, false, true, true);
        assignRole(admin.getId(), adminRole.getId());
        User target = createStaff("locked.u", null, null, USER_PASS, false, true, true);
        assignRole(target.getId(), adminRole.getId());

        // Lock target via 5 failures
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"username":"locked.u","password":"wrong"}
                        """))
                .andExpect(status().isUnauthorized());
        }

        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"admin.u","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isOk())
            .andReturn();
        String adminWsJwt = objectMapper.readTree(adminLogin.getResponse().getContentAsString()).get("accessToken").asString();
        MvcResult adminFull = mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminWsJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isOk())
            .andReturn();
        String adminJwt = objectMapper.readTree(adminFull.getResponse().getContentAsString()).get("accessToken").asString();

        MvcResult resetRes = mockMvc.perform(post("/api/users/" + target.getId() + "/password-reset")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
            .andReturn();
        String tempPass = objectMapper.readTree(resetRes.getResponse().getContentAsString())
            .get("temporaryPassword").asString();
        assertThat(tempPass).hasSize(12);

        // Verify target is unlocked and flagged mustResetPassword in DB right after reset, with PASSWORD_RESET audit
        UserLogin resetLoginInDb = userLoginRepository.findById(target.getLoginId()).orElseThrow();
        assertThat(resetLoginInDb.isMustResetPassword()).isTrue();
        assertThat(resetLoginInDb.getFailedAttempts()).isZero();
        assertThat(resetLoginInDb.getLockedUntil()).isNull();
        assertThat(loginAuditRepository.findAll())
            .anySatisfy(a -> {
                assertThat(a.getEvent()).isEqualTo(LoginEvent.PASSWORD_RESET);
                assertThat(a.getLoginId()).isEqualTo(target.getLoginId());
                assertThat(a.getUsernameTried()).isEqualTo("locked.u");
            });

        // Old password refused; temporary password logs in with mustResetPassword=true
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"locked.u","password":"%s"}
                    """.formatted(USER_PASS)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"locked.u","password":"%s"}
                    """.formatted(tempPass)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(true));

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        List<Map<String, Object>> auditRows = jdbc.queryForList(
            "SELECT action, after_json FROM sn_core.audit_log WHERE table_name = 'user_login'");
        assertThat(auditRows).hasSize(1);
        assertThat(auditRows.getFirst().get("action")).isEqualTo("UPDATE");
        assertThat(String.valueOf(auditRows.getFirst().get("after_json"))).doesNotContain(tempPass);

        // I16: system id (1), unknown id, own id
        mockMvc.perform(post("/api/users/1/password-reset").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(post("/api/users/999999/password-reset").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(post("/api/users/" + admin.getId() + "/password-reset")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("RESET_OWN_PASSWORD"));

        assertNoSecretsInLogs(List.of(USER_PASS, tempPass, adminJwt, TEST_SECRET, "$2a$", "$2b$"));
    }

    @Test
    void parallelWrongLoginsProduceExactlyOneLockedRow() throws Exception {
        // I19
        Role bizRole = createRole("BIZ_PAR", RoleLoanType.BUSINESS, true);
        User parallelUser = createStaff("parallel.u", null, null, USER_PASS, false, true, true);
        assignRole(parallelUser.getId(), bizRole.getId());

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                {"username":"parallel.u","password":"wrong-password"}
                                """))
                        .andReturn().getResponse().getStatus();
                }));
            }
            ready.await();
            go.countDown();
            for (Future<Integer> f : futures) {
                assertThat(f.get()).isEqualTo(401);
            }
        }

        UserLogin login = userLoginRepository.findById(parallelUser.getLoginId()).orElseThrow();
        assertThat(login.getLockedUntil()).isNotNull();
        assertThat(login.getFailedAttempts()).isZero();
        assertThat(loginAuditRepository.findAll())
            .filteredOn(a -> a.getEvent() == LoginEvent.LOCKED)
            .hasSize(1);
    }

    private void assertNoSecretsInLogs(List<String> secrets) {
        for (ILoggingEvent event : logAppender.list) {
            String msg = event.getFormattedMessage();
            for (String secret : secrets) {
                assertThat(msg).doesNotContain(secret);
            }
        }
    }

    private User createStaff(
        String username,
        String email,
        String phone,
        String rawPassword,
        boolean mustReset,
        boolean loginActive,
        boolean userActive
    ) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setEmail(email);
        ul.setPhone(phone);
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

    private Role createRole(String code, RoleLoanType loanType, boolean active) {
        JobActor.set(SystemUser.ID);
        Role r = new Role();
        r.setCode(code);
        r.setName(code);
        r.setLoanType(loanType);
        r.setActive(active);
        return roleRepository.save(r);
    }

    private void assignRole(Long userId, Long roleId) {
        JobActor.set(SystemUser.ID);
        UserRole ur = new UserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        userRoleRepository.save(ur);
    }

    private Branch createBranch(Long regionId, String code, RoleLoanType loanType) {
        JobActor.set(SystemUser.ID);
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName("Branch " + code);
        b.setLoanType(loanType);
        b.setActive(true);
        return branchRepository.save(b);
    }

    private void assignBranch(Long userId, Long branchId) {
        JobActor.set(SystemUser.ID);
        UserBranch ub = new UserBranch();
        ub.setUserId(userId);
        ub.setBranchId(branchId);
        userBranchRepository.save(ub);
    }
}
