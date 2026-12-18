package com.shreenidhi.microfin.core.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Generates opaque 256-bit refresh tokens and computes their SHA-256 hex digest (T-04 rule 3). */
public final class RefreshTokens {

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private RefreshTokens() {
    }

    public static NewToken generate() {
        byte[] raw = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(raw);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        return new NewToken(value, hash(value));
    }

    public static String hash(String value) {
        if (value == null) {
            throw new IllegalArgumentException("refresh token value must not be null");
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    /** Newly minted plaintext token (returned once) paired with its SHA-256 hex hash (stored). */
    public record NewToken(String value, String hash) {
    }
}
