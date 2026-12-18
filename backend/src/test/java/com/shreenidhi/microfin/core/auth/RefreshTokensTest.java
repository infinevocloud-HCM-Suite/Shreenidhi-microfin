package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RefreshTokens} (T-04 §11 U1). */
class RefreshTokensTest {

    @Test
    void generatesDistinct43CharBase64UrlTokensAndMatchesSha256Hex() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            RefreshTokens.NewToken token = RefreshTokens.generate();
            assertThat(token.value())
                .hasSize(43)
                .matches("^[A-Za-z0-9_-]{43}$");
            assertThat(token.hash()).hasSize(64).matches("^[0-9a-f]{64}$");
            assertThat(seen.add(token.value())).isTrue();
        }
        assertThat(RefreshTokens.hash("abc"))
            .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
