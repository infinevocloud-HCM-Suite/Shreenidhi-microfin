package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.RoleGrantChecks.PermissionMeta;
import com.shreenidhi.microfin.core.identity.api.GrantRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RoleGrantChecks} reporting all violations in one pass (T-24 U3). */
class RoleGrantChecksTest {

    @Test
    void reportsImplicitParentMissingScopeNotApplicableAndDuplicateTogether() {
        Map<String, PermissionMeta> catalogue = Map.of(
            "role.view", new PermissionMeta("role.view", null, RoleLoanType.BOTH, false),
            "role.edit", new PermissionMeta("role.edit", "role.view", RoleLoanType.BOTH, false),
            "user.view", new PermissionMeta("user.view", null, RoleLoanType.BOTH, true),
            "user.edit", new PermissionMeta("user.edit", "user.view", RoleLoanType.BOTH, true)
        );

        List<GrantRequest> requests = List.of(
            new GrantRequest("account.view", DataScope.ALL),
            new GrantRequest("role.edit", DataScope.ALL),
            new GrantRequest("role.view", DataScope.OWN),
            new GrantRequest("role.view", DataScope.ALL)
        );

        // Wait: without role.view omitted, test parent-missing separately on user.edit too
        List<RuleViolation> violations = RoleGrantChecks.validate(
            RoleLoanType.BUSINESS,
            List.of(
                new GrantRequest("account.view", DataScope.ALL),
                new GrantRequest("user.edit", DataScope.BRANCH),
                new GrantRequest("role.view", DataScope.OWN),
                new GrantRequest("role.view", DataScope.ALL)
            ),
            catalogue
        );

        assertThat(violations)
            .extracting(RuleViolation::code)
            .containsExactlyInAnyOrder(
                "PERMISSION_IMPLICIT",
                "PERMISSION_PARENT_MISSING",
                "SCOPE_NOT_APPLICABLE",
                "PERMISSION_DUPLICATE"
            );
    }
}

