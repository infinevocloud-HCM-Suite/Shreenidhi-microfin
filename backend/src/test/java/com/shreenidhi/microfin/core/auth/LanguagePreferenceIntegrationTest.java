package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.SupportedLanguage;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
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
import java.util.Map;
import java.util.UUID;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end integration tests for T-49 per-user language preference (I1–I4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LanguagePreferenceIntegrationTest {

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

    private String password;
    private Branch branch;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
        password = "LangTest-" + UUID.randomUUID();

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.save(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.save(region);

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("BLR01");
        branch.setName("Bengaluru Main");
        branch.setLoanType(RoleLoanType.BUSINESS);
        branch.setReceiptPrefix("BL");
        branch = branchRepository.save(branch);
    }

    @AfterEach
    void tearDown() {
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

    private User createStaffUser(String username) {
        Role role = new Role();
        role.setCode("OFFICER_" + username.toUpperCase());
        role.setName("Officer");
        role.setLoanType(RoleLoanType.BUSINESS);
        role = roleRepository.save(role);

        Permission viewHome = permissionRepository.findByCode("home.view").orElseThrow();
        RolePermission rp = new RolePermission();
        rp.setRoleId(role.getId());
        rp.setPermissionId(viewHome.getId());
        rp.setScope(DataScope.BRANCH);
        rolePermissionRepository.save(rp);

        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash(passwordEncoder.encode(password));
        login.setPhone("9800000001");
        login.setMustResetPassword(false);
        login = userLoginRepository.save(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName("Asha");
        user.setLastName("Rao");
        user = userRepository.save(user);

        UserRole userRole = new UserRole();
        userRole.setUserId(user.getId());
        userRole.setRoleId(role.getId());
        userRoleRepository.save(userRole);

        UserBranch userBranch = new UserBranch();
        userBranch.setUserId(user.getId());
        userBranch.setBranchId(branch.getId());
        userBranchRepository.save(userBranch);

        return user;
    }

    @Test
    void i1AndI2UpdateLanguagePersistsAndFlowsThroughLoginRefreshAndMe() throws Exception {
        User user = createStaffUser("asha_kn");

        // Initial login defaults to en
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha_kn","password":"%s"}
                    """.formatted(password)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.preferredLanguage").value("en"))
            .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken = loginJson.path("accessToken").asString();
        String refreshToken = loginJson.path("refreshToken").asString();

        // I1: PUT /api/auth/language -> kn
        mockMvc.perform(put("/api/auth/language")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"language":"kn"}
                    """))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
            .andExpect(jsonPath("$.preferredLanguage").value("kn"));

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getPreferredLanguage()).isEqualTo(SupportedLanguage.kn);

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits).anySatisfy(a -> {
            assertThat(a.getSchemaName()).isEqualTo("sn_core");
            assertThat(a.getTableName()).isEqualTo("users");
            assertThat(a.getRowId()).isEqualTo(user.getId());
            assertThat(a.getAction()).isEqualTo(AuditAction.UPDATE);
            assertThat(a.getBeforeJson()).contains("\"preferredLanguage\"").contains("\"en\"");
            assertThat(a.getAfterJson()).contains("\"preferredLanguage\"").contains("\"kn\"");
        });

        // I2: GET /api/auth/me, POST /api/auth/refresh, POST /api/auth/login reflect kn
        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.preferredLanguage").value("kn"));

        mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"refreshToken":"%s"}
                    """.formatted(refreshToken)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.preferredLanguage").value("kn"));

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha_kn","password":"%s"}
                    """.formatted(password)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.preferredLanguage").value("kn"));
    }

    @Test
    void i3RejectsInvalidOrNullLanguage() throws Exception {
        createStaffUser("asha_bad");

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"asha_bad","password":"%s"}
                    """.formatted(password)))
            .andExpect(status().isOk())
            .andReturn();

        String accessToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
            .path("accessToken").asString();

        mockMvc.perform(put("/api/auth/language")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"language":"fr"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put("/api/auth/language")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"language":null}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void i4RequiresAuthenticationAndAuthority() throws Exception {
        User user = createStaffUser("asha_auth");

        // 401 without token
        mockMvc.perform(put("/api/auth/language")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"language":"kn"}
                    """))
            .andExpect(status().isUnauthorized());

        // 403 when token lacks account.language.change (e.g., PWD-only token)
        String pwdToken = accessTokenCodec.encode(
            TokenStage.PWD, user.getId(), "asha_auth", "Asha Rao", null).token();

        mockMvc.perform(put("/api/auth/language")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pwdToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"language":"kn"}
                    """))
            .andExpect(status().isForbidden());
    }
}
