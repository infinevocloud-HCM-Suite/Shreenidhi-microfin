package com.shreenidhi.microfin.core.masters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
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
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.auth.ClientKind;
import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.auth.SessionStore;
import com.shreenidhi.microfin.core.identity.AfterCommitRevoker;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.GrantResolver;
import com.shreenidhi.microfin.core.identity.Grants;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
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
import com.shreenidhi.microfin.core.masters.api.BranchListQuery;
import com.shreenidhi.microfin.core.masters.api.BranchView;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequence;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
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
 * Integration tests for geographic location masters, security, narrowing guards,
 * session revocation, and module stats (T-23 I1–I20).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LocationsIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired MenuItemRepository menuItemRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired NumberSequenceRepository numberSequenceRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired AuditLogService auditLogService;
    @Autowired AfterCommitRevoker afterCommitRevoker;
    @Autowired SessionStore sessionStore;
    @Autowired GrantResolver grantResolver;
    @Autowired PasswordEncoder passwordEncoder;

    private Role adminRole;
    private Role groupRole;
    private Role bizRole;
    private User adminUser;
    private Authentication adminAuth;

    @BeforeEach
    void setUp() {
        TestBranchChangeGuard.ENABLED.set(false);
        TestBranchChangeGuard.RETURN_NULL.set(false);
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        groupRole = saveRole("GRP_STAFF", "Group Staff", RoleLoanType.GROUP);
        bizRole = saveRole("BIZ_STAFF", "Business Staff", RoleLoanType.BUSINESS);

        adminUser = saveStaffUser("loc.admin", "Test", "Admin", List.of(adminRole.getId()), List.of());
        adminAuth = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            LocationPermissions.LOCATION_VIEW, DataScope.ALL,
            LocationPermissions.LOCATION_EDIT, DataScope.ALL,
            LocationPermissions.LOCATION_READ, DataScope.ALL));
    }

    @AfterEach
    void tearDown() {
        TestBranchChangeGuard.ENABLED.set(false);
        TestBranchChangeGuard.RETURN_NULL.set(false);
        JobActor.clear();
        cleanFixtures();
    }

    @Test // I1
    void v13MigrationSeedsPermissionsAdminGrantsAndLocationsMenu() {
        List<String> codes = permissionRepository.findAll().stream().map(Permission::getCode).toList();
        assertThat(codes).contains(
            LocationPermissions.LOCATION_VIEW,
            LocationPermissions.LOCATION_EDIT,
            LocationPermissions.LOCATION_READ);

        Map<Long, RolePermission> adminGrants = rolePermissionRepository.findByRoleId(adminRole.getId()).stream()
            .collect(java.util.stream.Collectors.toMap(RolePermission::getPermissionId, rp -> rp));
        for (String code : List.of(
            LocationPermissions.LOCATION_VIEW,
            LocationPermissions.LOCATION_EDIT,
            LocationPermissions.LOCATION_READ)) {
            Permission perm = permissionRepository.findByCode(code).orElseThrow();
            RolePermission grant = adminGrants.get(perm.getId());
            assertThat(grant).isNotNull();
            assertThat(grant.getScope()).isEqualTo(DataScope.ALL);
        }

        List<MenuItemRow> menuRows = menuItemRepository.findAllWithPermissionCode();
        MenuItemRow adminGroup = menuRows.stream().filter(r -> "admin".equals(r.getKey())).findFirst().orElseThrow();
        MenuItemRow locations = menuRows.stream().filter(r -> "locations".equals(r.getKey())).findFirst().orElseThrow();
        assertThat(locations.getParentId()).isEqualTo(adminGroup.getId());
        assertThat(locations.getPath()).isEqualTo("/app/locations");
        assertThat(locations.getPermissionCode()).isEqualTo(LocationPermissions.LOCATION_VIEW);
        assertThat(locations.isPhoneBarAllowed()).isFalse();
    }

    @Test // I2, I3
    void stateCreateUpdateEnforceUniquenessImmutableCodeAndAudit() throws Exception {
        MvcResult createdRes = mockMvc.perform(post("/api/states")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":" ts1 ","name":"  Test   State North "}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("TS1"))
            .andExpect(jsonPath("$.name").value("Test State North"))
            .andExpect(jsonPath("$.active").value(true))
            .andExpect(jsonPath("$.activeRegions").value(0))
            .andReturn();

        long stateId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asLong();

        // Duplicate code
        mockMvc.perform(post("/api/states")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"ts1","name":"Another State"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STATE_CODE_TAKEN"));

        // Duplicate name (case-insensitive via collation)
        mockMvc.perform(post("/api/states")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"TS2","name":"test state north"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STATE_NAME_TAKEN"));

        // I3: PUT with code field ignored, name updated
        mockMvc.perform(put("/api/states/{id}", stateId)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"HACK","name":"Test State Updated"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("TS1"))
            .andExpect(jsonPath("$.name").value("Test State Updated"));

        List<AuditLog> logs = auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_core", "state", stateId);
        assertThat(logs).hasSize(2);
        assertThat(logs.get(0).getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(logs.get(0).getUserId()).isEqualTo(adminUser.getId());
        assertThat(logs.get(1).getAction()).isEqualTo(AuditAction.UPDATE);
        JsonNode before = objectMapper.readTree(logs.get(1).getBeforeJson());
        JsonNode after = objectMapper.readTree(logs.get(1).getAfterJson());
        assertThat(before.size()).isEqualTo(1);
        assertThat(before.get("name").asString()).isEqualTo("Test State North");
        assertThat(after.size()).isEqualTo(1);
        assertThat(after.get("name").asString()).isEqualTo("Test State Updated");
    }

    @Test // I4, I5, I6
    void regionParentChecksNameScopeAndDeactivateLifecycle() throws Exception {
        State stateA = saveState("TS1", "Test State A", true);
        State stateB = saveState("TS2", "Test State B", true);
        State inactiveState = saveState("TS3", "Test State Inactive", false);

        // I4: inactive parent -> 400 PARENT_INACTIVE; unknown parent -> 404
        mockMvc.perform(post("/api/regions")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"RG99","name":"Bad Region","stateId":%d}
                    """.formatted(inactiveState.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PARENT_INACTIVE"));

        mockMvc.perform(post("/api/regions")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"RG98","name":"Missing State","stateId":999999}
                    """))
            .andExpect(status().isNotFound());

        // I5: same region name allowed in different states, rejected in same state
        MvcResult regARes = mockMvc.perform(post("/api/regions")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"rg01","name":"Central","stateId":%d}
                    """.formatted(stateA.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("RG01"))
            .andReturn();
        long regAId = objectMapper.readTree(regARes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/regions")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"RG02","name":"Central","stateId":%d}
                    """.formatted(stateB.getId())))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/regions")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"RG03","name":"central","stateId":%d}
                    """.formatted(stateA.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REGION_NAME_TAKEN"));

        // I6: cannot deactivate state with active region; deactivate region first, then state; cannot reactivate region under inactive state
        mockMvc.perform(post("/api/states/{id}/deactivate", stateA.getId()).with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("HAS_ACTIVE_CHILDREN"));

        mockMvc.perform(post("/api/regions/{id}/deactivate", regAId).with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/states/{id}/deactivate", stateA.getId()).with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/regions/{id}/activate", regAId).with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PARENT_INACTIVE"));
    }

    @Test // I7, I8
    void branchCreateValidationUniquenessAndMoveBetweenRegions() throws Exception {
        State state = saveState("TS1", "Test State North", true);
        Region reg1 = saveRegion(state.getId(), "RG01", "Central", true);
        Region reg2 = saveRegion(state.getId(), "RG02", "South", true);
        Region inactiveReg = saveRegion(state.getId(), "RG03", "Closed", false);

        // I7: valid create
        MvcResult created = mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":" b901 ","name":"Lakeview","regionId":%d,"branchType":"BOTH",
                     "address":"12 Market Road","phone":"90000 00014","receiptPrefix":" lkv "}
                    """.formatted(reg1.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("B901"))
            .andExpect(jsonPath("$.receiptPrefix").value("LKV"))
            .andExpect(jsonPath("$.phone").value("9000000014"))
            .andReturn();
        long branchId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Duplicate code -> 409 BRANCH_CODE_TAKEN
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B901","name":"Other","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(reg1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("BRANCH_CODE_TAKEN"));

        // Duplicate name + same region + same type -> 409 BRANCH_NAME_TAKEN
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B902","name":"lakeview","regionId":%d,"branchType":"BOTH"}
                    """.formatted(reg1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("BRANCH_NAME_TAKEN"));

        // Same name + other type + empty prefix -> 201
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B903","name":"Lakeview","regionId":%d,"branchType":"GROUP","receiptPrefix":""}
                    """.formatted(reg1.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.receiptPrefix").value(nullValue()));

        // Duplicate receipt prefix -> 409 RECEIPT_PREFIX_TAKEN
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B904","name":"Hilltop","regionId":%d,"branchType":"BUSINESS","receiptPrefix":"lkv"}
                    """.formatted(reg1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("RECEIPT_PREFIX_TAKEN"));

        // Second NULL prefix allowed -> 201
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B905","name":"Valley","regionId":%d,"branchType":"BUSINESS","receiptPrefix":null}
                    """.formatted(reg1.getId())))
            .andExpect(status().isCreated());

        // Invalid code B/14 -> 400 field code
        mockMvc.perform(post("/api/branches")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code":"B/14","name":"Invalid","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(reg1.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("code"));

        // I8: move branch to another active region -> 200 + audit regionId before/after; move to inactive region -> 400
        mockMvc.perform(put("/api/branches/{id}", branchId)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Lakeview","regionId":%d,"branchType":"BOTH",
                     "address":"12 Market Road","phone":"9000000014","receiptPrefix":"LKV"}
                    """.formatted(reg2.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.regionId").value(reg2.getId()));

        List<AuditLog> branchAudits = auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_core", "branch", branchId);
        assertThat(branchAudits).hasSize(2);
        assertThat(objectMapper.readTree(branchAudits.get(1).getBeforeJson()).get("regionId").asLong())
            .isEqualTo(reg1.getId());
        assertThat(objectMapper.readTree(branchAudits.get(1).getAfterJson()).get("regionId").asLong())
            .isEqualTo(reg2.getId());

        mockMvc.perform(put("/api/branches/{id}", branchId)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Lakeview","regionId":%d,"branchType":"BOTH"}
                    """.formatted(inactiveReg.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PARENT_INACTIVE"));
    }

    @Test // I9, I10, I11
    void branchTypeNarrowingAndGuardsAreEnforced() throws Exception {
        State state = saveState("TS1", "Test State", true);
        Region region = saveRegion(state.getId(), "RG01", "Central", true);

        // I9: BOTH branch with GROUP number_sequence cannot narrow to BUSINESS
        Branch numBranch = saveBranch(region.getId(), "B910", "Numbered", RoleLoanType.BOTH, true);
        NumberSequence seq = new NumberSequence();
        seq.setKind(NumberKind.LOAN);
        seq.setLoanType(LoanType.GROUP);
        seq.setBranchId(numBranch.getId());
        seq.setFyCode("25-26");
        seq.setNextValue(1L);
        numberSequenceRepository.save(seq);

        mockMvc.perform(put("/api/branches/{id}", numBranch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Numbered","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(region.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].field").value("branchType"))
            .andExpect(jsonPath("$.errors[0].code").value("BRANCH_TYPE_IN_USE"));

        // I10: BOTH branch linked to active user with GROUP-only role cannot narrow to BUSINESS until user inactive
        Branch userBranch = saveBranch(region.getId(), "B911", "UserLinked", RoleLoanType.BOTH, true);
        User grpOnly = saveStaffUser("grp.only", "Grp", "User", List.of(groupRole.getId()), List.of(userBranch.getId()));

        mockMvc.perform(put("/api/branches/{id}", userBranch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"UserLinked","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(region.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("branchType"))
            .andExpect(jsonPath("$.errors[0].code").value("BRANCH_TYPE_USERS"));

        grpOnly.setActive(false);
        userRepository.saveAndFlush(grpOnly);

        mockMvc.perform(put("/api/branches/{id}", userBranch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"UserLinked","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(region.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branchType").value("BUSINESS"));

        // I11: BranchChangeGuard blocks type removal & deactivate, but widening BUSINESS -> BOTH succeeds
        TestBranchChangeGuard.ENABLED.set(true);
        mockMvc.perform(put("/api/branches/{id}", userBranch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"UserLinked","regionId":%d,"branchType":"BOTH"}
                    """.formatted(region.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branchType").value("BOTH"));

        mockMvc.perform(put("/api/branches/{id}", userBranch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"UserLinked","regionId":%d,"branchType":"GROUP"}
                    """.formatted(region.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("OPEN_LOANS_EXIST"));

        mockMvc.perform(post("/api/branches/{id}/deactivate", userBranch.getId())
                .with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("OPEN_LOANS_EXIST"));
    }

    @Test // I11 (review): a guard answering null counts as no violations, not a 500
    void guardReturningNullIsTreatedAsNoViolations() throws Exception {
        State state = saveState("TS1", "Test State", true);
        Region region = saveRegion(state.getId(), "RG01", "Central", true);
        Branch branch = saveBranch(region.getId(), "B915", "NullGuard", RoleLoanType.BOTH, true);
        TestBranchChangeGuard.RETURN_NULL.set(true);

        mockMvc.perform(put("/api/branches/{id}", branch.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"NullGuard","regionId":%d,"branchType":"BUSINESS"}
                    """.formatted(region.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branchType").value("BUSINESS"));

        mockMvc.perform(post("/api/branches/{id}/deactivate", branch.getId())
                .with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));
    }

    @Test // I12
    void deactivatingBranchRevokesLinkedUserTokensAndDropsBranchFromGrants() throws Exception {
        State state = saveState("TS1", "Test State", true);
        Region region = saveRegion(state.getId(), "RG01", "Central", true);
        Branch branch = saveBranch(region.getId(), "B912", "RevokeBranch", RoleLoanType.BOTH, true);

        User u1 = saveStaffUser("staff.one", "Staff", "One", List.of(bizRole.getId()), List.of(branch.getId()));
        User u2 = saveStaffUser("staff.two", "Staff", "Two", List.of(bizRole.getId()), List.of(branch.getId()));

        sessionStore.start(u1.getLoginId(), ClientKind.WEB, LoanType.BUSINESS, "Chrome", "127.0.0.1");
        sessionStore.start(u2.getLoginId(), ClientKind.APP, LoanType.BUSINESS, "Android", "127.0.0.1");

        mockMvc.perform(post("/api/branches/{id}/deactivate", branch.getId())
                .with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        List<RefreshToken> tokens = refreshTokenRepository.findAll();
        assertThat(tokens).hasSize(2);
        assertThat(tokens).allSatisfy(rt -> {
            assertThat(rt.getRevokedAt()).isNotNull();
            assertThat(rt.getRevokeReason()).isEqualTo(RevokeReason.ACCESS_CHANGED);
        });

        Grants g1 = grantResolver.resolve(u1.getId(), LoanType.BUSINESS);
        Grants g2 = grantResolver.resolve(u2.getId(), LoanType.BUSINESS);
        assertThat(g1.branchIds()).doesNotContain(branch.getId());
        assertThat(g2.branchIds()).doesNotContain(branch.getId());
    }

    @Test // I13, I14, I20 (0-bean case)
    void branchListFiltersSqlCountAndQueryParamValidation() throws Exception {
        State s1 = saveState("TS1", "Alpha State", true);
        State s2 = saveState("TS2", "Beta State", true);
        Region r1 = saveRegion(s1.getId(), "RG01", "Central", true);
        Region r2 = saveRegion(s2.getId(), "RG02", "West", true);

        Branch match = saveBranch(r1.getId(), "B920", "Lakeview Group", RoleLoanType.GROUP, true);
        saveBranch(r1.getId(), "B921", "Lakeview Biz", RoleLoanType.BUSINESS, true);
        saveBranch(r1.getId(), "B922", "Lakeview Closed", RoleLoanType.GROUP, false);
        saveBranch(r2.getId(), "B923", "Lakeview OtherState", RoleLoanType.GROUP, true);

        saveStaffUser("active.agent", "Active", "Agent", List.of(groupRole.getId()), List.of(match.getId()));
        User inactive = saveStaffUser("inactive.agent", "Old", "Agent", List.of(groupRole.getId()), List.of(match.getId()));
        inactive.setActive(false);
        userRepository.saveAndFlush(inactive);

        Authentication viewOnly = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            LocationPermissions.LOCATION_VIEW, DataScope.ALL));

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            mockMvc.perform(get("/api/branches")
                    .param("stateId", String.valueOf(s1.getId()))
                    .param("regionId", String.valueOf(r1.getId()))
                    .param("branchType", "GROUP")
                    .param("active", "true")
                    .param("q", "lake")
                    .with(authentication(viewOnly)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].code").value("B920"))
                .andExpect(jsonPath("$.content[0].activeUsers").value(1))
                .andExpect(jsonPath("$.content[0].openLoans").value(nullValue()));

            assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(3L);
        } finally {
            stats.setStatisticsEnabled(false);
        }

        // I14: bad page size & q > 60 chars
        mockMvc.perform(get("/api/states").param("size", "5").with(authentication(viewOnly)))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/states").param("size", "101").with(authentication(viewOnly)))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/states").param("q", "x".repeat(61)).with(authentication(viewOnly)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("q"));
    }

    @Test // I15, I18
    void locationOptionsFiltersByActiveParentsAndWorkspace() throws Exception {
        State activeState = saveState("TS1", "Active State", true);
        State inactiveState = saveState("TS2", "Inactive State", false);
        Region activeReg = saveRegion(activeState.getId(), "RG01", "Active Region", true);
        Region inactiveReg = saveRegion(activeState.getId(), "RG02", "Inactive Region", false);
        Region regUnderInactiveState = saveRegion(inactiveState.getId(), "RG03", "Under Inactive", true);

        saveBranch(activeReg.getId(), "B930", "Biz Branch", RoleLoanType.BUSINESS, true);
        saveBranch(activeReg.getId(), "B931", "Both Branch", RoleLoanType.BOTH, true);
        saveBranch(activeReg.getId(), "B932", "Group Branch", RoleLoanType.GROUP, true);
        saveBranch(activeReg.getId(), "B933", "Closed Biz", RoleLoanType.BUSINESS, false);
        saveBranch(inactiveReg.getId(), "B934", "Under Inactive Reg", RoleLoanType.BUSINESS, true);
        saveBranch(regUnderInactiveState.getId(), "B935", "Under Inactive State", RoleLoanType.BUSINESS, true);

        Authentication readOnly = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            LocationPermissions.LOCATION_READ, DataScope.ALL));

        mockMvc.perform(get("/api/locations/options").with(authentication(readOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.states[*].code", containsInAnyOrder("TS1")))
            .andExpect(jsonPath("$.regions[*].code", containsInAnyOrder("RG01")))
            .andExpect(jsonPath("$.branches[*].code", containsInAnyOrder("B930", "B931")));

        // I18: location.view alone can also read options
        Authentication viewOnly = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            LocationPermissions.LOCATION_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/locations/options").with(authentication(viewOnly)))
            .andExpect(status().isOk());
    }

    @Test // I16, I17
    void unauthenticatedGets401AndMissingPermissionsGet403() throws Exception {
        Authentication noLocationPerm = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            CorePermissions.HOME_VIEW, DataScope.ALL));
        Authentication viewOnly = authFor(adminUser.getId(), LoanType.BUSINESS, Map.of(
            LocationPermissions.LOCATION_VIEW, DataScope.ALL));

        for (String getPath : List.of(
            "/api/states", "/api/states/1",
            "/api/regions", "/api/regions/1",
            "/api/branches", "/api/branches/1",
            "/api/locations/options")) {
            mockMvc.perform(get(getPath)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(getPath).with(authentication(noLocationPerm)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        for (String postPath : List.of(
            "/api/states", "/api/states/1/deactivate", "/api/states/1/activate",
            "/api/regions", "/api/regions/1/deactivate", "/api/regions/1/activate",
            "/api/branches", "/api/branches/1/deactivate", "/api/branches/1/activate")) {
            mockMvc.perform(post(postPath).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
            mockMvc.perform(post(postPath).with(authentication(viewOnly))
                    .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        for (String putPath : List.of("/api/states/1", "/api/regions/1", "/api/branches/1")) {
            mockMvc.perform(put(putPath).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
            mockMvc.perform(put(putPath).with(authentication(viewOnly))
                    .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    @Test // I20 (two contributors + throwing contributor with WARN log)
    void branchStatsContributorsSumAndIsolateFailures() {
        State state = saveState("TS1", "Test State", true);
        Region region = saveRegion(state.getId(), "RG01", "Central", true);
        Branch b1 = saveBranch(region.getId(), "B940", "One", RoleLoanType.BOTH, true);
        Branch b2 = saveBranch(region.getId(), "B941", "Two", RoleLoanType.BOTH, true);

        BranchStatsContributor c1 = ids -> Map.of(b1.getId(), 3L);
        BranchStatsContributor c2 = ids -> Map.of(b1.getId(), 2L);
        BranchService withTwo = new BranchService(
            branchRepository, regionRepository, userBranchRepository, numberSequenceRepository,
            auditLogService, afterCommitRevoker, List.of(), List.of(c1, c2));

        Page<BranchView> sumPage = withTwo.page(new BranchListQuery(null, null, null, null, null, 0, 20));
        Map<Long, Long> byBranch = sumPage.getContent().stream()
            .collect(java.util.stream.Collectors.toMap(BranchView::id, BranchView::openLoans));
        assertThat(byBranch).containsEntry(b1.getId(), 5L).containsEntry(b2.getId(), 0L);

        Logger logger = (Logger) LoggerFactory.getLogger(BranchService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            BranchStatsContributor broken = ids -> {
                throw new IllegalStateException("module unavailable");
            };
            BranchService withBroken = new BranchService(
                branchRepository, regionRepository, userBranchRepository, numberSequenceRepository,
                auditLogService, afterCommitRevoker, List.of(), List.of(broken, c2));

            Page<BranchView> partialPage = withBroken.page(new BranchListQuery(null, null, null, null, null, 0, 20));
            Map<Long, Long> partial = partialPage.getContent().stream()
                .collect(java.util.stream.Collectors.toMap(BranchView::id, BranchView::openLoans));
            assertThat(partial).containsEntry(b1.getId(), 2L).containsEntry(b2.getId(), 0L);
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                && e.getFormattedMessage().contains("BranchStatsContributor"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private void cleanFixtures() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "DELETE FROM sn_core.audit_log WHERE user_id <> 1 OR table_name IN ('state', 'region', 'branch', 'roles', 'users')");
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

    private Role saveRole(String code, String name, RoleLoanType loanType) {
        Role r = new Role();
        r.setCode(code);
        r.setName(name);
        r.setLoanType(loanType);
        r.setSystemRole(false);
        r.setSingleBranch(false);
        r.setActive(true);
        return roleRepository.saveAndFlush(r);
    }

    private State saveState(String code, String name, boolean active) {
        State s = new State();
        s.setCode(code);
        s.setName(name);
        s.setActive(active);
        return stateRepository.saveAndFlush(s);
    }

    private Region saveRegion(Long stateId, String code, String name, boolean active) {
        Region r = new Region();
        r.setStateId(stateId);
        r.setCode(code);
        r.setName(name);
        r.setActive(active);
        return regionRepository.saveAndFlush(r);
    }

    private Branch saveBranch(Long regionId, String code, String name, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.saveAndFlush(b);
    }

    private User saveStaffUser(
        String username,
        String firstName,
        String lastName,
        List<Long> roleIds,
        List<Long> branchIds
    ) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash(passwordEncoder.encode("TempPass123!"));
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        for (Long roleId : roleIds) {
            UserRole ur = new UserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(roleId);
            userRoleRepository.save(ur);
        }
        for (int i = 0; i < branchIds.size(); i++) {
            UserBranch ub = new UserBranch();
            ub.setUserId(user.getId());
            ub.setBranchId(branchIds.get(i));
            ub.setPrimaryBranch(i == 0);
            userBranchRepository.save(ub);
        }
        return user;
    }

    private static Authentication authFor(Long userId, LoanType workspace, Map<String, DataScope> grants) {
        return AccessAuthentications.from(
            new AccessClaims(userId, workspace, Set.of(), grants),
            "test-user",
            "Test User");
    }
}
