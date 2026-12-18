package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Unit tests for {@link TemporaryPasswords} (T-01 U2). */
class TemporaryPasswordsTest {

    private static final String LOOK_ALIKES = "0Oo1lI";

    @Test
    void generates1000UniquePolicyCompliantPasswordsWithoutLookAlikes() {
        TemporaryPasswords generator = new TemporaryPasswords();
        PasswordPolicy policy = new PasswordPolicy(new AuthProperties(), new BCryptPasswordEncoder(4));

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String pwd = generator.generate();
            assertThat(pwd).hasSize(12);
            for (char ch : LOOK_ALIKES.toCharArray()) {
                assertThat(pwd.indexOf(ch)).isEqualTo(-1);
            }
            assertThat(policy.check(pwd, "asha.k", null, null)).isEmpty();
            assertThat(seen.add(pwd)).isTrue();
        }
    }
}
