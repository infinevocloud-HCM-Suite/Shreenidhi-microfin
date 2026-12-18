package com.shreenidhi.microfin.common.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests (U2) for {@link Verhoeff}. */
class VerhoeffTest {

    @Test // U2
    void publishedVectorAndSwapDetection() {
        assertThat(Verhoeff.isValid("2363")).isTrue();
        assertThat(Verhoeff.isValid("2336")).isFalse();
        assertThat(Verhoeff.isValid("2364")).isFalse();
        assertThat(Verhoeff.isValid(null)).isFalse();
        assertThat(Verhoeff.isValid("")).isFalse();
        assertThat(Verhoeff.isValid("23a3")).isFalse();
    }
}
