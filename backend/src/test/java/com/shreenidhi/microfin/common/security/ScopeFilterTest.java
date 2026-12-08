package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScopeFilterTest {

    @Test
    void enforcesBranchChecksAndNonEmptyBranchParam() {
        ScopeFilter all = new ScopeFilter("loan.view", DataScope.ALL, 7L, Set.of());
        assertThat(all.allowsBranch(99L)).isTrue();
        all.assertBranch(99L);

        ScopeFilter branch = new ScopeFilter("loan.view", DataScope.BRANCH, 7L, Set.of(1L, 2L));
        assertThat(branch.allowsBranch(1L)).isTrue();
        assertThat(branch.allowsBranch(3L)).isFalse();
        assertThatThrownBy(() -> branch.assertBranch(3L)).isInstanceOf(ForbiddenException.class);

        ScopeFilter emptyBranch = new ScopeFilter("loan.view", DataScope.BRANCH, 7L, Set.of());
        assertThat(emptyBranch.branchParam()).containsExactly(-1L);

        ScopeFilter own = new ScopeFilter("loan.view", DataScope.OWN, 7L, Set.of(1L));
        assertThat(own.allowsBranch(1L)).isTrue();
        assertThatThrownBy(() -> own.assertBranch(2L)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void narrowToBranchNeverWidensAccess() {
        ScopeFilter all = new ScopeFilter("loan.view", DataScope.ALL, 7L, Set.of(1L));
        ScopeFilter narrowedAll = all.narrowToBranch(5L);
        assertThat(narrowedAll.scope()).isEqualTo(DataScope.BRANCH);
        assertThat(narrowedAll.branchIds()).containsExactly(5L);

        ScopeFilter branch = new ScopeFilter("loan.view", DataScope.BRANCH, 7L, Set.of(1L, 2L));
        assertThat(branch.narrowToBranch(null)).isEqualTo(branch);
        assertThat(branch.narrowToBranch(2L).branchIds()).containsExactly(2L);
        assertThat(branch.narrowToBranch(9L).branchIds()).isEmpty();
        assertThat(branch.narrowToBranch(9L).branchParam()).containsExactly(-1L);
    }
}

