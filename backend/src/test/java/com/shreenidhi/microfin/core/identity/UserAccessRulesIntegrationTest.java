package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for {@link UserAccessRules} against Testcontainers MySQL (T-05 I12). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class UserAccessRulesIntegrationTest {

    @Autowired UserAccessRules userAccessRules;
    @Autowired RoleRepository roleRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired MySQLContainer mysqlContainer;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
    }

    @Test
    void validatesRoleAndBranchCompatibilityInDatabase() {
        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.save(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("R1");
        region.setName("North");
        region = regionRepository.save(region);

        Branch grpBranch = saveBranch(region.getId(), "B_GRP", RoleLoanType.GROUP, true);
        Branch inactiveBizBranch = saveBranch(region.getId(), "B_INACT", RoleLoanType.BUSINESS, false);
        Branch bothBranch = saveBranch(region.getId(), "B_BOTH", RoleLoanType.BOTH, true);

        Role bizRole = saveRole("TEST_BIZ", RoleLoanType.BUSINESS);
        Role bothRole = saveRole("TEST_BOTH", RoleLoanType.BOTH);

        List<RuleViolation> mismatch = userAccessRules.check(Set.of(bizRole.getId()), Set.of(grpBranch.getId()));
        assertThat(mismatch).hasSize(1);
        assertThat(mismatch.getFirst().code()).isEqualTo("BRANCH_OUTSIDE_WORKSPACES");

        List<RuleViolation> inactive = userAccessRules.check(
            Set.of(bizRole.getId()), Set.of(inactiveBizBranch.getId()));
        assertThat(inactive).hasSize(1);
        assertThat(inactive.getFirst().code()).isEqualTo("BRANCH_OUTSIDE_WORKSPACES");

        assertThat(userAccessRules.check(Set.of(bizRole.getId()), Set.of(bothBranch.getId()))).isEmpty();
        assertThat(userAccessRules.check(Set.of(bothRole.getId()), Set.of(grpBranch.getId()))).isEmpty();
    }

    private Branch saveBranch(Long regionId, String code, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName("Branch " + code);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.save(b);
    }

    private Role saveRole(String code, RoleLoanType loanType) {
        Role r = new Role();
        r.setCode(code);
        r.setName(code);
        r.setLoanType(loanType);
        r.setActive(true);
        return roleRepository.save(r);
    }
}
