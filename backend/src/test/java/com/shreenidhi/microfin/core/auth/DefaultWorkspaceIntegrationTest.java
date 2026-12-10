package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessClaimsCodec;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec.DecodedToken;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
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
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end integration tests for T-05 combined roles and default workspace (I1, I3–I11).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DefaultWorkspaceIntegrationTest {

    private static final String PASS = "Tulip2026river";
    private static final String NEW_PASS = "Cedar2026forest";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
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
    @Autowired AuditLogRepository auditLogRepository;

    private Region region;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.save(state);

        region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.save(region);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanFixtures();
    }

    private void setDefaultWorkspaceByJdbc(Long userId, LoanType value) {
        TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer).update(
            "UPDATE sn_core.users SET default_workspace = ? WHERE id = ?",
            value == null ? null : value.name(), userId);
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
    void migrationV8CheckConstraintEnforcesDefaultWorkspaceValues() {
        User staff = createStaff("check.u", false, LoanType.GROUP);
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);

        assertThatThrownBy(() -> jdbc.update(
            "UPDATE sn_core.users SET default_workspace = 'BOTH' WHERE id = ?", staff.getId()))
            .isInstanceOf(DataAccessException.class);

        jdbc.update("UPDATE sn_core.users SET default_workspace = 'BUSINESS' WHERE id = ?", staff.getId());
        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace())
            .isEqualTo(LoanType.BUSINESS);

        jdbc.update("UPDATE sn_core.users SET default_workspace = NULL WHERE id = ?", staff.getId());
        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace()).isNull();
    }

    @Test
    void loginUsesDefaultWorkspaceWhenTwoWorkspacesAndFallsBackToWsWhenUnset() throws Exception {
        User staff = createDualRoleStaff("asha.k", LoanType.GROUP);

        MvcResult withDefault = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"%s"}
                    """.formatted(PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("GROUP"))
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            .andExpect(jsonPath("$.user.defaultWorkspace").value("GROUP"))
            .andExpect(jsonPath("$.user.workspaces", contains("BUSINESS", "GROUP")))
            .andExpect(jsonPath("$.user.workspaceRoles.BUSINESS", contains("Branch manager")))
            .andExpect(jsonPath("$.user.workspaceRoles.GROUP", contains("Branch manager", "Field officer")))
            .andReturn();

        String jwt = objectMapper.readTree(withDefault.getResponse().getContentAsString())
            .get("accessToken").asText();
        DecodedToken decoded = accessTokenCodec.decode(jwt);
        assertThat(decoded.stage()).isEqualTo(TokenStage.FULL);
        assertThat(AccessClaimsCodec.decode(decoded.claims()).workspace()).isEqualTo(LoanType.GROUP);
        // I3: T-04 stored the auto-picked workspace on the refresh-token row
        List<String> storedWorkspaces = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer).queryForList(
            "SELECT workspace FROM sn_core.refresh_token WHERE login_id = ?", String.class, staff.getLoginId());
        assertThat(storedWorkspaces).containsExactly("GROUP");

        // Login clears the thread-local JobActor, so later fixture writes go through JDBC.
        setDefaultWorkspaceByJdbc(staff.getId(), null);

        MvcResult withoutDefault = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha.k","password":"%s"}
                    """.formatted(PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value(nullValue()))
            .andExpect(jsonPath("$.user.defaultWorkspace").value(nullValue()))
            .andExpect(jsonPath("$.user.workspaceRoles.BUSINESS", contains("Branch manager")))
            .andExpect(jsonPath("$.user.workspaceRoles.GROUP", contains("Branch manager", "Field officer")))
            .andReturn();

        String wsJwt = objectMapper.readTree(withoutDefault.getResponse().getContentAsString())
            .get("accessToken").asText();
        assertThat(accessTokenCodec.decode(wsJwt).stage()).isEqualTo(TokenStage.WS);
    }

    @Test
    void singleWorkspaceIgnoresStoredDefaultAndKeepsColumnIntact() throws Exception {
        User staff = createStaff("single.u", false, LoanType.GROUP);
        Role bizRole = createRole("BIZ_AGENT", "Business agent", RoleLoanType.BUSINESS, true);
        grantHomeView(bizRole.getId());
        assignRole(staff.getId(), bizRole.getId());
        Branch bizBranch = createBranch("BR_BIZ", RoleLoanType.BUSINESS);
        assignBranch(staff.getId(), bizBranch.getId());

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"single.u","password":"%s"}
                    """.formatted(PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.user.defaultWorkspace").value(nullValue()))
            .andExpect(jsonPath("$.user.workspaceRoles.BUSINESS", contains("Business agent")));

        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace())
            .isEqualTo(LoanType.GROUP);

        // Restoring a GROUP role immediately activates the stored GROUP default again.
        Role grpRole = createRole("GRP_FO", "Field officer", RoleLoanType.GROUP, true);
        grantHomeView(grpRole.getId());
        assignRole(staff.getId(), grpRole.getId());

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"single.u","password":"%s"}
                    """.formatted(PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("GROUP"))
            .andExpect(jsonPath("$.user.defaultWorkspace").value("GROUP"));
    }

    @Test
    void putDefaultWorkspaceWritesAuditOnlyOnChangeAndHandlesClearAndEmptyBody() throws Exception {
        User staff = createDualRoleStaff("pref.u", null);
        String wsToken = loginAndGetToken("pref.u", PASS);

        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.defaultWorkspace").value("BUSINESS"));

        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace())
            .isEqualTo(LoanType.BUSINESS);
        List<AuditLog> auditsAfterFirst = auditLogRepository.findAll();
        assertThat(auditsAfterFirst).hasSize(1);
        AuditLog first = auditsAfterFirst.getFirst();
        assertThat(first.getSchemaName()).isEqualTo("sn_core");
        assertThat(first.getTableName()).isEqualTo("users");
        assertThat(first.getRowId()).isEqualTo(staff.getId());
        assertThat(first.getUserId()).isEqualTo(staff.getId());
        assertThat(first.getAction()).isEqualTo(AuditAction.UPDATE);
        assertThat(first.getReason()).isEqualTo("own default workspace");
        JsonNode beforeNode = objectMapper.readTree(first.getBeforeJson());
        JsonNode afterNode = objectMapper.readTree(first.getAfterJson());
        assertThat(beforeNode.get("defaultWorkspace").isNull()).isTrue();
        assertThat(afterNode.get("defaultWorkspace").asText()).isEqualTo("BUSINESS");

        // Idempotent repeat writes no new audit row.
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.defaultWorkspace").value("BUSINESS"));
        assertThat(auditLogRepository.findAll()).hasSize(1);

        // Explicit null clears default_workspace and records audit.
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":null}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.defaultWorkspace").value(nullValue()));
        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace()).isNull();
        assertThat(auditLogRepository.findAll()).hasSize(2);

        // Empty JSON object {} also clears when non-null.
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"GROUP"}
                    """))
            .andExpect(status().isOk());
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.defaultWorkspace").value(nullValue()));
        assertThat(userRepository.findById(staff.getId()).orElseThrow().getDefaultWorkspace()).isNull();
    }

    @Test
    void putDefaultWorkspaceValidationAndAuthorizationChecks() throws Exception {
        User bizOnly = createStaff("bizonly.u", false, null);
        Role bizRole = createRole("BIZ_ONLY", "Business only", RoleLoanType.BUSINESS, true);
        grantHomeView(bizRole.getId());
        assignRole(bizOnly.getId(), bizRole.getId());
        String fullBizToken = loginAndGetToken("bizonly.u", PASS);

        // I7: disallowed workspace -> 403 WORKSPACE_NOT_ALLOWED, DB & audit unchanged
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullBizToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"GROUP"}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("WORKSPACE_NOT_ALLOWED"));
        assertThat(userRepository.findById(bizOnly.getId()).orElseThrow().getDefaultWorkspace()).isNull();
        assertThat(auditLogRepository.findAll()).isEmpty();

        // I9: invalid enum "BOTH" -> 400 VALIDATION_FAILED
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullBizToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BOTH"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // I8: no token -> 401 UNAUTHENTICATED; PWD token -> 403 FORBIDDEN
        mockMvc.perform(put("/api/auth/default-workspace")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":null}
                    """))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        User pwdUser = createStaff("pwd.u", true, LoanType.BUSINESS);
        assignRole(pwdUser.getId(), bizRole.getId());
        String pwdToken = loginAndGetToken("pwd.u", PASS);
        mockMvc.perform(put("/api/auth/default-workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":null}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void passwordChangeFromPwdEntersDefaultAndSwitchDoesNotOverwriteDefault() throws Exception {
        // I10: PWD stage ignores default until password change completes
        User resetStaff = createStaff("reset.u", true, LoanType.BUSINESS);
        Role bothMgr = createRole("BM", "Branch manager", RoleLoanType.BOTH, true);
        grantHomeView(bothMgr.getId());
        assignRole(resetStaff.getId(), bothMgr.getId());
        Branch bizBranch = createBranch("BR_B", RoleLoanType.BUSINESS);
        assignBranch(resetStaff.getId(), bizBranch.getId());

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"reset.u","password":"%s"}
                    """.formatted(PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(true))
            .andExpect(jsonPath("$.workspace").value(nullValue()))
            .andExpect(jsonPath("$.user.defaultWorkspace").value(nullValue()))
            .andReturn();
        String pwdToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
            .get("accessToken").asText();

        MvcResult changed = mockMvc.perform(post("/api/auth/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword":"%s","newPassword":"%s"}
                    """.formatted(PASS, NEW_PASS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustResetPassword").value(false))
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.user.defaultWorkspace").value("BUSINESS"))
            .andReturn();
        String fullToken = objectMapper.readTree(changed.getResponse().getContentAsString())
            .get("accessToken").asText();
        assertThat(accessTokenCodec.decode(fullToken).stage()).isEqualTo(TokenStage.FULL);

        // I11: switching workspace leaves default_workspace untouched
        setDefaultWorkspaceByJdbc(resetStaff.getId(), LoanType.GROUP);
        String groupToken = loginAndGetToken("reset.u", NEW_PASS);

        mockMvc.perform(post("/api/auth/workspace")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + groupToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"choice":"BUSINESS"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workspace").value("BUSINESS"))
            .andExpect(jsonPath("$.user.defaultWorkspace").value("GROUP"));

        assertThat(userRepository.findById(resetStaff.getId()).orElseThrow().getDefaultWorkspace())
            .isEqualTo(LoanType.GROUP);
    }

    private User createDualRoleStaff(String username, LoanType defaultWorkspace) {
        User staff = createStaff(username, false, defaultWorkspace);
        Role bm = createRole("BM_" + username, "Branch manager", RoleLoanType.BOTH, true);
        Role fo = createRole("FO_" + username, "Field officer", RoleLoanType.GROUP, true);
        grantHomeView(bm.getId());
        grantHomeView(fo.getId());
        assignRole(staff.getId(), bm.getId());
        assignRole(staff.getId(), fo.getId());
        Branch bothBranch = createBranch("B_" + username, RoleLoanType.BOTH);
        assignBranch(staff.getId(), bothBranch.getId());
        return staff;
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"%s","password":"%s"}
                    """.formatted(username, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private int phoneSequence = 0;

    private User createStaff(String username, boolean mustReset, LoanType defaultWorkspace) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setEmail(username + "@shreenidhi.local");
        ul.setPhone(String.format("987654%04d", ++phoneSequence));
        ul.setPasswordHash(passwordEncoder.encode(PASS));
        ul.setMustResetPassword(mustReset);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName(username);
        u.setDefaultWorkspace(defaultWorkspace);
        u.setActive(true);
        return userRepository.save(u);
    }

    private Role createRole(String code, String name, RoleLoanType loanType, boolean active) {
        JobActor.set(SystemUser.ID);
        Role r = new Role();
        r.setCode(code);
        r.setName(name);
        r.setLoanType(loanType);
        r.setActive(active);
        return roleRepository.save(r);
    }

    private void grantHomeView(Long roleId) {
        Permission homeView = permissionRepository.findAllByCodeIn(Set.of("home.view")).getFirst();
        RolePermission rp = new RolePermission();
        rp.setRoleId(roleId);
        rp.setPermissionId(homeView.getId());
        rp.setScope(DataScope.BRANCH);
        rolePermissionRepository.save(rp);
    }

    private void assignRole(Long userId, Long roleId) {
        JobActor.set(SystemUser.ID);
        UserRole ur = new UserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        userRoleRepository.save(ur);
    }

    private Branch createBranch(String code, RoleLoanType loanType) {
        JobActor.set(SystemUser.ID);
        Branch b = new Branch();
        b.setRegionId(region.getId());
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
