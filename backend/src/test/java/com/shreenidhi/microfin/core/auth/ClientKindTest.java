package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link ClientKind#from(String)} (T-04 §11 U3). */
class ClientKindTest {

    @Test
    void parsesExactAppAndDefaultsEverythingElseToWeb() {
        assertThat(ClientKind.from("APP")).isEqualTo(ClientKind.APP);
        assertThat(ClientKind.from("WEB")).isEqualTo(ClientKind.WEB);
        assertThat(ClientKind.from("app")).isEqualTo(ClientKind.WEB);
        assertThat(ClientKind.from(null)).isEqualTo(ClientKind.WEB);
        assertThat(ClientKind.from("x")).isEqualTo(ClientKind.WEB);
    }
}
