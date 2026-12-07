package com.shreenidhi.microfin.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MaskTest {

    @Test
    void masksLegacyExamples() {
        assertThat(Mask.aadhaar("123456789012")).isEqualTo("•••• •••• 9012");
        assertThat(Mask.aadhaar("1234 5678 9012")).isEqualTo("•••• •••• 9012");
        assertThat(Mask.aadhaar("1234-5678-9012")).isEqualTo("•••• •••• 9012");
        assertThat(Mask.pan("ABCDE1234F")).isEqualTo("••••••234F");
        assertThat(Mask.phone("9876543210")).isEqualTo("••••••3210");
        assertThat(Mask.last4("12345678")).isEqualTo("••••5678");
        // legacy MaskUtil.last4 groups any 12-digit value; a PAN through aadhaar() is not grouped
        assertThat(Mask.last4("123456789012")).isEqualTo("•••• •••• 9012");
        assertThat(Mask.aadhaar("ABCDE1234F")).isEqualTo("••••••234F");
    }

    @Test
    void returnsNullForNullBlankShortOrAlreadyMasked() {
        assertThat(Mask.aadhaar(null)).isNull();
        assertThat(Mask.aadhaar("   ")).isNull();
        assertThat(Mask.aadhaar("1234")).isNull();
        assertThat(Mask.aadhaar("•••• •••• 9012")).isNull();
        assertThat(Mask.pan("ABCD")).isNull();
        assertThat(Mask.phone("9876")).isNull();
        assertThat(Mask.last4("")).isNull();
        assertThat(Mask.last4("12-34")).isNull();
    }
}

