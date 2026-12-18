package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Validates new passwords against T-01 rule 13 (length/UTF-8 bytes, complexity, identity, reuse). */
@Component
@RequiredArgsConstructor
public class PasswordPolicy {

    public static final String CODE_LENGTH = "PASSWORD_LENGTH";
    public static final String CODE_LETTER_DIGIT = "PASSWORD_LETTER_DIGIT";
    public static final String CODE_HAS_USERNAME = "PASSWORD_HAS_USERNAME";
    public static final String CODE_REUSED = "PASSWORD_REUSED";
    public static final int BCRYPT_MAX_BYTES = 72;

    private final AuthProperties authProperties;
    private final PasswordEncoder passwordEncoder;

    public List<PolicyViolation> check(
        String candidate,
        String username,
        String email,
        String currentHash
    ) {
        List<PolicyViolation> violations = new ArrayList<>();
        int min = authProperties.getPassword().getMinLength();
        int max = authProperties.getPassword().getMaxLength();

        if (candidate == null
            || candidate.length() < min
            || candidate.length() > max
            || candidate.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            violations.add(new PolicyViolation(
                CODE_LENGTH,
                "Password must be between " + min + " and " + max + " characters (at most 72 UTF-8 bytes)"));
        }

        if (candidate == null
            || candidate.codePoints().noneMatch(Character::isLetter)
            || candidate.codePoints().noneMatch(Character::isDigit)) {
            violations.add(new PolicyViolation(
                CODE_LETTER_DIGIT,
                "Password must contain at least one letter and at least one digit"));
        }

        if (candidate != null) {
            String lowerCandidate = candidate.toLowerCase(Locale.ROOT);
            boolean containsUser = username != null && !username.isBlank()
                && lowerCandidate.contains(username.trim().toLowerCase(Locale.ROOT));
            boolean equalsEmail = email != null && !email.isBlank()
                && lowerCandidate.equals(email.trim().toLowerCase(Locale.ROOT));
            if (containsUser || equalsEmail) {
                violations.add(new PolicyViolation(
                    CODE_HAS_USERNAME,
                    "Password must not contain your username or match your email"));
            }
        }

        if (currentHash != null && candidate != null && passwordEncoder.matches(candidate, currentHash)) {
            violations.add(new PolicyViolation(
                CODE_REUSED,
                "New password must differ from your current password"));
        }

        return List.copyOf(violations);
    }

    public static List<FieldValidationError> toFieldErrors(List<PolicyViolation> violations) {
        return violations.stream()
            .map(v -> new FieldValidationError("newPassword", v.code(), v.message()))
            .toList();
    }

    /** Single password rule violation. */
    public record PolicyViolation(String code, String message) {
    }
}
