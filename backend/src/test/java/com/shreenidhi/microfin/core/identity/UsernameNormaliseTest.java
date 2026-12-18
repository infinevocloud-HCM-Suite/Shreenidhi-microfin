package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests for username normalisation and pattern checks (T-24 U5). */
class UsernameNormaliseTest {

    @Test
    void normalisesCaseAndWhitespaceAndRejectsInvalidUsernames() {
        assertThat(UserAdminRules.normaliseUsername(" Ravi.M ")).isEqualTo("ravi.m");
        assertThat(UserAdminRules.validateUsername(" Ravi.M ")).isEmpty();

        assertThat(UserAdminRules.validateUsername("ra")).isNotEmpty();
        assertThat(UserAdminRules.validateUsername("ravi@x")).isNotEmpty();
        assertThat(UserAdminRules.validateUsername("a".repeat(61))).isNotEmpty();
    }
}

