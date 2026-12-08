package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.auth.PasswordPolicy.PolicyViolation;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Unit tests for {@link PasswordPolicy} (T-01 U1). */
class PasswordPolicyTest {

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final PasswordPolicy policy = new PasswordPolicy(new AuthProperties(), encoder);

    @Test
    void enforcesLengthUtf8BytesComplexityUsernameEmailAndReuse() {
        assertThat(codes("abc12", "asha.k", null, null))
            .containsExactly(PasswordPolicy.CODE_LENGTH);

        assertThat(codes("abcdefghijk", "asha.k", null, null))
            .containsExactly(PasswordPolicy.CODE_LETTER_DIGIT);

        assertThat(codes("asha.k2026x", "Asha.K", null, null))
            .containsExactly(PasswordPolicy.CODE_HAS_USERNAME);

        assertThat(codes("Asha.K9@Example.TEST", "other", "asha.k9@example.test", null))
            .containsExactly(PasswordPolicy.CODE_HAS_USERNAME);

        String current = "Tulip2026river";
        String currentHash = encoder.encode(current);
        assertThat(codes(current, "asha.k", null, currentHash))
            .containsExactly(PasswordPolicy.CODE_REUSED);

        assertThat(codes("a".repeat(64) + "1", "asha.k", null, null))
            .containsExactly(PasswordPolicy.CODE_LENGTH);

        // 25 three-byte Devanagari chars + "1a" = 27 chars (<= 64) but 77 UTF-8 bytes (> 72)
        assertThat(codes("अ".repeat(25) + "1a", "asha.k", null, null))
            .containsExactly(PasswordPolicy.CODE_LENGTH);

        assertThat(codes("Tulip2026river", "asha.k", "asha.k@example.test", null))
            .isEmpty();
    }

    private List<String> codes(String candidate, String username, String email, String currentHash) {
        return policy.check(candidate, username, email, currentHash).stream()
            .map(PolicyViolation::code)
            .toList();
    }
}
