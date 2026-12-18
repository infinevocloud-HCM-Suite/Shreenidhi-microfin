package com.shreenidhi.microfin.common.security.token;

import jakarta.annotation.PostConstruct;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Token signing and lifetime settings bound from {@code app.auth.token}. */
@ConfigurationProperties(prefix = "app.auth.token")
public class AccessTokenProperties {

    public static final int MIN_SECRET_BYTES = 32;
    public static final long MIN_ACCESS_MINUTES = 5;
    public static final long MAX_ACCESS_MINUTES = 60;

    private String secret;
    private String issuer = "shreenidhi-microfin";
    private long accessMinutes = 15;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public long getAccessMinutes() {
        return accessMinutes;
    }

    public void setAccessMinutes(long accessMinutes) {
        this.accessMinutes = accessMinutes;
    }

    @PostConstruct
    public void validate() {
        decodedSecretKey();
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("app.auth.token.issuer must not be blank");
        }
        if (accessMinutes < MIN_ACCESS_MINUTES || accessMinutes > MAX_ACCESS_MINUTES) {
            throw new IllegalStateException(
                "app.auth.token.access-minutes must be between "
                    + MIN_ACCESS_MINUTES + " and " + MAX_ACCESS_MINUTES);
        }
    }

    /** Decodes {@code app.auth.token.secret} (base64) and enforces at least 32 key bytes. */
    public SecretKey decodedSecretKey() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                "app.auth.token.secret (APP_JWT_SECRET) is required and must be base64 of at least 32 bytes");
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(secret.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                "app.auth.token.secret (APP_JWT_SECRET) must be valid base64", ex);
        }
        if (raw.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                "app.auth.token.secret (APP_JWT_SECRET) must decode to at least 32 bytes");
        }
        return new SecretKeySpec(raw, "HmacSHA256");
    }
}
