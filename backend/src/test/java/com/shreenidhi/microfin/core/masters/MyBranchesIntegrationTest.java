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
import com.shreenidhi.microfin.common.security.token.TokenStage;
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
    @Autowired AccessTokenCodec accessTokenCodec;

    private Region region;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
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
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test
    void enforcesScopesWorkspaceFilteringSortingFormatAndPermissions() throws Exception {
        Branch b2 = saveBranch("B2", "Alpha Both", RoleLoanType.BOTH, true);
        Branch b1 = saveBranch("B1", "Zulu Business", RoleLoanType.BUSINESS, true);
        saveBranch("B3", "Group Only", RoleLoanType.GROUP, true);
        saveBranch("B4", "Inactive Biz", RoleLoanType.BUSINESS, false);

        // I7: t.list scope ALL in BUSINESS workspace -> [Alpha Both, Zulu Business] sorted by name
        String allToken = fullToken(LoanType.BUSINESS, Set.of(b1.getId()), Map.of("t.list", DataScope.ALL));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", "t.list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].id", contains(b2.getId().intValue(), b1.getId().intValue())))
            .andExpect(jsonPath("$[*].name", contains("Alpha Both", "Zulu Business")));

        // I8: t.list scope BRANCH -> [Zulu Business] only; null permission -> assigned branches
        String branchToken = fullToken(LoanType.BUSINESS, Set.of(b1.getId()), Map.of("t.list", DataScope.BRANCH));
        mockMvc.perform(get("/api/me/branches")
                .param("permission", "t.list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + branchToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].id", contains(b1.getId().intValue())));

        mockMvc.perform(get("/api/me/branches")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + branchToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].id", contains(b1.getId().intValue())));

        // I9: missing requested permission -> 403 FORBIDDEN
        mockMvc.perform(get("/api/me/branches")
                .param("permission", "t.other")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // I10: bad permission code format -> 400 VALIDATION_FAILED
        mockMvc.perform(get("/api/me/branches")
                .param("permission", "Bad Code")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + allToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // I11: stage WS lacks account.branches -> 403 FORBIDDEN; no token -> 401 UNAUTHENTICATED
        String wsToken = accessTokenCodec.encode(TokenStage.WS, 1L, "admin", "Admin", null, null).token();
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
        AccessClaims claims = new AccessClaims(1L, workspace, branchIds, grants);
        return accessTokenCodec.encode(TokenStage.FULL, 1L, "admin", "Admin", claims, null).token();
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
