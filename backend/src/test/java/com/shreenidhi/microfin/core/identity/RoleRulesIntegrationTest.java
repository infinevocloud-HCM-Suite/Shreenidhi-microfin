package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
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

/** Integration tests for {@link RoleRules} against Testcontainers MySQL (T-05 I13). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RoleRulesIntegrationTest {

    @Autowired RoleRules roleRules;
    @Autowired RoleRepository roleRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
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
        migrateJdbc.update("DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.permission WHERE code LIKE 'test.%'");
    }

    @Test
    void validatesLoanTypeChangesAndUnknownPermissionCodesAgainstRealSchema() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission
                (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by, updated_at, updated_by)
            VALUES ('test.group_only', 'API', NULL, 'Test Group Only', 'GROUP', 9999, 0, NOW(3), 1, NOW(3), 1)
            """
        );

        Role customBoth = new Role();
        customBoth.setCode("TEST_BOTH_MGR");
        customBoth.setName("Test Both Manager");
        customBoth.setLoanType(RoleLoanType.BOTH);
        customBoth.setSystemRole(false);
        customBoth.setActive(true);
        customBoth = roleRepository.save(customBoth);

        Permission homeView = permissionRepository.findAllByCodeIn(Set.of("home.view")).getFirst();
        Permission testGroupOnly = permissionRepository.findAllByCodeIn(Set.of("test.group_only")).getFirst();

        grant(customBoth.getId(), homeView.getId());
        grant(customBoth.getId(), testGroupOnly.getId());

        List<RuleViolation> toBusiness = roleRules.checkLoanTypeChange(customBoth.getId(), RoleLoanType.BUSINESS);
        assertThat(toBusiness).hasSize(1);
        assertThat(toBusiness.getFirst().code()).isEqualTo("PERMISSION_LOAN_TYPE");
        assertThat(toBusiness.getFirst().detail()).contains("test.group_only");

        assertThat(roleRules.checkLoanTypeChange(customBoth.getId(), RoleLoanType.GROUP)).isEmpty();

        Long adminId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_core.roles WHERE code = 'ADMIN'", Long.class);
        List<RuleViolation> adminToGroup = roleRules.checkLoanTypeChange(adminId, RoleLoanType.GROUP);
        assertThat(adminToGroup).hasSize(1);
        assertThat(adminToGroup.getFirst().code()).isEqualTo("SYSTEM_ROLE_LOCKED");

        List<RuleViolation> unknown = roleRules.checkGrants(RoleLoanType.BUSINESS, Set.of("no.such"));
        assertThat(unknown).hasSize(1);
        assertThat(unknown.getFirst().code()).isEqualTo("PERMISSION_UNKNOWN");
        assertThat(unknown.getFirst().detail()).contains("no.such");
    }

    private void grant(Long roleId, Long permissionId) {
        RolePermission rp = new RolePermission();
        rp.setRoleId(roleId);
        rp.setPermissionId(permissionId);
        rp.setScope(DataScope.ALL);
        rolePermissionRepository.save(rp);
    }
}
