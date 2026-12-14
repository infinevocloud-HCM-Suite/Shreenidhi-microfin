package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link LinkSignature} (T-25 U7). */
class LinkSignatureTest {

    @Test
    void signsAndVerifiesConstantTimeRejectsTamperedKeyExpOrSig() {
        LinkSignature signer = new LinkSignature(
            "unit-test-signing-key-at-least-32-bytes".getBytes(StandardCharsets.UTF_8));
        String key = "customer_document/2026/12/123e4567-e89b-12d3-a456-426614174000.pdf";
        long exp = 1_800_000_000L;

        String sig = signer.sign(key, exp);
        assertThat(signer.verify(key, exp, sig)).isTrue();

        assertThat(signer.verify(
            "customer_document/2026/12/123e4567-e89b-12d3-a456-426614174001.pdf", exp, sig)).isFalse();
        assertThat(signer.verify(key, exp + 1, sig)).isFalse();
        assertThat(signer.verify(key, exp, "0".repeat(sig.length()))).isFalse();
        assertThat(signer.verify(null, exp, sig)).isFalse();
        assertThat(signer.verify(key, exp, null)).isFalse();
    }
}
