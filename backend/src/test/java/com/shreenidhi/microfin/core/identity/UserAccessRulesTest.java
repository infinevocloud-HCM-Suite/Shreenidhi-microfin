package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link UserAccessRules} (T-05 U3). */
class UserAccessRulesTest {

    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final BranchRepository branchRepository = mock(BranchRepository.class);
    private final UserAccessRules rules = new UserAccessRules(roleRepository, branchRepository);

    @Test
    void allowsBusinessRoleWithBothBranchAndRejectsGroupBranch() {
        Role bizRole = role(10L, RoleLoanType.BUSINESS, true);
        Branch bothBranch = branch(100L, RoleLoanType.BOTH, true);
        Branch grpBranch = branch(101L, RoleLoanType.GROUP, true);

        when(roleRepository.findAllByIdIn(Set.of(10L))).thenReturn(List.of(bizRole));
        when(branchRepository.findAllByIdIn(Set.of(100L))).thenReturn(List.of(bothBranch));
        assertThat(rules.check(Set.of(10L), Set.of(100L))).isEmpty();

        when(branchRepository.findAllByIdIn(Set.of(101L))).thenReturn(List.of(grpBranch));
        List<RuleViolation> violations = rules.check(Set.of(10L), Set.of(101L));
        assertThat(violations).hasSize(1);
        assertThat(violations.getFirst().field()).isEqualTo("branchIds");
        assertThat(violations.getFirst().code()).isEqualTo("BRANCH_OUTSIDE_WORKSPACES");
    }

    @Test
    void inactiveRoleAloneAndMixedWithActiveRole() {
        Role activeBiz = role(10L, RoleLoanType.BUSINESS, true);
        Role inactiveGrp = role(11L, RoleLoanType.GROUP, false);
        Branch bizBranch = branch(100L, RoleLoanType.BUSINESS, true);

        when(roleRepository.findAllByIdIn(Set.of(10L, 11L))).thenReturn(List.of(activeBiz, inactiveGrp));
        when(branchRepository.findAllByIdIn(Set.of(100L))).thenReturn(List.of(bizBranch));
        List<RuleViolation> mixed = rules.check(Set.of(10L, 11L), Set.of(100L));
        assertThat(mixed)
            .extracting(RuleViolation::field, RuleViolation::code)
            .containsExactly(org.assertj.core.groups.Tuple.tuple("roleIds", "ROLE_INACTIVE"));
        assertThat(mixed.getFirst().detail()).contains("11");

        when(roleRepository.findAllByIdIn(Set.of(11L))).thenReturn(List.of(inactiveGrp));
        List<RuleViolation> onlyInactive = rules.check(Set.of(11L), Set.of(100L));
        assertThat(onlyInactive)
            .extracting(RuleViolation::field, RuleViolation::code)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("roleIds", "ROLE_INACTIVE"),
                org.assertj.core.groups.Tuple.tuple("roleIds", "NO_ROLE")
            );
    }

    @Test
    void rejectsUnknownBranchInactiveBranchAndUnknownRole() {
        Role bizRole = role(10L, RoleLoanType.BUSINESS, true);
        Branch inactiveBranch = branch(102L, RoleLoanType.BUSINESS, false);

        when(roleRepository.findAllByIdIn(Set.of(10L, 999L))).thenReturn(List.of(bizRole));
        when(branchRepository.findAllByIdIn(Set.of(102L, 888L))).thenReturn(List.of(inactiveBranch));

        List<RuleViolation> violations = rules.check(Set.of(10L, 999L), Set.of(102L, 888L));
        assertThat(violations)
            .extracting(RuleViolation::field, RuleViolation::code)
            .containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("roleIds", "ROLE_INACTIVE"),
                org.assertj.core.groups.Tuple.tuple("branchIds", "BRANCH_OUTSIDE_WORKSPACES"),
                org.assertj.core.groups.Tuple.tuple("branchIds", "BRANCH_OUTSIDE_WORKSPACES")
            );
    }

    private static Role role(Long id, RoleLoanType loanType, boolean active) {
        Role r = new Role();
        r.setId(id);
        r.setCode("R" + id);
        r.setName("Role " + id);
        r.setLoanType(loanType);
        r.setActive(active);
        return r;
    }

    private static Branch branch(Long id, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setId(id);
        b.setRegionId(1L);
        b.setCode("B" + id);
        b.setName("Branch " + id);
        b.setLoanType(loanType);
        b.setActive(active);
        return b;
    }
}
