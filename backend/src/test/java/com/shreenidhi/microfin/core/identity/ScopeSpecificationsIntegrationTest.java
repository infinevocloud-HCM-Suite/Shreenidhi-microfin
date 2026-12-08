package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for {@link ScopeSpecifications} executing against {@code sn_core.branch} (I10). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ScopeSpecificationsIntegrationTest {

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    StateRepository stateRepository;

    @Autowired
    RegionRepository regionRepository;

    @Autowired
    BranchRepository branchRepository;

    @BeforeEach
    void setUp() {
        cleanBranches();
        JobActor.set(SystemUser.ID);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanBranches();
    }

    private void cleanBranches() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test
    void appliesAllBranchEmptyBranchAndOwnPredicates() {
        State state = new State();
        state.setCode("MH");
        state.setName("Maharashtra");
        state = stateRepository.save(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("PUN");
        region.setName("Pune");
        region = regionRepository.save(region);

        Branch b1 = saveBranch(region.getId(), "T001");
        Branch b2 = saveBranch(region.getId(), "B002");
        Branch b3 = saveBranch(region.getId(), "T003");

        assertThat(branchRepository.findAll(
            ScopeSpecifications.of(new ScopeFilter("branch.view", DataScope.ALL, 7L, Set.of()), "id", null)))
            .hasSize(3);

        assertThat(branchRepository.findAll(
            ScopeSpecifications.of(
                new ScopeFilter("branch.view", DataScope.BRANCH, 7L, Set.of(b1.getId())), "id", null)))
            .extracting(Branch::getCode)
            .containsExactly("T001");

        assertThat(branchRepository.findAll(
            ScopeSpecifications.of(new ScopeFilter("branch.view", DataScope.BRANCH, 7L, Set.of()), "id", null)))
            .isEmpty();

        Specification<Branch> ownMatchesT = (root, query, cb) -> cb.like(root.get("code"), "T%");
        assertThat(branchRepository.findAll(
            ScopeSpecifications.of(
                new ScopeFilter("branch.view", DataScope.OWN, 7L, Set.of(b1.getId(), b2.getId())),
                "id",
                f -> ownMatchesT)))
            .extracting(Branch::getCode)
            .containsExactly("T001");
    }

    private Branch saveBranch(Long regionId, String code) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName("Branch " + code);
        b.setLoanType(RoleLoanType.BOTH);
        b.setActive(true);
        return branchRepository.save(b);
    }
}

