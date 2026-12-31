package com.shreenidhi.microfin.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link PhoneMasker} (T-48 U1). */
class PhoneMaskerTest {

    @Test
    void normalizesValidIndianMobileFormats() {
        assertThat(PhoneMasker.normalizeIndianMobile("9876543210")).contains("+919876543210");
        assertThat(PhoneMasker.normalizeIndianMobile("+91 98765-43210")).contains("+919876543210");
        assertThat(PhoneMasker.normalizeIndianMobile("09876543210")).contains("+919876543210");
        assertThat(PhoneMasker.normalizeIndianMobile("919876543210")).contains("+919876543210");
        assertThat(PhoneMasker.normalizeIndianMobile(" (+91) 60000-12345 ")).contains("+916000012345");
    }

    @Test
    void rejectsInvalidPhoneNumbers() {
        assertThat(PhoneMasker.normalizeIndianMobile(null)).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("")).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("12345")).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("5876543210")).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("98765abcde")).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("91987654321")).isEmpty();
        assertThat(PhoneMasker.normalizeIndianMobile("98+76543210")).isEmpty();
    }

    @Test
    void masksPhoneKeepingLastFourDigitsOnly() {
        assertThat(PhoneMasker.mask("+919876543210")).isEqualTo("******3210");
        assertThat(PhoneMasker.mask("98765-43210")).isEqualTo("******3210");
        assertThat(PhoneMasker.mask("123")).isEqualTo("******123");
        assertThat(PhoneMasker.mask(null)).isEqualTo("******");
    }
}
