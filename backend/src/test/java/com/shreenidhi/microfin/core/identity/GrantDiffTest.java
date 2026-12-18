package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.security.DataScope;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link GrantDiff} narrowing/widening detection (T-24 U1). */
class GrantDiffTest {

    @Test
    void detectsNarrowingWhenScopeNarrowsOrCodeRemoved() {
        Map<String, DataScope> stored = Map.of("a", DataScope.ALL, "b", DataScope.BRANCH);
        Map<String, DataScope> narrowed = Map.of("a", DataScope.ALL, "b", DataScope.OWN, "c", DataScope.ALL);

        GrantDiff diff = GrantDiff.of(stored, narrowed);
        assertThat(diff.added()).containsExactly("c");
        assertThat(diff.removed()).isEmpty();
        assertThat(diff.scopeChanged()).containsKey("b");
        assertThat(diff.scopeChanged().get("b")).containsExactly(DataScope.BRANCH, DataScope.OWN);
        assertThat(diff.narrows()).isTrue();

        GrantDiff widened = GrantDiff.of(stored, Map.of("a", DataScope.ALL, "b", DataScope.ALL));
        assertThat(widened.added()).isEmpty();
        assertThat(widened.removed()).isEmpty();
        assertThat(widened.scopeChanged()).containsKey("b");
        assertThat(widened.narrows()).isFalse();

        GrantDiff removed = GrantDiff.of(stored, Map.of("b", DataScope.BRANCH));
        assertThat(removed.removed()).containsExactly("a");
        assertThat(removed.narrows()).isTrue();
    }
}

