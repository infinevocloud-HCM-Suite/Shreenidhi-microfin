package com.shreenidhi.microfin.core.masters;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.util.LinkedHashMap;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for {@code GET /api/me/branches} against Testcontainers MySQL (T-25 I7–I11).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class MyBranchesIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired SessionGuard sessionGuard;

    private Region region;
    private User staff;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        UserLogin ul = new UserLogin();
        ul.setUsername("branches.u");
        ul.setEmail("branches.u@shreenidhi.local");
        ul.setPhone("9876543211");
        ul.setPasswordHash(passwordEncoder.encode("Tulip2026river"));
        ul.setMustResetPassword(false);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName("Branch");
        u.setLastName("User");
        u.setActive(true);
        staff = userRepository.save(u);
        sessionGuard.evict(staff.getId());

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.save(state);

        region = new Region();
        region.setStateId(state.getId());
        region.setCode("R1");
        region.setName("North");
        region.setActive(true);
        region = regionRepository.save(region);
    }

    @AfterEach
    void tearDown() {
        if (staff != null) {
            sessionGuard.evict(staff.getId());
        }
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.refresh_token");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test
    void i7AllScopeFiltersWorkspaceAndSortsByNameThenCode() throws Exception {
        Branch b2 = saveBranch("B2", "Alpha Both", RoleLoanType.BOTH, true);
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        saveBranch("B3", "Group Only", RoleLoanType.GROUP, true);
        saveBranch("B4", "Inactive Biz", RoleLoanType.BUSINESS, false);

        String allToken = fullToken(
            LoanType.BUSINESS, Set.of(b1.getId()), Map.of(CorePermissions.USER_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.USER_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scope").value("ALL"))
            .andExpect(jsonPath("$.branches[*].id", contains(b2.getId().intValue(), b1.getId().intValue())))
            .andExpect(jsonPath("$.branches[*].name", contains("Alpha Both", "Zulu Business")));
    }

    @Test
    void i8BranchScopeAndNullPermissionReturnAssignedBranches() throws Exception {
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        saveBranch("B2", "Alpha Both", RoleLoanType.BOTH, true);

        String branchToken = fullToken(
            LoanType.BUSINESS, Set.of(b1.getId()), Map.of(CorePermissions.USER_VIEW, DataScope.BRANCH));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.USER_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + branchToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scope").value("BRANCH"))
            .andExpect(jsonPath("$.branches[*].id", contains(b1.getId().intValue())));

        mockMvc.perform(get("/api/me/branches")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + branchToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scope").value("BRANCH"))
            .andExpect(jsonPath("$.branches[*].id", contains(b1.getId().intValue())));
    }

    @Test
    void i8bNonBranchScopedPermissionReturnsAssignedBranchesEvenWhenGrantedAll() throws Exception {
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        saveBranch("B2", "Alpha Both", RoleLoanType.BOTH, true);

        String token = fullToken(
            LoanType.BUSINESS,
            Set.of(b1.getId()),
            Map.of(CorePermissions.ROLE_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/me/branches")
                .param("permission", AccountPermissions.ACCOUNT_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scope").value("BRANCH"))
            .andExpect(jsonPath("$.branches[*].id", contains(b1.getId().intValue())));

        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.ROLE_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scope").value("BRANCH"))
            .andExpect(jsonPath("$.branches[*].id", contains(b1.getId().intValue())));
    }

    @Test
    void i8cOwnScopeWithNoAssignedBranchesReturnsEmptyList() throws Exception {
        saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        String ownToken = fullToken(
            LoanType.BUSINESS, Set.of(), Map.of(CorePermissions.USER_VIEW, DataScope.OWN));

        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.USER_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches").isEmpty());
    }

    @Test
    void i8dBranchUnderInactiveRegionOrStateIsLeftOutOnBothAllAndBranchPaths() throws Exception {
        Branch live = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        Region closed = new Region();
        closed.setStateId(region.getStateId());
        closed.setCode("R2");
        closed.setName("Closed");
        closed.setActive(false);
        closed = regionRepository.save(closed);
        Branch hidden = saveBranch("B2", "Alpha Business", RoleLoanType.BUSINESS, true);
        hidden.setRegionId(closed.getId());
        hidden = branchRepository.save(hidden);

        State closedState = new State();
        closedState.setCode("TN");
        closedState.setName("Closed State");
        closedState.setActive(false);
        closedState = stateRepository.save(closedState);
        Region openRegionInClosedState = new Region();
        openRegionInClosedState.setStateId(closedState.getId());
        openRegionInClosedState.setCode("R3");
        openRegionInClosedState.setName("Open Region");
        openRegionInClosedState.setActive(true);
        openRegionInClosedState = regionRepository.save(openRegionInClosedState);
        Branch hiddenByState = saveBranch("B3", "Beta Business", RoleLoanType.BUSINESS, true);
        hiddenByState.setRegionId(openRegionInClosedState.getId());
        hiddenByState = branchRepository.save(hiddenByState);

        Set<Long> assigned = Set.of(live.getId(), hidden.getId(), hiddenByState.getId());

        String allToken = fullToken(LoanType.BUSINESS, assigned, Map.of(CorePermissions.USER_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.USER_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches[*].id", contains(live.getId().intValue())));

        String branchToken = fullToken(
            LoanType.BUSINESS, assigned, Map.of(CorePermissions.USER_VIEW, DataScope.BRANCH));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.USER_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + branchToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches[*].id", contains(live.getId().intValue())));
    }

    @Test
    void i9MissingRequestedPermissionReturns403Forbidden() throws Exception {
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        String allToken = fullToken(
            LoanType.BUSINESS, Set.of(b1.getId()), Map.of(CorePermissions.USER_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/me/branches")
                .param("permission", CorePermissions.ROLE_VIEW)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void i10InvalidPermissionFormatReturns400ValidationFailed() throws Exception {
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        String allToken = fullToken(
            LoanType.BUSINESS, Set.of(b1.getId()), Map.of(CorePermissions.USER_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/me/branches")
                .param("permission", "Bad Code")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void i11WsStageWithoutAccountBranchesReturns403AndAnonymousReturns401() throws Exception {
        String wsToken = accessTokenCodec.encode(
            TokenStage.WS, staff.getId(), "branches.u", "Branch User", null, null).token();
        mockMvc.perform(get("/api/me/branches")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/me/branches"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private String fullToken(LoanType workspace, Set<Long> branchIds, Map<String, DataScope> extraGrants) {
        Map<String, DataScope> grants = new LinkedHashMap<>(ImplicitGrants.forStage(TokenStage.FULL));
        grants.putAll(extraGrants);
        AccessClaims claims = new AccessClaims(staff.getId(), workspace, branchIds, grants);
        return accessTokenCodec.encode(
            TokenStage.FULL, staff.getId(), "branches.u", "Branch User", claims, null).token();
    }

    private Branch saveBranch(String code, String name, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(region.getId());
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.save(b);
    }
}
