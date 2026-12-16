package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.time.AppTime;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class LocalFileStoreTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-07T07:00:00Z"), AppTime.IST);
    private static final String VALID_KEY = "0123456789abcdef0123456789abcdef";

    @TempDir
    Path tempDir;

    @Test
    void putsGetsDeletesAndSignsLinks() throws Exception {
        LocalFileStore store = storeWith("test");
        byte[] payload = "hello-document".getBytes(StandardCharsets.UTF_8);

        StoredFile stored = store.put(
            FileCategory.CUSTOMER_DOCUMENT,
            "KycDoc.PDF",
            "application/pdf",
            new ByteArrayInputStream(payload),
            payload.length
        );

        assertThat(stored.key()).matches("^customer_document/2026/12/[0-9a-f-]{36}\\.pdf$");
        assertThat(stored.size()).isEqualTo(payload.length);
        assertThat(stored.sha256()).hasSize(64);
        assertThat(store.exists(stored.key())).isTrue();

        try (InputStream in = store.get(stored.key())) {
            assertThat(in.readAllBytes()).isEqualTo(payload);
        }

        URI link = store.viewLink(stored.key(), Duration.ofMinutes(15), 7L);
        assertThat(link.toString()).startsWith("/api/files/view?").contains("exp=").contains("sig=");

        Map<String, String> params = parseQuery(link.getRawQuery());
        long exp = Long.parseLong(params.get("exp"));
        assertThat(store.verifySignature(stored.key(), exp, 7L, params.get("sig"))).isTrue();
        assertThat(store.verifySignature(stored.key(), exp + 1, 7L, params.get("sig"))).isFalse();
        assertThat(store.verifySignature(stored.key(), exp, 8L, params.get("sig"))).isFalse();

        store.delete(stored.key());
        assertThat(store.exists(stored.key())).isFalse();
        assertThatThrownBy(() -> store.get(stored.key())).isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectsTraversalAndBadKeys() {
        LocalFileStore store = storeWith("test");

        assertThatThrownBy(() -> store.get("../secret.txt"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.exists("customer_document/2026/12/not-a-uuid.pdf"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.delete("customer_document/2026/12/../abc.pdf"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failsStartupInProdWithoutSigningKey() {
        FileStoreProperties props = new FileStoreProperties();
        props.setDir(tempDir);
        props.setSigningKey("short");
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> new LocalFileStore(props, env, FIXED_CLOCK))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("FILE_STORE_SIGNING_KEY");
    }

    private LocalFileStore storeWith(String profile) {
        FileStoreProperties props = new FileStoreProperties();
        props.setDir(tempDir);
        props.setSigningKey(VALID_KEY);
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profile);
        return new LocalFileStore(props, env, FIXED_CLOCK);
    }

    private static java.util.Map<String, String> parseQuery(String query) {
        return Arrays.stream(query.split("&"))
            .map(p -> p.split("=", 2))
            .collect(java.util.stream.Collectors.toMap(a -> a[0], a -> a[1]));
    }
}
