package com.shreenidhi.microfin.common.files;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** HMAC-SHA256 signer and constant-time verifier for short-lived file view links (T-25 rule 10). */
@Component
@EnableConfigurationProperties(FileStoreProperties.class)
public class LinkSignature {

    public static final Pattern VALID_KEY = Pattern.compile(
        "^[a-z_]+/\\d{4}/\\d{2}/[0-9a-f-]{36}(\\.[a-z0-9]{1,8})?$");

    private static final Logger log = LoggerFactory.getLogger(LinkSignature.class);
    private static final String DEV_FALLBACK_KEY = "dev-only-file-signing-key-min-32-bytes";
    private static final int MIN_SIGNING_KEY_CHARS = 32;
    private static final HexFormat HEX = HexFormat.of();

    private final byte[] signingKeyBytes;

    @Autowired
    public LinkSignature(FileStoreProperties properties, Environment environment) {
        this(resolveSigningKey(properties.getSigningKey(), environment).getBytes(StandardCharsets.UTF_8));
    }

    public LinkSignature(byte[] signingKeyBytes) {
        if (signingKeyBytes == null || signingKeyBytes.length == 0) {
            throw new IllegalArgumentException("signingKeyBytes must not be empty");
        }
        this.signingKeyBytes = signingKeyBytes.clone();
    }

    public static LinkSignature fromProperties(FileStoreProperties properties, Environment environment) {
        return new LinkSignature(properties, environment);
    }

    private static String resolveSigningKey(String configured, Environment environment) {
        if (configured != null && configured.length() >= MIN_SIGNING_KEY_CHARS) {
            return configured;
        }
        if (environment.acceptsProfiles(Profiles.of("dev", "test"))) {
            log.warn("FILE_STORE_SIGNING_KEY is missing or shorter than {} chars; using dev/test fallback key",
                MIN_SIGNING_KEY_CHARS);
            return DEV_FALLBACK_KEY;
        }
        throw new IllegalStateException(
            "FILE_STORE_SIGNING_KEY must be set and at least 32 characters outside dev/test profiles");
    }

    /**
     * Computes the hex HMAC-SHA256 signature for {@code key + ":" + exp + ":" + userId}. The user id binds the
     * link to the user it was issued for, so a copied URL does not open for anyone else (owner review 2026-12-16).
     */
    public String sign(String key, long exp, long userId) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid file key format");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKeyBytes, "HmacSHA256"));
            byte[] raw = mac.doFinal((key + ":" + exp + ":" + userId).getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(raw);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to sign file link", ex);
        }
    }

    /**
     * Constant-time signature verification for the opening user, without checking expiry (caller checks
     * expiry afterwards).
     */
    public boolean verify(String key, long exp, long userId, String sig) {
        if (key == null || sig == null || !VALID_KEY.matcher(key).matches()) {
            return false;
        }
        String expected = sign(key, exp, userId);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            sig.getBytes(StandardCharsets.UTF_8));
    }
}
