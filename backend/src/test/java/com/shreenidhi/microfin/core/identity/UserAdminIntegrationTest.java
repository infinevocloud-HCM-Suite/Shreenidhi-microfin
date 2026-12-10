package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.auth.ClientKind;
import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.auth.SessionService;
import com.shreenidhi.microfin.core.auth.SessionStore;
import com.shreenidhi.microfin.core.auth.TemporaryPasswords;
import com.shreenidhi.microfin.core.auth.api.SessionView;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for staff user administration, scoping, escalation, locking, and guards (T-24 I10–I26).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class UserAdminIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired SessionStore sessionStore;
    @Autowired SessionService sessionService;
    @Autowired TemporaryPasswords temporaryPasswords;
    @Autowired PasswordEncoder passwordEncoder;

    private Role adminRole;
    private Role bizRole;
    private Role agentRole;
    private Role inactiveRole;
    private Branch b1Biz;
    private Branch b2Biz;
    private Branch b3Grp;
    private User adminUser;
    private Authentication adminAuth;

    @BeforeEach
    void setUp() {
        TestUserAccessChangeGuard.ENABLED.set(false);
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        bizRole = saveRole("BIZ_OFFICER", "Business Officer", RoleLoanType.BUSINESS, false, true,
            Map.of(
                CorePermissions.HOME_VIEW, DataScope.ALL,
                CorePermissions.USER_VIEW, DataScope.BRANCH,
                CorePermissions.USER_EDIT, DataScope.BRANCH));
        agentRole = saveRole("BIZ_AGENT", "Business Agent", RoleLoanType.BUSINESS, true, true,
            Map.of(CorePermissions.HOME_VIEW, DataScope.ALL));
        inactiveRole = saveRole("OLD_ROLE", "Inactive Role", RoleLoanType.BOTH, false, false, Map.of());

        State st = new State();
        st.setCode("KA");
        st.setName("Karnataka");
        st = stateRepository.save(st);

        Region rg = new Region();
        rg.setStateId(st.getId());
        rg.setCode("R1");
        rg.setName("North");
        rg = regionRepository.save(rg);

        b1Biz = saveBranch(rg.getId(), "B001", "Hubli", RoleLoanType.BUSINESS, true);
        b2Biz = saveBranch(rg.getId(), "B002", "Dharwad", RoleLoanType.BUSINESS, true);
        b3Grp = saveBranch(rg.getId(), "B003", "Belgaum Group", RoleLoanType.GROUP, true);

        adminUser = saveStaffUser("root.admin", "admin@example.test", "9999999991", "Root", "Admin",
            List.of(adminRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());
        adminAuth = authFor(adminUser, Map.of(
            CorePermissions.USER_VIEW, DataScope.ALL,
            CorePermissions.USER_EDIT, DataScope.ALL,
            CorePermissions.USER_DEACTIVATE, DataScope.ALL,
            CorePermissions.HOME_VIEW, DataScope.ALL
        ), Set.of(b1Biz.getId(), b2Biz.getId()));
    }

    @AfterEach
    void tearDown() {
        TestUserAccessChangeGuard.ENABLED.set(false);
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_core.audit_log WHERE user_id <> 1 OR table_name IN ('roles', 'users')");
        migrateJdbc.update("DELETE FROM sn_core.login_audit");
        migrateJdbc.update("DELETE FROM sn_core.refresh_token");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id <> 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id <> 1");
        migrateJdbc.update(
            "DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I10, I11, I26
    void createsUserWithTempPasswordMaskedPhoneAuditAndEnforcesUniqueness() throws Exception {
        Logger rootLogger = (Logger) LoggerFactory.getLogger("com.shreenidhi.microfin");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        rootLogger.addAppender(appender);

        try {
            String body = """
                {
                  "username": " Ravi.M ",
                  "email": "Ravi.M@example.test",
                  "phone": "9000000001",
                  "firstName": "Ravi",
                  "lastName": "M",
                  "employeeCode": "EMP-0042",
                  "designation": "Field officer",
                  "roleIds": [%d],
                  "branchIds": [%d],
                  "primaryBranchId": %d
                }
                """.formatted(bizRole.getId(), b1Biz.getId(), b1Biz.getId());

            MvcResult createRes = mockMvc.perform(post("/api/users")
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.user.username").value("ravi.m"))
                .andExpect(jsonPath("$.user.phoneMasked").value("••••••0001"))
                .andReturn();

            JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
            String tempPw = createdJson.get("temporaryPassword").asText();
            Long userId = createdJson.get("user").get("id").asLong();
            assertThat(tempPw).hasSize(12);

            // Login works with the temp password and requires password change
            mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"username":"ravi.m","password":"%s"}
                        """.formatted(tempPw)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustResetPassword").value(true));

            List<AuditLog> insertLogs = auditLogRepository.findAll().stream()
                .filter(a -> "users".equals(a.getTableName()) && userId.equals(a.getRowId())
                    && a.getAction() == AuditAction.INSERT)
                .toList();
            assertThat(insertLogs).hasSize(1);
            assertThat(insertLogs.getFirst().getAfterJson())
                .doesNotContain(tempPw)
                .doesNotContain("9000000001")
                .contains("0001");

            assertThat(appender.list)
                .noneMatch(ev -> ev.getFormattedMessage().contains(tempPw));

            // I26: /api/users/{id} masks phone vs /edit exposes unmasked phone
            mockMvc.perform(get("/api/users/" + userId).with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneMasked").value("••••••0001"));

            mockMvc.perform(get("/api/users/" + userId + "/edit").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("9000000001"));

            // I11: duplicates -> 409 with specific codes
            mockMvc.perform(post("/api/users")
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(userPayload("ravi.m", "other@example.test", "9000000009", "EMP-99", bizRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));

            mockMvc.perform(post("/api/users")
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(userPayload("user.two", "RAVI.M@example.test", "9000000009", "EMP-99", bizRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));

            mockMvc.perform(post("/api/users")
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(userPayload("user.two", "two@example.test", "9000000001", "EMP-99", bizRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_TAKEN"));

            mockMvc.perform(post("/api/users")
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(userPayload("user.two", "two@example.test", "9000000009", "EMP-0042", bizRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_CODE_TAKEN"));
        } finally {
            rootLogger.detachAppender(appender);
        }
    }

    @Test // I12, I13, I14
    void enforcesRoleBranchCompatibilityPrimarySingleBranchAndEscalation() throws Exception {
        // I12: BUSINESS role + GROUP branch
        mockMvc.perform(post("/api/users")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.grp.mismatch", null, null, null, bizRole.getId(), List.of(b3Grp.getId()), b3Grp.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("BRANCH_OUTSIDE_WORKSPACES"));

        // I12: inactive role -> ROLE_INACTIVE + NO_ROLE
        mockMvc.perform(post("/api/users")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.inact.role", null, null, null, inactiveRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[*].code").value(org.hamcrest.Matchers.hasItems("ROLE_INACTIVE", "NO_ROLE")));

        // I13: 2 branches without primary -> PRIMARY_BRANCH_REQUIRED
        mockMvc.perform(post("/api/users")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.noprimary", null, null, null, bizRole.getId(), List.of(b1Biz.getId(), b2Biz.getId()), null)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("PRIMARY_BRANCH_REQUIRED"));

        // I13: single-branch role only with 2 branches -> SINGLE_BRANCH_ONLY
        mockMvc.perform(post("/api/users")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.agent.multi", null, null, null, agentRole.getId(), List.of(b1Biz.getId(), b2Biz.getId()), b1Biz.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("SINGLE_BRANCH_ONLY"));

        // I14: non-system caller cannot assign ADMIN role
        User limitedEditor = saveStaffUser("limited.ed", null, null, "Lim", "Ed",
            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());
        Authentication limitedAuth = authFor(limitedEditor,
            Map.of(CorePermissions.USER_VIEW, DataScope.ALL, CorePermissions.USER_EDIT, DataScope.ALL),
            Set.of(b1Biz.getId(), b2Biz.getId()));

        mockMvc.perform(post("/api/users")
                .with(authentication(limitedAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.escalate", null, null, null, adminRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("ROLE_EXCEEDS_OWN"));
    }

    @Test // I15, I16, I17, I25
    void enforcesBranchScopeFilteringPagingAndFormOptions() throws Exception {
        User uB1 = saveStaffUser("ravi.b1", "ravi.b1@example.test", "9100000001", "Ravi", "B1",
            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());
        User uB2 = saveStaffUser("arun.b2", "arun.b2@example.test", "9100000002", "Arun", "B2",
            List.of(bizRole.getId()), List.of(b2Biz.getId()), b2Biz.getId());
        saveStaffUser("nobody.none", null, "9100000003", "Nobody", "None",
            List.of(bizRole.getId()), List.of(), null);
        saveStaffUser("pravin.b1", "pravin.b1@example.test", "9100000004", "Pravin", "B1",
            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());

        Authentication b1Viewer = authFor(uB1,
            Map.of(
                CorePermissions.USER_VIEW, DataScope.BRANCH,
                CorePermissions.USER_EDIT, DataScope.BRANCH,
                CorePermissions.HOME_VIEW, DataScope.ALL
            ),
            Set.of(b1Biz.getId()));

        // I15: branch viewer sees only b1 users, never id=1, never b2
        mockMvc.perform(get("/api/users").with(authentication(b1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[*].username").value(org.hamcrest.Matchers.containsInAnyOrder("root.admin", "ravi.b1", "pravin.b1")))
            .andExpect(jsonPath("$.content[*].username").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("system"))));

        mockMvc.perform(get("/api/users?branchId=" + b2Biz.getId()).with(authentication(b1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/users/" + uB2.getId()).with(authentication(b1Viewer)))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users/1").with(authentication(adminAuth)))
            .andExpect(status().isNotFound());

        // I16: filtering, paging, size bounds
        mockMvc.perform(get("/api/users?q=rav&active=true&page=0&size=10").with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.content[0].username").value("pravin.b1"))
            .andExpect(jsonPath("$.content[1].username").value("ravi.b1"));

        mockMvc.perform(get("/api/users?size=500").with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // I17: branch-scoped editor cannot save user into b2
        mockMvc.perform(post("/api/users")
                .with(authentication(b1Viewer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.b1b2", null, null, null, agentRole.getId(), List.of(b1Biz.getId(), b2Biz.getId()), b1Biz.getId())))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/users")
                .with(authentication(b1Viewer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userPayload("u.b1only", null, null, null, agentRole.getId(), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isCreated());

        // I25: form options respect branch scope and exclude inactive roles
        mockMvc.perform(get("/api/users/form-options").with(authentication(b1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches.length()").value(1))
            .andExpect(jsonPath("$.branches[0].id").value(b1Biz.getId()))
            .andExpect(jsonPath("$.roles[*].code").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("OLD_ROLE"))));

        mockMvc.perform(get("/api/users/form-options").with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches.length()").value(3));
    }

    @Test // I18, I19, I20, I21, I22, I23, I24
    void handlesUpdatesRevocationDeactivationReactivationConcurrencyAndGuards() throws Exception {
        User staff = saveStaffUser("staff.user", "staff@example.test", "9200000001", "Staff", "One",
            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());

        // I18: admin editing own roles -> OWN_ACCESS_CHANGE; editing designation -> 200
        mockMvc.perform(put("/api/users/" + adminUser.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("admin@example.test", "9999999991", "Root", "Admin", "D1",
                    List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("OWN_ACCESS_CHANGE"));

        mockMvc.perform(put("/api/users/" + adminUser.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("admin@example.test", "9999999991", "Root", "Admin", "Lead Admin",
                    List.of(adminRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.designation").value("Lead Admin"));

        // I19: name-only change does NOT revoke; branch change revokes ACCESS_CHANGED
        sessionStore.start(staff.getLoginId(), ClientKind.WEB, LoanType.BUSINESS, "Edge", "127.0.0.1");
        mockMvc.perform(put("/api/users/" + staff.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("staff@example.test", "9200000001", "Staff", "Renamed", "FO",
                    List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isOk());
        assertThat(refreshTokenRepository.findAll().stream().filter(rt -> rt.getRevokedAt() == null)).hasSize(1);

        mockMvc.perform(put("/api/users/" + staff.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("staff@example.test", "9200000001", "Staff", "Renamed", "FO",
                    List.of(bizRole.getId()), List.of(b2Biz.getId()), b2Biz.getId())))
            .andExpect(status().isOk());
        assertThat(refreshTokenRepository.findAll().getFirst().getRevokeReason()).isEqualTo(RevokeReason.ACCESS_CHANGED);

        // I23: UserAccessChangeGuard hook blocks branch removal and deactivation; adding branch succeeds
        TestUserAccessChangeGuard.ENABLED.set(true);
        mockMvc.perform(put("/api/users/" + staff.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("staff@example.test", "9200000001", "Staff", "Renamed", "FO",
                    List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("AGENT_HAS_CUSTOMERS"));

        mockMvc.perform(put("/api/users/" + staff.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("staff@example.test", "9200000001", "Staff", "Renamed", "FO",
                    List.of(bizRole.getId()), List.of(b2Biz.getId(), b1Biz.getId()), b2Biz.getId())))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/users/" + staff.getId() + "/deactivate")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Resigned"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AGENT_HAS_CUSTOMERS"));
        TestUserAccessChangeGuard.ENABLED.set(false);

        // I20: issue real session JWT for staff, deactivate, verify 401 SESSION_REVOKED, audit, idempotent repeat
        UserLogin staffLogin = userLoginRepository.findById(staff.getLoginId()).orElseThrow();
        SessionView sv = sessionService.open(staffLogin, staff,
            new com.shreenidhi.microfin.core.auth.SessionContext(ClientKind.WEB, "Chrome", "127.0.0.1", null));
        String staffJwt = sv.accessToken();

        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/users/" + staff.getId() + "/deactivate")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Left organisation"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        assertThat(userLoginRepository.findById(staff.getLoginId()).orElseThrow().isActive()).isFalse();
        assertThat(refreshTokenRepository.findAll().stream()
            .filter(rt -> staff.getLoginId().equals(rt.getLoginId())))
            .allMatch(rt -> rt.getRevokedAt() != null)
            .anyMatch(rt -> rt.getRevokeReason() == RevokeReason.DEACTIVATED);

        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));

        long deactAuditCount = auditLogRepository.findAll().stream()
            .filter(a -> "users".equals(a.getTableName()) && staff.getId().equals(a.getRowId())
                && "Left organisation".equals(a.getReason()))
            .count();
        assertThat(deactAuditCount).isEqualTo(1);

        // Repeat deactivate -> 200, no duplicate audit row
        long auditRowsBeforeRepeat = auditLogRepository.findAll().stream()
            .filter(a -> "users".equals(a.getTableName()) && staff.getId().equals(a.getRowId()))
            .count();
        mockMvc.perform(post("/api/users/" + staff.getId() + "/deactivate")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Repeat call"}
                    """))
            .andExpect(status().isOk());
        long afterRepeatCount = auditLogRepository.findAll().stream()
            .filter(a -> "users".equals(a.getTableName()) && staff.getId().equals(a.getRowId()))
            .count();
        assertThat(afterRepeatCount).isEqualTo(auditRowsBeforeRepeat);
        assertThat(auditLogRepository.findAll().stream()
            .noneMatch(a -> "Repeat call".equals(a.getReason()))).isTrue();

        // I24: reactivate when stored role becomes inactive -> 400 ROLE_INACTIVE/NO_ROLE; edit inactive user, then activate -> 200 & password hash preserved
        String hashBeforeActivate = userLoginRepository.findById(staff.getLoginId()).orElseThrow().getPasswordHash();
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("UPDATE sn_core.user_role SET role_id = ? WHERE user_id = ?", inactiveRole.getId(), staff.getId());

        mockMvc.perform(post("/api/users/" + staff.getId() + "/activate")
                .with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[*].code").value(org.hamcrest.Matchers.hasItems("ROLE_INACTIVE", "NO_ROLE")));

        mockMvc.perform(put("/api/users/" + staff.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(userUpdatePayload("staff@example.test", "9200000001", "Staff", "Renamed", "FO",
                    List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/users/" + staff.getId() + "/activate")
                .with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(true));
        assertThat(userLoginRepository.findById(staff.getLoginId()).orElseThrow().getPasswordHash())
            .isEqualTo(hashBeforeActivate);

        // I21: deactivate self -> 400 DEACTIVATE_SELF; deactivate only remaining admin -> 400 LAST_ADMIN
        mockMvc.perform(post("/api/users/" + adminUser.getId() + "/deactivate")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Self"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DEACTIVATE_SELF"));

        Authentication deactivatorAuth = authFor(staff,
            Map.of(CorePermissions.USER_DEACTIVATE, DataScope.ALL), Set.of(b1Biz.getId()));
        mockMvc.perform(post("/api/users/" + adminUser.getId() + "/deactivate")
                .with(authentication(deactivatorAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Remove last admin"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("LAST_ADMIN"));

        // I22: two parallel PUTs removing ADMIN from the only two administrators -> one 200, one 400 LAST_ADMIN
        User secondAdmin = saveStaffUser("second.admin", "second@example.test", "9300000001", "Second", "Admin",
            List.of(adminRole.getId()), List.of(b1Biz.getId()), b1Biz.getId());
        Authentication secondAdminAuth = authFor(secondAdmin, Map.of(
            CorePermissions.USER_VIEW, DataScope.ALL,
            CorePermissions.USER_EDIT, DataScope.ALL), Set.of(b1Biz.getId()));

        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                startGate.await();
                return mockMvc.perform(put("/api/users/" + secondAdmin.getId())
                        .with(authentication(adminAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userUpdatePayload("second@example.test", "9300000001", "Second", "Admin", "Lead",
                            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
                    .andReturn().getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                startGate.await();
                return mockMvc.perform(put("/api/users/" + adminUser.getId())
                        .with(authentication(secondAdminAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userUpdatePayload("admin@example.test", "9999999991", "Root", "Admin", "Lead",
                            List.of(bizRole.getId()), List.of(b1Biz.getId()), b1Biz.getId())))
                    .andReturn().getResponse().getStatus();
            });
            startGate.countDown();
            List<Integer> statuses = List.of(f1.get(), f2.get());
            assertThat(statuses).containsExactlyInAnyOrder(200, 400);
        } finally {
            pool.shutdownNow();
        }
    }

    private Role saveRole(
        String code,
        String name,
        RoleLoanType loanType,
        boolean singleBranch,
        boolean active,
        Map<String, DataScope> grants
    ) {
        Role role = new Role();
        role.setCode(code);
        role.setName(name);
        role.setLoanType(loanType);
        role.setSingleBranch(singleBranch);
        role.setActive(active);
        Role saved = roleRepository.save(role);

        for (Map.Entry<String, DataScope> e : grants.entrySet()) {
            Permission p = permissionRepository.findByCode(e.getKey()).orElseThrow();
            RolePermission rp = new RolePermission();
            rp.setRoleId(saved.getId());
            rp.setPermissionId(p.getId());
            rp.setScope(e.getValue());
            rolePermissionRepository.save(rp);
        }
        return saved;
    }

    private Branch saveBranch(Long regionId, String code, String name, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.save(b);
    }

    private User saveStaffUser(
        String username,
        String email,
        String phone,
        String firstName,
        String lastName,
        List<Long> roleIds,
        List<Long> branchIds,
        Long primaryBranchId
    ) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setEmail(email);
        login.setPhone(phone);
        login.setPasswordHash(passwordEncoder.encode(temporaryPasswords.generate()));
        login.setMustResetPassword(false);
        login.setActive(true);
        UserLogin savedLogin = userLoginRepository.save(login);

        User user = new User();
        user.setLoginId(savedLogin.getId());
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setActive(true);
        User savedUser = userRepository.save(user);

        for (Long rid : roleIds) {
            UserRole ur = new UserRole();
            ur.setUserId(savedUser.getId());
            ur.setRoleId(rid);
            userRoleRepository.save(ur);
        }
        for (Long bid : branchIds) {
            UserBranch ub = new UserBranch();
            ub.setUserId(savedUser.getId());
            ub.setBranchId(bid);
            ub.setPrimaryBranch(bid.equals(primaryBranchId));
            userBranchRepository.save(ub);
        }
        return savedUser;
    }

    private static Authentication authFor(User user, Map<String, DataScope> grants, Set<Long> branchIds) {
        return AccessAuthentications.from(
            new AccessClaims(user.getId(), LoanType.BUSINESS, branchIds, grants),
            "test." + user.getId(),
            user.getFirstName()
        );
    }

    private static String userPayload(
        String username,
        String email,
        String phone,
        String empCode,
        Long roleId,
        List<Long> branchIds,
        Long primaryBranchId
    ) {
        return """
            {
              "username": "%s",
              "email": %s,
              "phone": %s,
              "firstName": "Ravi",
              "lastName": "M",
              "employeeCode": %s,
              "designation": "Officer",
              "roleIds": [%d],
              "branchIds": %s,
              "primaryBranchId": %s
            }
            """.formatted(
            username,
            email == null ? "null" : "\"" + email + "\"",
            phone == null ? "null" : "\"" + phone + "\"",
            empCode == null ? "null" : "\"" + empCode + "\"",
            roleId,
            branchIds.toString(),
            primaryBranchId == null ? "null" : primaryBranchId.toString()
        );
    }

    private static String userUpdatePayload(
        String email,
        String phone,
        String firstName,
        String lastName,
        String designation,
        List<Long> roleIds,
        List<Long> branchIds,
        Long primaryBranchId
    ) {
        return """
            {
              "email": %s,
              "phone": %s,
              "firstName": "%s",
              "lastName": %s,
              "employeeCode": null,
              "designation": %s,
              "roleIds": %s,
              "branchIds": %s,
              "primaryBranchId": %s
            }
            """.formatted(
            email == null ? "null" : "\"" + email + "\"",
            phone == null ? "null" : "\"" + phone + "\"",
            firstName,
            lastName == null ? "null" : "\"" + lastName + "\"",
            designation == null ? "null" : "\"" + designation + "\"",
            roleIds.toString(),
            branchIds.toString(),
            primaryBranchId == null ? "null" : primaryBranchId.toString()
        );
    }
}

