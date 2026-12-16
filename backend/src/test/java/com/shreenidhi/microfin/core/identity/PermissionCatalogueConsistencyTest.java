package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner.PermissionSpec;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Verifies V3 seeds, ADMIN grants, CHECK constraints (I1), and code-vs-DB catalogue consistency (I2). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PermissionCatalogueConsistencyTest {

    /** Capability codes ADMIN deliberately does not hold (an admin is not a field agent): T-36 spec section 5. */
    private static final java.util.Set<String> ADMIN_EXCLUDED = java.util.Set.of("agent_assignment.hold");

    @Autowired
    PermissionRepository permissionRepository;

    @Autowired
    RoleRepository roleRepository;

    @Autowired
    RolePermissionRepository rolePermissionRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearActor() {
        JobActor.clear();
    }

    @Test
    void adminRoleExistsHasAllPermissionsAndCheckConstraintsRejectInvalidValues() {
        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        assertThat(admin.getLoanType().name()).isEqualTo("BOTH");
        assertThat(admin.isSystemRole()).isTrue();
        assertThat(admin.isActive()).isTrue();

        List<Permission> allPermissions = permissionRepository.findAll();
        assertThat(allPermissions).isNotEmpty();

        Map<Long, RolePermission> adminGrants = rolePermissionRepository.findByRoleId(admin.getId()).stream()
            .collect(Collectors.toMap(RolePermission::getPermissionId, Function.identity()));
        for (Permission permission : allPermissions) {
            if (ADMIN_EXCLUDED.contains(permission.getCode())) {
                assertThat(adminGrants).as("ADMIN must not hold %s", permission.getCode())
                    .doesNotContainKey(permission.getId());
                continue;
            }
            RolePermission grant = adminGrants.get(permission.getId());
            assertThat(grant)
                .as("ADMIN must hold permission %s", permission.getCode())
                .isNotNull();
            assertThat(grant.getScope()).isEqualTo(DataScope.ALL);
        }

        assertThatThrownBy(() -> jdbcTemplate.update(
            """
            INSERT INTO sn_core.permission (code, kind, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('bad.kind', 'X', 'Bad', 'BOTH', 999, 0, NOW(3), ?)
            """,
            SystemUser.ID))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_permission_kind");

        Long firstPermId = allPermissions.getFirst().getId();
        assertThatThrownBy(() -> jdbcTemplate.update(
            """
            INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
            VALUES (?, ?, 'NONE', NOW(3), ?)
            """,
            admin.getId(), firstPermId, SystemUser.ID))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_role_permission_scope");
    }

    @Test
    void codeCatalogueMatchesDatabaseRowsExactly() {
        List<PermissionSpec> codeSpecs = PermissionCatalogueScanner.scanMainPackage("com.shreenidhi.microfin");
        List<Permission> dbRows = permissionRepository.findAllByOrderBySortOrderAscCodeAsc();

        Map<Long, String> codeById = dbRows.stream()
            .collect(Collectors.toMap(Permission::getId, Permission::getCode));

        Map<String, PermissionSpec> codeMap = codeSpecs.stream()
            .collect(Collectors.toMap(PermissionSpec::code, Function.identity()));
        Map<String, Permission> dbMap = dbRows.stream()
            .collect(Collectors.toMap(Permission::getCode, Function.identity()));

        List<String> diffs = new ArrayList<>();
        for (PermissionSpec spec : codeSpecs) {
            Permission db = dbMap.get(spec.code());
            if (db == null) {
                diffs.add("Missing in DB: " + spec.code());
                continue;
            }
            if (db.getKind() != spec.kind()) {
                diffs.add(spec.code() + " kind: code=" + spec.kind() + " db=" + db.getKind());
            }
            String dbParent = db.getParentId() == null ? "" : codeById.getOrDefault(db.getParentId(), "<unknown>");
            if (!dbParent.equals(spec.parent())) {
                diffs.add(spec.code() + " parent: code='" + spec.parent() + "' db='" + dbParent + "'");
            }
            if (!db.getLabel().equals(spec.label())) {
                diffs.add(spec.code() + " label: code='" + spec.label() + "' db='" + db.getLabel() + "'");
            }
            if (db.getLoanType() != spec.loanType()) {
                diffs.add(spec.code() + " loanType: code=" + spec.loanType() + " db=" + db.getLoanType());
            }
            if (db.getSortOrder() != spec.sortOrder()) {
                diffs.add(spec.code() + " sortOrder: code=" + spec.sortOrder() + " db=" + db.getSortOrder());
            }
            if (db.isScopeApplies() != spec.scopeApplies()) {
                diffs.add(spec.code() + " scopeApplies: code=" + spec.scopeApplies() + " db=" + db.isScopeApplies());
            }
        }
        for (Permission db : dbRows) {
            if (!codeMap.containsKey(db.getCode())) {
                diffs.add("Missing in code: " + db.getCode());
            }
        }

        assertThat(diffs).as("Code vs DB permission catalogue diff").isEmpty();
    }
}
