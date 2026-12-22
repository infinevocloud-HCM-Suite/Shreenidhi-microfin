package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests (I1) verifying T-21 Flyway seeds, ADMIN-only grants, menu row, and indexes. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LoanAccountSeedIntegrationTest {

    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired MenuItemRepository menuItemRepository;
    @Autowired MySQLContainer mysqlContainer;

    @Test // I1
    void seedsPermissionsAdminGrantsMenuItemAndDateRangeIndexes() {
        Permission view = permissionRepository.findByCode("loan.account.view").orElseThrow();
        assertThat(view.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(view.getLoanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(view.getSortOrder()).isEqualTo(530);
        assertThat(view.isScopeApplies()).isTrue();

        Permission export = permissionRepository.findByCode("loan.account.export").orElseThrow();
        assertThat(export.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(export.getParentId()).isEqualTo(view.getId());
        assertThat(export.getLoanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(export.getSortOrder()).isEqualTo(531);
        assertThat(export.isScopeApplies()).isFalse();

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        List<RolePermission> grants = rolePermissionRepository.findAll().stream()
            .filter(rp -> rp.getPermissionId().equals(view.getId()) || rp.getPermissionId().equals(export.getId()))
            .toList();
        assertThat(grants).hasSize(2);
        assertThat(grants).allSatisfy(gp -> {
            assertThat(gp.getRoleId()).isEqualTo(admin.getId());
            assertThat(gp.getScope()).isEqualTo(DataScope.ALL);
        });

        MenuItemRow menuRow = menuItemRepository.findAllWithPermissionCode().stream()
            .filter(m -> "loan-accounts".equals(m.getKey()))
            .findFirst().orElseThrow();
        assertThat(menuRow.getPath()).isEqualTo("/app/loans");
        assertThat(menuRow.getSortOrder()).isEqualTo(350);
        assertThat(menuRow.isPhoneBarAllowed()).isFalse();
        assertThat(menuRow.getPermissionCode()).isEqualTo("loan.account.view");

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            List<String> indexes = jdbc.queryForList(
                """
                SELECT DISTINCT index_name
                  FROM information_schema.statistics
                 WHERE table_schema = ? AND table_name = 'loan_account'
                """,
                String.class,
                schema);
            assertThat(indexes).contains("ix_loan_account_branch_disbursed", "ix_loan_account_branch_closed");
        }
    }
}

