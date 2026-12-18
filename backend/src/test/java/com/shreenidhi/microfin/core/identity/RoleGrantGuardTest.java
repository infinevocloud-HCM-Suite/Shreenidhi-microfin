package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RoleGrantGuard} (T-24 U2). */
class RoleGrantGuardTest {

    @Test
    void enforcesCallerGrantScopeUnionAcrossWorkspacesAndBypassForSystemRoles() {
        GrantResolver resolver = mock(GrantResolver.class);
        UserRoleRepository userRoleRepo = mock(UserRoleRepository.class);
        RolePermissionRepository rolePermRepo = mock(RolePermissionRepository.class);
        RoleRepository roleRepo = mock(RoleRepository.class);
        RoleGrantGuard guard = new RoleGrantGuard(resolver, userRoleRepo, rolePermRepo, roleRepo);

        when(userRoleRepo.findActiveRolesByUserId(5L)).thenReturn(List.of());
        when(resolver.resolve(5L, LoanType.BUSINESS))
            .thenReturn(new Grants(5L, LoanType.BUSINESS, Set.of(), Map.of("x", DataScope.BRANCH)));
        when(resolver.resolve(5L, LoanType.GROUP))
            .thenReturn(new Grants(5L, LoanType.GROUP, Set.of(), Map.of("y", DataScope.ALL)));

        assertThat(guard.checkCanGrant(5L, Map.of("x", DataScope.OWN, "y", DataScope.ALL))).isEmpty();

        List<RuleViolation> wider = guard.checkCanGrant(5L, Map.of("x", DataScope.ALL));
        assertThat(wider).hasSize(1);
        assertThat(wider.getFirst().code()).isEqualTo("GRANT_EXCEEDS_OWN");

        List<RuleViolation> missing = guard.checkCanGrant(5L, Map.of("z", DataScope.ALL));
        assertThat(missing).hasSize(1);
        assertThat(missing.getFirst().code()).isEqualTo("GRANT_EXCEEDS_OWN");

        Role systemRole = new Role();
        systemRole.setCode("ADMIN");
        systemRole.setSystemRole(true);
        systemRole.setActive(true);
        when(userRoleRepo.findActiveRolesByUserId(9L)).thenReturn(List.of(systemRole));
        assertThat(guard.checkCanGrant(9L, Map.of("x", DataScope.ALL, "z", DataScope.ALL))).isEmpty();
    }
}

