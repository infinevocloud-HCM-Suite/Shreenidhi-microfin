package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.core.masters.domain.Branch;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScopeSpecificationsTest {

    @Test
    void rejectsOwnScopeWithoutOwnPredicate() {
        ScopeFilter own = new ScopeFilter("loan.view", DataScope.OWN, 7L, Set.of(1L));

        assertThatThrownBy(() -> ScopeSpecifications.<Branch>of(own, "id", null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("OWN");
    }
}

