package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

class DataScopesTest {

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
        DataScopes.clearRegistry();
    }

    @Test
    void enforcesAuthenticationPermissionAndScopeApplies() {
        assertThatThrownBy(() -> DataScopes.filter("loan.view"))
            .isInstanceOf(UnauthenticatedException.class);

        DataScopes.register(List.of(
            new PermissionCatalogueScanner.PermissionSpec(
                CorePermissions.PERMISSION_VIEW, PermissionKind.API, "Read", RoleLoanType.BOTH, "", 20, false),
            new PermissionCatalogueScanner.PermissionSpec(
                "loan.view", PermissionKind.API, "Loans", RoleLoanType.BOTH, "", 30, true)));

        AccessClaims claims = new AccessClaims(
            7L, LoanType.BUSINESS, Set.of(3L), Map.of(CorePermissions.PERMISSION_VIEW, DataScope.ALL));
        SecurityContextHolder.getContext().setAuthentication(AccessAuthentications.from(claims, "u", "User"));

        assertThatThrownBy(() -> DataScopes.filter("loan.view"))
            .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> DataScopes.filter(CorePermissions.PERMISSION_VIEW))
            .isInstanceOf(IllegalArgumentException.class);

        AccessClaims scopedClaims = new AccessClaims(
            7L, LoanType.BUSINESS, Set.of(3L), Map.of("loan.view", DataScope.BRANCH));
        SecurityContextHolder.getContext().setAuthentication(AccessAuthentications.from(scopedClaims, "u", "User"));

        ScopeFilter filter = DataScopes.filter("loan.view");
        assertThat(filter.scope()).isEqualTo(DataScope.BRANCH);
        assertThat(filter.userId()).isEqualTo(7L);
        assertThat(filter.branchIds()).containsExactly(3L);

        assertThat(DataScopes.isBranchScoped("loan.view")).isTrue();
        assertThat(DataScopes.isBranchScoped(CorePermissions.PERMISSION_VIEW)).isFalse();
        assertThat(DataScopes.isBranchScoped("unknown.permission")).isFalse();
        assertThat(DataScopes.isBranchScoped(null)).isFalse();
    }
}

