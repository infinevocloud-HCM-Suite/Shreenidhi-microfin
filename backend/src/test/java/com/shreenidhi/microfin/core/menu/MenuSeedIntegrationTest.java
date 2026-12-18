package com.shreenidhi.microfin.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemKind;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verifies {@code sn_core.menu_item} structural invariants across all Flyway migrations and the
 * {@code account.menu.view} seed (T-06 I1, I2). Stays green as later tickets add menu rows.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class MenuSeedIntegrationTest {

    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9-]{1,59}$");

    @Autowired
    MenuItemRepository menuItemRepository;

    @Autowired
    PermissionRepository permissionRepository;

    @Autowired
    RoleRepository roleRepository;

    @Autowired
    RolePermissionRepository rolePermissionRepository;

    @Test // I1, I2
    void seededMenuRowsAndAccountMenuPermissionSatisfyInvariants() {
        List<MenuItemRow> rows = menuItemRepository.findAllWithPermissionCode();
        assertThat(rows).extracting(MenuItemRow::getKey)
            .contains("home", "admin", "settings", "users", "roles", "loan-settings", "customers");

        Map<Long, MenuItemRow> byId = rows.stream()
            .collect(Collectors.toMap(MenuItemRow::getId, r -> r));
        Set<Long> parentGroupIds = rows.stream()
            .map(MenuItemRow::getParentId)
            .filter(id -> id != null)
            .collect(Collectors.toSet());

        Map<String, List<RoleLoanType>> loanTypesByPath = new HashMap<>();

        for (MenuItemRow row : rows) {
            assertThat(row.getKey()).matches(KEY_PATTERN);
            assertThat(row.getLabelKey()).isEqualTo("menu." + row.getKey());

            if (row.getKind() == MenuItemKind.ITEM) {
                assertThat(row.getPermissionCode())
                    .as("ITEM %s must link a permission", row.getKey())
                    .isNotNull();
                assertThat(row.getPermissionKind())
                    .as("ITEM %s permission must be SCREEN or MENU", row.getKey())
                    .isIn(PermissionKind.SCREEN, PermissionKind.MENU);
                assertThat(row.getPath())
                    .as("ITEM %s path must start with /app/", row.getKey())
                    .startsWith("/app/");
                if (row.getParentId() != null) {
                    MenuItemRow parent = byId.get(row.getParentId());
                    assertThat(parent).isNotNull();
                    assertThat(parent.getKind()).isEqualTo(MenuItemKind.GROUP);
                }
                loanTypesByPath
                    .computeIfAbsent(row.getPath(), ignored -> new java.util.ArrayList<>())
                    .add(row.getLoanType());
            } else {
                assertThat(row.getPermissionCode()).isNull();
                assertThat(row.getPath()).isNull();
                assertThat(row.getParentId()).isNull();
                assertThat(parentGroupIds)
                    .as("GROUP %s must have at least one child", row.getKey())
                    .contains(row.getId());
            }
        }

        for (Map.Entry<String, List<RoleLoanType>> entry : loanTypesByPath.entrySet()) {
            List<RoleLoanType> types = entry.getValue();
            if (types.contains(RoleLoanType.BOTH)) {
                assertThat(types)
                    .as("BOTH row at path %s must not share path with another row", entry.getKey())
                    .hasSize(1);
            }
        }

        Permission accountMenuView = permissionRepository.findByCode(AccountPermissions.ACCOUNT_MENU_VIEW)
            .orElseThrow();
        Permission accountView = permissionRepository.findByCode(AccountPermissions.ACCOUNT_VIEW)
            .orElseThrow();
        assertThat(accountMenuView.getParentId()).isEqualTo(accountView.getId());
        assertThat(accountMenuView.getKind()).isEqualTo(PermissionKind.API);

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        List<RolePermission> adminGrants = rolePermissionRepository.findByRoleId(admin.getId());
        assertThat(adminGrants)
            .filteredOn(rp -> accountMenuView.getId().equals(rp.getPermissionId()))
            .singleElement()
            .satisfies(rp -> assertThat(rp.getScope()).isEqualTo(DataScope.ALL));
    }
}
