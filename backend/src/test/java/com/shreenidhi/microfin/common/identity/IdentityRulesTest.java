package com.shreenidhi.microfin.common.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Unit tests (U1, U3, U4, U5) for {@link IdentityRules}. */
class IdentityRulesTest {

    @Test // U1
    void aadhaarNormalizationAndVerhoeffValidation() {
        String normalized = IdentityRules.normalizeAadhaar("2345 6789-0123");
        assertThat(normalized).isEqualTo("234567890123");
        // Valid 12-digit Aadhaar starting with 2..9 and valid Verhoeff check digit
        assertThat(IdentityRules.isValidAadhaar("234567890124")).isTrue();
        // Tamper last digit -> fails Verhoeff
        assertThat(IdentityRules.isValidAadhaar("234567890125")).isFalse();
        // Starts with 0 or 1 -> invalid even if Verhoeff passes
        assertThat(IdentityRules.isValidAadhaar("134567890123")).isFalse();
        assertThat(IdentityRules.isValidAadhaar("034567890120")).isFalse();
    }

    @Test // U3
    void phoneNormalizationAndValidation() {
        assertThat(IdentityRules.normalizePhone("+91 98765 43210")).isEqualTo("9876543210");
        assertThat(IdentityRules.normalizePhone("09876543210")).isEqualTo("9876543210");
        assertThat(IdentityRules.normalizePhone("(98765) 43210")).isEqualTo("9876543210");
        assertThat(IdentityRules.isValidPhone("9876543210")).isTrue();
        assertThat(IdentityRules.isValidPhone("5876543210")).isFalse();
    }

    @Test // U4
    void panPincodeAndEmailValidation() {
        String pan = IdentityRules.normalizePan(" abcde1234f ");
        assertThat(pan).isEqualTo("ABCDE1234F");
        assertThat(IdentityRules.isValidPan(pan)).isTrue();
        assertThat(IdentityRules.isValidPan("ABCD1234F")).isFalse();

        String pin = IdentityRules.normalizePincode("560 001");
        assertThat(pin).isEqualTo("560001");
        assertThat(IdentityRules.isValidPincode(pin)).isTrue();
        assertThat(IdentityRules.isValidPincode("060001")).isFalse();

        assertThat(IdentityRules.normalizeEmail(" Test@Example.COM ")).isEqualTo("test@example.com");
        assertThat(IdentityRules.isValidEmail("test@example.com")).isTrue();
        assertThat(IdentityRules.isValidEmail("a@b")).isFalse();
    }

    @Test // U5
    void ageOnBoundary() {
        LocalDate today = LocalDate.of(2026, 12, 17);
        assertThat(IdentityRules.ageOn(LocalDate.of(2008, 12, 17), today)).isEqualTo(18);
        assertThat(IdentityRules.ageOn(LocalDate.of(2008, 12, 18), today)).isEqualTo(17);
    }
}
