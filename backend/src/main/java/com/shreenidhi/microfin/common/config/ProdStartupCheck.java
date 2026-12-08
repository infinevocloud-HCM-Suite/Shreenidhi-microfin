package com.shreenidhi.microfin.common.config;

import com.shreenidhi.microfin.common.web.CorsProperties;
import jakarta.annotation.PostConstruct;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Verifies mandatory production configuration before serving traffic. */
@Configuration
@Profile("prod")
@EnableConfigurationProperties(CorsProperties.class)
public class ProdStartupCheck {

    private final CorsProperties corsProperties;

    public ProdStartupCheck(CorsProperties corsProperties) {
        this.corsProperties = corsProperties;
    }

    @PostConstruct
    void validate() {
        List<String> origins = corsProperties.getAllowedOrigins().stream()
            .filter(origin -> origin != null && !origin.isBlank())
            .map(String::trim)
            .toList();
        if (origins.isEmpty()) {
            throw new IllegalStateException(
                "CORS_ALLOWED_ORIGINS must contain at least one https:// origin when prod profile is active");
        }
        for (String origin : origins) {
            if (!origin.startsWith("https://")) {
                throw new IllegalStateException(
                    "CORS_ALLOWED_ORIGINS must use https:// only in prod profile; invalid origin: " + origin);
            }
        }
    }
}
