package com.shreenidhi.microfin;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

/**
 * Generates an ephemeral per-JVM 48-byte HS256 JWT signing secret for {@code test}-profile Spring contexts
 * whenever {@code app.auth.token.secret} is not explicitly supplied (spec T-01 §5: no committed test key).
 */
public class TestJwtSecretInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final String EPHEMERAL_SECRET = generateSecret();

    private static String generateSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        ConfigurableEnvironment env = context.getEnvironment();
        if (!env.acceptsProfiles(Profiles.of("test"))) {
            return;
        }
        if ("true".equalsIgnoreCase(env.getProperty("test.require-explicit-jwt-secret"))) {
            return;
        }
        String existing = env.getProperty("app.auth.token.secret");
        if (existing == null || existing.isBlank()) {
            env.getPropertySources().addFirst(
                new MapPropertySource("ephemeralTestJwtSecret", Map.of("app.auth.token.secret", EPHEMERAL_SECRET)));
        }
    }
}
