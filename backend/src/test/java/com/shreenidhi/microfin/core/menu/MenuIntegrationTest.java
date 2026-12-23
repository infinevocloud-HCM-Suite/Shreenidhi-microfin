package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.auth.ClientKind;
import com.shreenidhi.microfin.core.auth.SessionStore;
import com.shreenidhi.microfin.core.identity.CorePermissions;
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
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBar;
import com.shreenidhi.microfin.core.menu.domain.RolePhoneBarRepository;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for {@code GET /api/me/menu} and {@code GET/PUT /api/roles/{id}/phone-bar} (T-06 I3–I12).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class MenuIntegrationTest {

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
    @Autowired MenuItemRepository menuItemRepository;
    @Autowired RolePhoneBarRepository rolePhoneBarRepository;
    @Autowired SessionStore sessionStore;

    private Role adminRole;
    private User adminUser;
    private Authentication adminAuth;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
        adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        adminUser = createUser("menu.admin", List.of(adminRole.getId()));
        adminAuth = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL,
            CorePermissions.ROLE_VIEW, DataScope.ALL,
            CorePermissions.ROLE_EDIT, DataScope.ALL
        ));
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        // Only this class's fixtures: users 'menu.*' and the roles created by createRole (review 2026-12-11).
        String roles = "('R1_ACTIVE', 'R2_INACTIVE', 'BIZ_AGENT', 'NO_HOME')";
        String logins = "SELECT id FROM sn_core.user_login WHERE username LIKE 'menu.%'";
        String users = "SELECT id FROM sn_core.users WHERE login_id IN (" + logins + ")";
        migrateJdbc.update("DELETE FROM sn_core.audit_log WHERE user_id IN (" + users + ") OR table_name = 'role_phone_bar'");
        migrateJdbc.update("DELETE FROM sn_core.role_phone_bar");
        migrateJdbc.update("DELETE FROM sn_core.refresh_token WHERE login_id IN (" + logins + ")");
        migrateJdbc.update("DELETE FROM sn_core.user_branch WHERE user_id IN (" + users + ")");
        migrateJdbc.update("DELETE FROM sn_core.user_role WHERE user_id IN (" + users + ")");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE login_id IN (" + logins + ")");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE username LIKE 'menu.%'");
        migrateJdbc.update(
            "DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code IN " + roles);
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code IN " + roles);
        migrateJdbc.update("DELETE FROM sn_core.menu_item WHERE item_key LIKE 't-%'");
        migrateJdbc.update("DELETE FROM sn_core.permission WHERE code LIKE 'test.%'");
    }

    @Test // I3, I4, I6
    void meMenuFiltersByActionsWorkspaceAndEnforcesAuth() throws Exception {
        // I3: user with home, users, roles
        Authentication userAuth = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            CorePermissions.HOME_VIEW, DataScope.ALL,
            CorePermissions.USER_VIEW, DataScope.ALL,
            CorePermissions.ROLE_VIEW, DataScope.ALL,
            AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL
        ));

        mockMvc.perform(get("/api/me/menu").with(authentication(userAuth)))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.items[0].key").value("home"))
            .andExpect(jsonPath("$.items[1].key").value("admin"))
            .andExpect(jsonPath("$.items[1].children[0].key").value("users"))
            .andExpect(jsonPath("$.items[1].children[1].key").value("roles"))
            .andExpect(jsonPath("$.phoneBar.length()").value(1))
            .andExpect(jsonPath("$.phoneBar[0].key").value("home"))
            .andExpect(jsonPath("$.landingPath").value("/app/home"));

        // I4: user with only account.menu.view -> empty menu and null landingPath
        Authentication emptyAuth = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL
        ));

        mockMvc.perform(get("/api/me/menu").with(authentication(emptyAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isEmpty())
            .andExpect(jsonPath("$.phoneBar").isEmpty())
            .andExpect(jsonPath("$.landingPath").doesNotExist());

        // I6: 403 without account.menu.view, 401 without token
        Authentication noMenuPermAuth = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            CorePermissions.HOME_VIEW, DataScope.ALL
        ));
        mockMvc.perform(get("/api/me/menu").with(authentication(noMenuPermAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/me/menu"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test // I5
    void meMenuComposesPhoneBarFromActiveMatchingRolesOnly() throws Exception {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission (code, kind, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('test.a', 'SCREEN', 'Test A', 'BUSINESS', 100, 0, NOW(3), 1),
                   ('test.b', 'SCREEN', 'Test B', 'BOTH',     110, 0, NOW(3), 1),
                   ('test.c', 'SCREEN', 'Test C', 'GROUP',    120, 0, NOW(3), 1)
            """
        );
        Long pA = permissionRepository.findByCode("test.a").orElseThrow().getId();
        Long pB = permissionRepository.findByCode("test.b").orElseThrow().getId();
        Long pC = permissionRepository.findByCode("test.c").orElseThrow().getId();

        migrateJdbc.update(
            """
            INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
            VALUES ('t-a', 'ITEM', NULL, 'menu.t-a', 'Test A', '/app/t-a', 'circle', ?, 'BUSINESS', 20, 1, NOW(3), 1),
                   ('t-b', 'ITEM', NULL, 'menu.t-b', 'Test B', '/app/t-b', 'circle', ?, 'BOTH',     30, 1, NOW(3), 1),
                   ('t-c', 'ITEM', NULL, 'menu.t-c', 'Test C', '/app/t-c', 'circle', ?, 'GROUP',    40, 1, NOW(3), 1)
            """,
            pA, pB, pC
        );
        Long mA = menuItemRepository.findByItemKeyIn(List.of("t-a")).getFirst().getId();
        Long mB = menuItemRepository.findByItemKeyIn(List.of("t-b")).getFirst().getId();

        Role r1 = createRole("R1_ACTIVE", "Active Role", RoleLoanType.BOTH, true, List.of(pA, pB, pC));
        Role r2 = createRole("R2_INACTIVE", "Inactive Role", RoleLoanType.BOTH, false, List.of(pA, pB));
        User staff = createUser("menu.staff", List.of(r1.getId(), r2.getId()));

        RolePhoneBar pin1 = new RolePhoneBar();
        pin1.setRoleId(r1.getId());
        pin1.setMenuItemId(mB);
        pin1.setSlot((byte) 1);
        rolePhoneBarRepository.saveAndFlush(pin1);

        RolePhoneBar pin2 = new RolePhoneBar();
        pin2.setRoleId(r2.getId());
        pin2.setMenuItemId(mA);
        pin2.setSlot((byte) 1);
        rolePhoneBarRepository.saveAndFlush(pin2);

        Authentication staffAuth = authFor(staff.getId(), LoanType.BUSINESS, Map.of(
            AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL,
            CorePermissions.HOME_VIEW, DataScope.ALL,
            "test.a", DataScope.ALL,
            "test.b", DataScope.ALL,
            "test.c", DataScope.ALL
        ));

        MvcResult res = mockMvc.perform(get("/api/me/menu").with(authentication(staffAuth)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());

        // t-b pinned by active R1 comes first, then drawer fill: home (10), t-a (20); t-c (GROUP) absent
        assertThat(json.get("phoneBar")).hasSize(3);
        assertThat(json.get("phoneBar").get(0).get("key").asString()).isEqualTo("t-b");
        assertThat(json.get("phoneBar").get(1).get("key").asString()).isEqualTo("home");
        assertThat(json.get("phoneBar").get(2).get("key").asString()).isEqualTo("t-a");
        assertThat(json.get("landingPath").asString()).isEqualTo("/app/t-b");
    }

    @Test // I7, I8, I9, I10, I11, I12
    void managesRolePhoneBarValidatesAuditsAndProtectsEndpoints() throws Exception {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission (code, kind, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('test.grp', 'SCREEN', 'Test Grp', 'GROUP', 200, 0, NOW(3), 1)
            """
        );
        Long pGrp = permissionRepository.findByCode("test.grp").orElseThrow().getId();
        migrateJdbc.update(
            """
            INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
            VALUES ('t-grp', 'ITEM', NULL, 'menu.t-grp', 'Test Grp', '/app/t-grp', 'circle', ?, 'GROUP', 200, 1, NOW(3), 1)
            """,
            pGrp
        );

        Long pHome = permissionRepository.findByCode(CorePermissions.HOME_VIEW).orElseThrow().getId();
        Long pUser = permissionRepository.findByCode(CorePermissions.USER_VIEW).orElseThrow().getId();

        Role bizRole = createRole("BIZ_AGENT", "Biz Agent", RoleLoanType.BUSINESS, true, List.of(pHome, pUser));
        Role noHomeRole = createRole("NO_HOME", "No Home", RoleLoanType.BUSINESS, true, List.of(pUser));

        // I7: GET options exclude desk-only and GROUP-only items; 404 unknown; 403 without role.view
        mockMvc.perform(get("/api/roles/{id}/phone-bar", bizRole.getId()).with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.roleId").value(bizRole.getId()))
            .andExpect(jsonPath("$.itemKeys").isEmpty())
            .andExpect(jsonPath("$.options.length()").value(4))
            .andExpect(jsonPath("$.options[0].key").value("home"))
            .andExpect(jsonPath("$.options[1].key").value("collection-screen"))
            .andExpect(jsonPath("$.options[2].key").value("record-receipt"))
            .andExpect(jsonPath("$.options[3].key").value("cash-handover"));

        mockMvc.perform(get("/api/roles/999999/phone-bar").with(authentication(adminAuth)))
            .andExpect(status().isNotFound());

        Authentication noRoleView = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            CorePermissions.HOME_VIEW, DataScope.ALL
        ));
        mockMvc.perform(get("/api/roles/{id}/phone-bar", bizRole.getId()).with(authentication(noRoleView)))
            .andExpect(status().isForbidden());

        // I8: PUT valid shortcut writes role_phone_bar and 1 audit row; repeat writes no second audit row
        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["home"]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.itemKeys[0]").value("home"));

        List<RolePhoneBar> savedBars = rolePhoneBarRepository.findByRoleIdOrderBySlot(bizRole.getId());
        assertThat(savedBars).hasSize(1);
        assertThat(savedBars.getFirst().getSlot()).isEqualTo((byte) 1);

        List<AuditLog> audits = auditLogRepository.findAll().stream()
            .filter(a -> "role_phone_bar".equals(a.getTableName()) && bizRole.getId().equals(a.getRowId()))
            .toList();
        assertThat(audits).hasSize(1);
        AuditLog audit = audits.getFirst();
        assertThat(audit.getSchemaName()).isEqualTo("sn_core");
        assertThat(audit.getAction()).isEqualTo(AuditAction.UPDATE);
        assertThat(objectMapper.readTree(audit.getBeforeJson()).get("itemKeys")).isEmpty();
        assertThat(objectMapper.readTree(audit.getAfterJson()).get("itemKeys").get(0).asString()).isEqualTo("home");

        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["home"]}
                    """))
            .andExpect(status().isOk());
        assertThat(auditLogRepository.findAll().stream()
            .filter(a -> "role_phone_bar".equals(a.getTableName()) && bizRole.getId().equals(a.getRowId()))
            .count()).isEqualTo(1);

        // I7 slot-order check: non-alphabetical shortcuts returned in slot order by GET
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission (code, kind, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('test.z', 'SCREEN', 'Test Z', 'BUSINESS', 210, 0, NOW(3), 1)
            """
        );
        Long pZ = permissionRepository.findByCode("test.z").orElseThrow().getId();
        migrateJdbc.update(
            """
            INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
            VALUES ('t-z', 'ITEM', NULL, 'menu.t-z', 'Test Z', '/app/t-z', 'circle', ?, 'BUSINESS', 210, 1, NOW(3), 1)
            """,
            pZ
        );
        RolePermission bizGrantZ = new RolePermission();
        bizGrantZ.setRoleId(bizRole.getId());
        bizGrantZ.setPermissionId(pZ);
        bizGrantZ.setScope(DataScope.ALL);
        rolePermissionRepository.saveAndFlush(bizGrantZ);

        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["t-z","home"]}
                    """))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/roles/{id}/phone-bar", bizRole.getId()).with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.itemKeys.length()").value(2))
            .andExpect(jsonPath("$.itemKeys[0]").value("t-z"))
            .andExpect(jsonPath("$.itemKeys[1]").value("home"));

        // Restore ["home"] before I9 so I9 asserts exact unchanged ["home"] after invalid PUT
        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["home"]}
                    """))
            .andExpect(status().isOk());

        // I9: invalid multi-fault payload reports all violation codes and leaves DB unchanged
        MvcResult badRes = mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["users","nope","home","home","x","y"]}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andReturn();
        JsonNode errArr = objectMapper.readTree(badRes.getResponse().getContentAsString()).get("errors");
        List<String> codes = new java.util.ArrayList<>();
        errArr.forEach(n -> codes.add(n.get("code").asString()));
        assertThat(codes).contains(
            "PHONE_BAR_TOO_MANY", "PHONE_BAR_NOT_ALLOWED", "PHONE_BAR_UNKNOWN", "PHONE_BAR_DUPLICATE");
        assertThat(rolePhoneBarRepository.findItemKeysByRoleIdOrderBySlot(bizRole.getId()))
            .containsExactly("home");

        // I10: role without home.view -> PHONE_BAR_NOT_GRANTED
        mockMvc.perform(put("/api/roles/{id}/phone-bar", noHomeRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["home"]}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("PHONE_BAR_NOT_GRANTED"));

        // I11: PUT on ADMIN allowed and does not revoke refresh tokens
        sessionStore.start(adminUser.getLoginId(), ClientKind.WEB, LoanType.BUSINESS, "browser", "127.0.0.1");
        mockMvc.perform(put("/api/roles/{id}/phone-bar", adminRole.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":["home"]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.itemKeys[0]").value("home"));
        List<RefreshToken> tokens = refreshTokenRepository.findAll();
        assertThat(tokens).isNotEmpty().allMatch(rt -> rt.getRevokedAt() == null);

        // I12: PUT without role.edit -> 403, without token -> 401
        Authentication roleViewOnly = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            CorePermissions.ROLE_VIEW, DataScope.ALL
        ));
        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .with(authentication(roleViewOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":[]}
                    """))
            .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/roles/{id}/phone-bar", bizRole.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"itemKeys":[]}
                    """))
            .andExpect(status().isUnauthorized());
    }

    private Role createRole(String code, String name, RoleLoanType loanType, boolean active, List<Long> permIds) {
        Role role = new Role();
        role.setCode(code);
        role.setName(name);
        role.setLoanType(loanType);
        role.setActive(active);
        Role saved = roleRepository.saveAndFlush(role);
        for (Long permId : permIds) {
            RolePermission rp = new RolePermission();
            rp.setRoleId(saved.getId());
            rp.setPermissionId(permId);
            rp.setScope(DataScope.ALL);
            rolePermissionRepository.save(rp);
        }
        rolePermissionRepository.flush();
        return saved;
    }

    private User createUser(String username, List<Long> roleIds) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("!");
        login.setMustResetPassword(false);
        login.setActive(true);
        UserLogin savedLogin = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(savedLogin.getId());
        user.setFirstName("Menu");
        user.setLastName("Tester");
        user.setActive(true);
        User savedUser = userRepository.saveAndFlush(user);

        for (Long roleId : roleIds) {
            UserRole ur = new UserRole();
            ur.setUserId(savedUser.getId());
            ur.setRoleId(roleId);
            userRoleRepository.save(ur);
        }
        userRoleRepository.flush();
        return savedUser;
    }

    private Authentication authFor(Long userId, LoanType ws, Map<String, DataScope> grants) {
        return AccessAuthentications.from(
            new AccessClaims(userId, ws, Set.of(1L), grants),
            "tester",
            "Menu Tester"
        );
    }
}
