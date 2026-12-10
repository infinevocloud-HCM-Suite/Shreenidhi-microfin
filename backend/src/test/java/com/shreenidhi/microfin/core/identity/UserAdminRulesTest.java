package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.core.identity.UserAdminRules.PrimaryBranchResult;
import com.shreenidhi.microfin.core.identity.domain.Role;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link UserAdminRules} primary branch, single branch, and own access checks (T-24 U4). */
class UserAdminRulesTest {

    @Test
    void enforcesPrimaryBranchSingleBranchAndOwnAccessRules() {
        PrimaryBranchResult empty = UserAdminRules.resolvePrimaryBranch(Set.of(), null);
        assertThat(empty.primaryBranchId()).isNull();
        assertThat(empty.violations()).isEmpty();

        PrimaryBranchResult emptyWithPrimary = UserAdminRules.resolvePrimaryBranch(Set.of(), 10L);
        assertThat(emptyWithPrimary.violations()).extracting(RuleViolation::code).containsExactly("PRIMARY_BRANCH_INVALID");

        PrimaryBranchResult singleAuto = UserAdminRules.resolvePrimaryBranch(Set.of(10L), null);
        assertThat(singleAuto.primaryBranchId()).isEqualTo(10L);
        assertThat(singleAuto.violations()).isEmpty();

        PrimaryBranchResult multiMissing = UserAdminRules.resolvePrimaryBranch(Set.of(10L, 11L), null);
        assertThat(multiMissing.violations()).extracting(RuleViolation::code).containsExactly("PRIMARY_BRANCH_REQUIRED");

        PrimaryBranchResult invalidPrimary = UserAdminRules.resolvePrimaryBranch(Set.of(10L, 11L), 99L);
        assertThat(invalidPrimary.violations()).extracting(RuleViolation::code).containsExactly("PRIMARY_BRANCH_INVALID");

        Role single = new Role();
        single.setSingleBranch(true);
        Role multi = new Role();
        multi.setSingleBranch(false);

        assertThat(UserAdminRules.checkSingleBranch(List.of(single), Set.of(10L, 11L)))
            .extracting(RuleViolation::code)
            .containsExactly("SINGLE_BRANCH_ONLY");
        assertThat(UserAdminRules.checkSingleBranch(List.of(single, multi), Set.of(10L, 11L))).isEmpty();
        assertThat(UserAdminRules.checkSingleBranch(List.of(single), Set.of(10L))).isEmpty();

        assertThat(UserAdminRules.checkOwnAccessChange(5L, 5L, Set.of(1L), Set.of(2L), Set.of(10L), Set.of(10L)))
            .extracting(RuleViolation::code)
            .containsExactly("OWN_ACCESS_CHANGE");
        assertThat(UserAdminRules.checkOwnAccessChange(5L, 5L, Set.of(1L), Set.of(1L), Set.of(10L), Set.of(10L)))
            .isEmpty();
    }
}

