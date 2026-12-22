package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for {@link GrantResolver} covering workspace filtering, widest scope, and branches (I8). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GrantResolverIntegrationTest {

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    GrantResolver grantResolver;

    @Autowired
    UserLoginRepository userLoginRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RoleRepository roleRepository;

    @Autowired
    PermissionRepository permissionRepository;

    @Autowired
    RolePermissionRepository rolePermissionRepository;

    @Autowired
    UserRoleRepository userRoleRepository;

    @Autowired
    UserBranchRepository userBranchRepository;

    @Autowired
    StateRepository stateRepository;

    @Autowired
    RegionRepository regionRepository;

    @Autowired
    BranchRepository branchRepository;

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
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role");
        migrateJdbc.update(
            "DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code <> 'ADMIN'");
        migrateJdbc.update(
            "DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id WHERE p.code LIKE 'test.%'");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code <> 'ADMIN'");
        migrateJdbc.update("DELETE FROM sn_core.permission WHERE code LIKE 'test.%'");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test
    void resolvesAdminGrantsWidestScopeWorkspaceAndActiveBranches() {
        // (a) ADMIN user in BUSINESS gets every BUSINESS/BOTH catalogue code with ALL
        User adminUser = createUser("admin.user", true);
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        assignRole(adminUser.getId(), adminRole.getId());

        Grants adminGrants = grantResolver.resolve(adminUser.getId(), LoanType.BUSINESS);
        List<String> businessOrBothCodes = permissionRepository.findAll().stream()
            .filter(p -> p.getLoanType() == RoleLoanType.BUSINESS || p.getLoanType() == RoleLoanType.BOTH)
            .map(Permission::getCode)
            .filter(code -> !"agent_assignment.hold".equals(code)) // ADMIN is not a field agent (T-36 spec section 5)
            .toList();
        assertThat(businessOrBothCodes).contains("home.view", "permission.view");
        assertThat(adminGrants.grants()).containsOnlyKeys(businessOrBothCodes);
        assertThat(adminGrants.grants().values()).containsOnly(DataScope.ALL);

        // Synthetic test permissions
        Permission scopedPerm = createPermission("test.scoped", RoleLoanType.BUSINESS, true);
        Permission groupPerm = createPermission("test.group_only", RoleLoanType.GROUP, true);
        Permission unscopedPerm = createPermission("test.unscoped", RoleLoanType.BOTH, false);

        Role r1Own = createRole("R_OWN", RoleLoanType.BUSINESS, true);
        Role r2Branch = createRole("R_BRANCH", RoleLoanType.BOTH, true);
        Role rGroup = createRole("R_GROUP", RoleLoanType.GROUP, true);
        Role rInactive = createRole("R_INACTIVE", RoleLoanType.BUSINESS, false);

        grant(r1Own.getId(), scopedPerm.getId(), DataScope.OWN);
        grant(r2Branch.getId(), scopedPerm.getId(), DataScope.BRANCH); // (b) widest = BRANCH
        grant(r2Branch.getId(), groupPerm.getId(), DataScope.ALL);    // (c) GROUP perm ignored in BUSINESS
        grant(r2Branch.getId(), unscopedPerm.getId(), DataScope.OWN); // (g) scope_applies=0 -> ALL
        grant(rGroup.getId(), unscopedPerm.getId(), DataScope.ALL);   // (c) GROUP role ignored in BUSINESS
        grant(rInactive.getId(), scopedPerm.getId(), DataScope.ALL);  // (d) inactive role ignored (would widen to ALL)

        User staff = createUser("staff.user", true);
        for (Role r : List.of(r1Own, r2Branch, rGroup, rInactive)) {
            assignRole(staff.getId(), r.getId());
        }

        // (f) Branches: active BUSINESS + BOTH kept; GROUP + inactive dropped
        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.save(state);
        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.save(region);

        Branch bBiz = createBranch(region.getId(), "B001", RoleLoanType.BUSINESS, true);
        Branch bBoth = createBranch(region.getId(), "B002", RoleLoanType.BOTH, true);
        Branch bGroup = createBranch(region.getId(), "B003", RoleLoanType.GROUP, true);
        Branch bInactive = createBranch(region.getId(), "B004", RoleLoanType.BUSINESS, false);
        for (Branch b : List.of(bBiz, bBoth, bGroup, bInactive)) {
            UserBranch ub = new UserBranch();
            ub.setUserId(staff.getId());
            ub.setBranchId(b.getId());
            userBranchRepository.save(ub);
        }

        Grants resolved = grantResolver.resolve(staff.getId(), LoanType.BUSINESS);
        assertThat(resolved.grants())
            .containsEntry("test.scoped", DataScope.BRANCH)
            .containsEntry("test.unscoped", DataScope.ALL)
            .doesNotContainKey("test.group_only");
        assertThat(resolved.branchIds()).containsExactlyInAnyOrder(bBiz.getId(), bBoth.getId());

        // (e) Inactive user returns empty grants & branches
        User inactiveUser = createUser("inactive.user", false);
        assignRole(inactiveUser.getId(), r2Branch.getId());
        Grants inactiveResolved = grantResolver.resolve(inactiveUser.getId(), LoanType.BUSINESS);
        assertThat(inactiveResolved.grants()).isEmpty();
        assertThat(inactiveResolved.branchIds()).isEmpty();
    }

    private User createUser(String username, boolean active) {
        UserLogin login = new UserLogin();
        login.setUsername(username + "." + UUID.randomUUID().toString().substring(0, 8));
        login.setPasswordHash("synthetic-not-for-login");
        login.setActive(active);
        login = userLoginRepository.save(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(username);
        user.setActive(active);
        return userRepository.save(user);
    }

    private Permission createPermission(String code, RoleLoanType loanType, boolean scopeApplies) {
        Permission p = new Permission();
        p.setCode(code);
        p.setKind(PermissionKind.API);
        p.setLabel(code);
        p.setLoanType(loanType);
        p.setSortOrder(900);
        p.setScopeApplies(scopeApplies);
        return permissionRepository.save(p);
    }

    private Role createRole(String code, RoleLoanType loanType, boolean active) {
        Role r = new Role();
        r.setCode(code);
        r.setName(code);
        r.setLoanType(loanType);
        r.setActive(active);
        return roleRepository.save(r);
    }

    private void grant(Long roleId, Long permissionId, DataScope scope) {
        RolePermission rp = new RolePermission();
        rp.setRoleId(roleId);
        rp.setPermissionId(permissionId);
        rp.setScope(scope);
        rolePermissionRepository.save(rp);
    }

    private void assignRole(Long userId, Long roleId) {
        UserRole ur = new UserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        userRoleRepository.save(ur);
    }

    private Branch createBranch(Long regionId, String code, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName("Branch " + code);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.save(b);
    }
}
