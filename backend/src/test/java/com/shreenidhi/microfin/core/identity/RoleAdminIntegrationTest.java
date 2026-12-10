package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.shreenidhi.microfin.core.auth.SessionStore;
import com.shreenidhi.microfin.core.auth.TemporaryPasswords;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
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
 * Integration tests for V9 schema/seeds and role management API (T-24 I1, I3–I9).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RoleAdminIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired SessionStore sessionStore;
    @Autowired TemporaryPasswords temporaryPasswords;
    @Autowired PasswordEncoder passwordEncoder;

    private Role adminRole;
    private User adminUser;
    private Authentication adminAuth;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
        adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        adminUser = createStaffUser("test.admin", null, "Test", "Admin", List.of(adminRole.getId()));
        adminAuth = fullAdminAuth(adminUser);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_core.audit_log WHERE user_id <> 1 OR table_name IN ('roles', 'users')");
        migrateJdbc.update("DELETE FROM sn_core.refresh_token");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id <> 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id <> 1");
        migrateJdbc.update(
            "DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.permission WHERE code LIKE 'test.%'");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I1
    void v9MigrationSeedsParentsConstraintsAndAdminGrants() {
        Permission roleView = permissionRepository.findByCode(CorePermissions.ROLE_VIEW).orElseThrow();
        Permission roleEdit = permissionRepository.findByCode(CorePermissions.ROLE_EDIT).orElseThrow();
        Permission permView = permissionRepository.findByCode(CorePermissions.PERMISSION_VIEW).orElseThrow();
        Permission userView = permissionRepository.findByCode(CorePermissions.USER_VIEW).orElseThrow();
        Permission userEdit = permissionRepository.findByCode(CorePermissions.USER_EDIT).orElseThrow();
        Permission userDeactivate = permissionRepository.findByCode(CorePermissions.USER_DEACTIVATE).orElseThrow();
        Permission pwReset = permissionRepository.findByCode(CorePermissions.USER_PASSWORD_RESET).orElseThrow();
        Permission sessView = permissionRepository.findByCode(CorePermissions.USER_SESSION_VIEW).orElseThrow();
        Permission sessEnd = permissionRepository.findByCode(CorePermissions.USER_SESSION_END).orElseThrow();

        assertThat(roleEdit.getParentId()).isEqualTo(roleView.getId());
        assertThat(permView.getParentId()).isEqualTo(roleView.getId());
        assertThat(userEdit.getParentId()).isEqualTo(userView.getId());
        assertThat(userDeactivate.getParentId()).isEqualTo(userView.getId());
        assertThat(pwReset.getParentId()).isEqualTo(userView.getId());
        assertThat(sessView.getParentId()).isEqualTo(userView.getId());
        assertThat(sessEnd.getParentId()).isEqualTo(userView.getId());
        assertThat(adminRole.isSingleBranch()).isFalse();

        List<RolePermission> adminGrants = rolePermissionRepository.findByRoleId(adminRole.getId());
        assertThat(adminGrants.stream().map(RolePermission::getPermissionId))
            .contains(roleView.getId(), roleEdit.getId(), userView.getId(), userEdit.getId(), userDeactivate.getId());
        assertThat(adminGrants).allMatch(g -> g.getScope() == DataScope.ALL);

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThatThrownBy(() -> migrateJdbc.update(
            """
            INSERT INTO sn_core.roles (code, name, loan_type, system_role, single_branch, active, created_at, created_by)
            VALUES ('ADMIN_DUP', 'Administrator', 'BOTH', 0, 0, 1, NOW(3), 1)
            """))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("uk_roles_name_type");

        migrateJdbc.update(
            """
            INSERT INTO sn_core.user_login (username, phone, password_hash, created_at, created_by)
            VALUES ('u_phone_1', '9876543210', 'h1', NOW(3), 1)
            """);
        assertThatThrownBy(() -> migrateJdbc.update(
            """
            INSERT INTO sn_core.user_login (username, phone, password_hash, created_at, created_by)
            VALUES ('u_phone_2', '9876543210', 'h2', NOW(3), 1)
            """))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("uk_user_login_phone");
    }

    @Test // I3, I4, I5, I6
    void createsValidatesDuplicatesAndLocksSystemRoles() throws Exception {
        String createBody = """
            {
              "code": "BRANCH_MGR",
              "name": "Branch Manager",
              "description": "Branch lead",
              "appliesTo": "BUSINESS",
              "singleBranch": false,
              "grants": [
                {"code": "role.view", "dataScope": "ALL"},
                {"code": "user.view", "dataScope": "BRANCH"}
              ]
            }
            """;

        MvcResult created = mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("BRANCH_MGR"))
            .andExpect(jsonPath("$.grants.length()").value(2))
            .andReturn();

        Long roleId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        List<AuditLog> roleAudits = auditLogRepository.findAll().stream()
            .filter(a -> "roles".equals(a.getTableName()) && roleId.equals(a.getRowId()))
            .toList();
        assertThat(roleAudits).hasSize(1);
        assertThat(roleAudits.getFirst().getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(roleAudits.getFirst().getAfterJson()).contains("user.view");

        // I5: duplicate code -> 409 ROLE_CODE_TAKEN; duplicate (name, type) -> 409 ROLE_NAME_TAKEN
        mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"BRANCH_MGR","name":"Other","appliesTo":"GROUP","singleBranch":false,"grants":[]}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROLE_CODE_TAKEN"));

        mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"BRANCH_MGR_2","name":"Branch Manager","appliesTo":"BUSINESS","singleBranch":false,"grants":[]}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROLE_NAME_TAKEN"));

        // Same name in other loan type -> 201
        mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"GRP_MGR","name":"Branch Manager","appliesTo":"GROUP","singleBranch":false,"grants":[]}
                    """))
            .andExpect(status().isCreated());

        // I4: all four grant violations reported together
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission
                (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('test.group_only', 'API', NULL, 'Test Group Only', 'GROUP', 9999, 0, NOW(3), 1)
            """);

        MvcResult badGrants = mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "BAD_GRANTS",
                      "name": "Bad Grants",
                      "appliesTo": "BUSINESS",
                      "singleBranch": false,
                      "grants": [
                        {"code": "role.edit", "dataScope": "ALL"},
                        {"code": "test.group_only", "dataScope": "ALL"},
                        {"code": "account.view", "dataScope": "ALL"},
                        {"code": "home.view", "dataScope": "OWN"}
                      ]
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andReturn();

        JsonNode errArr = objectMapper.readTree(badGrants.getResponse().getContentAsString()).get("errors");
        assertThat(errArr.size()).isEqualTo(4);
        assertThat(errArr.toString())
            .contains("PERMISSION_PARENT_MISSING")
            .contains("PERMISSION_LOAN_TYPE")
            .contains("PERMISSION_IMPLICIT")
            .contains("SCOPE_NOT_APPLICABLE");

        // I6: system role locked on PUT and deactivate
        mockMvc.perform(put("/api/roles/" + adminRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Hacked","appliesTo":"BOTH","singleBranch":false,"grants":[]}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SYSTEM_ROLE_LOCKED"));

        mockMvc.perform(post("/api/roles/" + adminRole.getId() + "/deactivate")
                .with(authentication(adminAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SYSTEM_ROLE_LOCKED"));

        mockMvc.perform(get("/api/roles").with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.code=='BRANCH_MGR')].grantCount").value(2));
    }

    @Test // I7, I8, I9
    void revokesSessionsOnNarrowingOnlyAndPreventsGrantEscalation() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "LIMITED_ROLE",
                      "name": "Limited Role",
                      "appliesTo": "BOTH",
                      "singleBranch": false,
                      "grants": [
                        {"code": "role.view", "dataScope": "ALL"},
                        {"code": "role.edit", "dataScope": "ALL"},
                        {"code": "user.view", "dataScope": "BRANCH"}
                      ]
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        Long limitedRoleId = objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();

        User h1 = createStaffUser("holder.one", null, "Holder", "One", List.of(limitedRoleId));
        User h2 = createStaffUser("holder.two", null, "Holder", "Two", List.of(limitedRoleId));
        sessionStore.start(h1.getLoginId(), ClientKind.WEB, LoanType.BUSINESS, "Chrome", "127.0.0.1");
        sessionStore.start(h2.getLoginId(), ClientKind.WEB, LoanType.BUSINESS, "Firefox", "127.0.0.1");

        // I8: widening/adding only does NOT touch holders' sessions
        mockMvc.perform(put("/api/roles/" + limitedRoleId)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Limited Role",
                      "appliesTo": "BOTH",
                      "singleBranch": false,
                      "grants": [
                        {"code": "role.view", "dataScope": "ALL"},
                        {"code": "role.edit", "dataScope": "ALL"},
                        {"code": "user.view", "dataScope": "ALL"}
                      ]
                    }
                    """))
            .andExpect(status().isOk());

        assertThat(refreshTokenRepository.findAll().stream()
            .filter(rt -> rt.getRevokedAt() == null))
            .hasSize(2);

        // I7: removing a code revokes active holders with ACCESS_CHANGED and sets sessions_valid_after
        mockMvc.perform(put("/api/roles/" + limitedRoleId)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Limited Role",
                      "appliesTo": "BOTH",
                      "singleBranch": false,
                      "grants": [
                        {"code": "role.view", "dataScope": "ALL"},
                        {"code": "role.edit", "dataScope": "ALL"}
                      ]
                    }
                    """))
            .andExpect(status().isOk());

        List<RefreshToken> revoked = refreshTokenRepository.findAll();
        assertThat(revoked).hasSize(2);
        assertThat(revoked).allMatch(rt -> rt.getRevokeReason() == RevokeReason.ACCESS_CHANGED);
        assertThat(userLoginRepository.findById(h1.getLoginId()).orElseThrow().getSessionsValidAfter()).isNotNull();
        assertThat(userLoginRepository.findById(h2.getLoginId()).orElseThrow().getSessionsValidAfter()).isNotNull();

        List<AuditLog> permAudits = auditLogRepository.findAll().stream()
            .filter(a -> "roles".equals(a.getTableName()) && limitedRoleId.equals(a.getRowId())
                && a.getAction() == AuditAction.PERMISSION)
            .toList();
        assertThat(permAudits).hasSize(2);
        AuditLog narrowing = permAudits.getLast();
        assertThat(narrowing.getBeforeJson()).contains("user.view");
        assertThat(narrowing.getAfterJson()).doesNotContain("user.view").contains("role.edit");

        // singleBranch omitted in the body -> defaults to false (primitive field), not 500
        mockMvc.perform(post("/api/roles")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"NO_SB_FLAG","name":"No flag","appliesTo":"BOTH","grants":[]}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.singleBranch").value(false));

        // I9: non-system user holding role.view + role.edit cannot grant user.view
        Authentication limitedAuth = AccessAuthentications.from(
            new AccessClaims(h1.getId(), LoanType.BUSINESS, Set.of(),
                Map.of(CorePermissions.ROLE_VIEW, DataScope.ALL, CorePermissions.ROLE_EDIT, DataScope.ALL)),
            "holder.one", "Holder One");

        mockMvc.perform(post("/api/roles")
                .with(authentication(limitedAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "ESCALATE_ROLE",
                      "name": "Escalate Role",
                      "appliesTo": "BUSINESS",
                      "singleBranch": false,
                      "grants": [
                        {"code": "user.view", "dataScope": "ALL"}
                      ]
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("GRANT_EXCEEDS_OWN"));
    }

    private User createStaffUser(
        String username,
        String phone,
        String firstName,
        String lastName,
        List<Long> roleIds
    ) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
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

        for (Long roleId : roleIds) {
            UserRole ur = new UserRole();
            ur.setUserId(savedUser.getId());
            ur.setRoleId(roleId);
            userRoleRepository.save(ur);
        }
        return savedUser;
    }

    private static Authentication fullAdminAuth(User user) {
        return AccessAuthentications.from(
            new AccessClaims(
                user.getId(),
                LoanType.BUSINESS,
                Set.of(),
                Map.of(
                    CorePermissions.ROLE_VIEW, DataScope.ALL,
                    CorePermissions.ROLE_EDIT, DataScope.ALL,
                    CorePermissions.PERMISSION_VIEW, DataScope.ALL,
                    CorePermissions.USER_VIEW, DataScope.ALL,
                    CorePermissions.USER_EDIT, DataScope.ALL,
                    CorePermissions.USER_DEACTIVATE, DataScope.ALL
                )
            ),
            "test.admin",
            "Test Admin"
        );
    }
}

