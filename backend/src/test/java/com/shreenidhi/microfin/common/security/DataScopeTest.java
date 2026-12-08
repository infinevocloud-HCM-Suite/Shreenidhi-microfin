package com.shreenidhi.microfin.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DataScopeTest {

    @Test
    void widestSelectsHighestVisibilityScope() {
        assertThat(DataScope.widest(DataScope.OWN, DataScope.BRANCH)).isEqualTo(DataScope.BRANCH);
        assertThat(DataScope.widest(DataScope.BRANCH, DataScope.ALL)).isEqualTo(DataScope.ALL);
        assertThat(DataScope.widest(DataScope.OWN, DataScope.ALL)).isEqualTo(DataScope.ALL);
        assertThat(DataScope.widest(DataScope.BRANCH, DataScope.OWN)).isEqualTo(DataScope.BRANCH);
    }

    @Test
    void roundTripsCompactLettersAndRejectsUnknown() {
        for (DataScope scope : DataScope.values()) {
            assertThat(DataScope.fromLetter(scope.letter())).isEqualTo(scope);
        }
        assertThatThrownBy(() -> DataScope.fromLetter("X"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DataScope.fromLetter(null))
            .isInstanceOf(IllegalArgumentException.class);
    }
}

