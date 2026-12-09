package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository.PermissionLoanTypeRow;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RoleRules} (T-05 U1, U2). */
class RoleRulesTest {

    private final PermissionRepository permissionRepository = mock(PermissionRepository.class);
    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final RolePermissionRepository rolePermissionRepository = mock(RolePermissionRepository.class);
    private final RoleRules roleRules = new RoleRules(
        permissionRepository, roleRepository, rolePermissionRepository);

    @Test
    void fitsCoversAllNinePairs() {
        assertThat(RoleRules.fits(RoleLoanType.BOTH, RoleLoanType.BUSINESS)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.BOTH, RoleLoanType.GROUP)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.BOTH, RoleLoanType.BOTH)).isTrue();

        assertThat(RoleRules.fits(RoleLoanType.BUSINESS, RoleLoanType.BUSINESS)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.BUSINESS, RoleLoanType.BOTH)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.BUSINESS, RoleLoanType.GROUP)).isFalse();

        assertThat(RoleRules.fits(RoleLoanType.GROUP, RoleLoanType.GROUP)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.GROUP, RoleLoanType.BOTH)).isTrue();
        assertThat(RoleRules.fits(RoleLoanType.GROUP, RoleLoanType.BUSINESS)).isFalse();

        assertThat(RoleRules.fits(null, RoleLoanType.BOTH)).isFalse();
        assertThat(RoleRules.fits(RoleLoanType.BOTH, null)).isFalse();
    }

    @Test
    void checkGrantsFlagsUnknownAndMismatchedCodesInCodeOrder() {
        Permission homeView = perm("home.view", RoleLoanType.BOTH);
        Permission bizAction = perm("biz.loan.view", RoleLoanType.BUSINESS);
        Permission grpAction = perm("grp.center.view", RoleLoanType.GROUP);
        when(permissionRepository.findAllByCodeIn(Set.of("home.view", "biz.loan.view", "grp.center.view", "no.such")))
            .thenReturn(List.of(homeView, bizAction, grpAction));

        List<RuleViolation> violations = roleRules.checkGrants(
            RoleLoanType.BUSINESS,
            Set.of("home.view", "biz.loan.view", "grp.center.view", "no.such")
        );

        assertThat(violations)
            .extracting(RuleViolation::code, RuleViolation::field)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("PERMISSION_LOAN_TYPE", "permissionCodes"),
                org.assertj.core.groups.Tuple.tuple("PERMISSION_UNKNOWN", "permissionCodes")
            );
        assertThat(violations.get(0).detail()).contains("grp.center.view");
        assertThat(violations.get(1).detail()).contains("no.such");
    }

    @Test
    void checkLoanTypeChangeEnforcesSystemLockAndHeldGrants() {
        Role admin = new Role();
        admin.setId(1L);
        admin.setCode("ADMIN");
        admin.setLoanType(RoleLoanType.BOTH);
        admin.setSystemRole(true);
        when(roleRepository.findById(1L)).thenReturn(Optional.of(admin));

        List<RuleViolation> sysViolations = roleRules.checkLoanTypeChange(1L, RoleLoanType.BUSINESS);
        assertThat(sysViolations).hasSize(1);
        assertThat(sysViolations.getFirst().code()).isEqualTo("SYSTEM_ROLE_LOCKED");
        assertThat(roleRules.checkLoanTypeChange(1L, RoleLoanType.BOTH)).isEmpty();

        Role mgr = new Role();
        mgr.setId(2L);
        mgr.setCode("MGR");
        mgr.setLoanType(RoleLoanType.BOTH);
        mgr.setSystemRole(false);
        when(roleRepository.findById(2L)).thenReturn(Optional.of(mgr));
        when(rolePermissionRepository.findPermissionLoanTypes(2L)).thenReturn(List.of(
            row("home.view", RoleLoanType.BOTH),
            row("grp.collect", RoleLoanType.GROUP)
        ));

        List<RuleViolation> narrowedViolations = roleRules.checkLoanTypeChange(2L, RoleLoanType.BUSINESS);
        assertThat(narrowedViolations).hasSize(1);
        assertThat(narrowedViolations.getFirst().code()).isEqualTo("PERMISSION_LOAN_TYPE");
        assertThat(narrowedViolations.getFirst().detail()).contains("grp.collect");

        when(rolePermissionRepository.findPermissionLoanTypes(2L)).thenReturn(List.of(
            row("home.view", RoleLoanType.BOTH)
        ));
        assertThat(roleRules.checkLoanTypeChange(2L, RoleLoanType.BUSINESS)).isEmpty();
    }

    private static Permission perm(String code, RoleLoanType loanType) {
        Permission p = new Permission();
        p.setCode(code);
        p.setLabel(code);
        p.setKind(PermissionKind.API);
        p.setLoanType(loanType);
        return p;
    }

    private static PermissionLoanTypeRow row(String code, RoleLoanType loanType) {
        return new PermissionLoanTypeRow() {
            @Override
            public String getCode() {
                return code;
            }

            @Override
            public RoleLoanType getLoanType() {
                return loanType;
            }
        };
    }
}
