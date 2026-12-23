package com.shreenidhi.microfin.common.web;

import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Configures cross-origin API access for configured web origins only. */
@Configuration
@EnableConfigurationProperties(CorsProperties.class)
public class CorsConfig {

    private static final List<String> ALLOWED_METHODS =
        List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    // X-Client and X-App-Version: sent by T-04/T-30 on every call, incl. the Android app's
    // https://localhost origin (T-30 rule 30).
    private static final List<String> ALLOWED_HEADERS =
        List.of("Authorization", "Content-Type", "X-Request-Id", "Accept-Language", "X-Client", "X-App-Version");
    private static final List<String> EXPOSED_HEADERS = List.of("X-Request-Id");

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> origins = normaliseOrigins(properties.getAllowedOrigins());
        if (origins.isEmpty()) {
            return source;
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(ALLOWED_METHODS);
        config.setAllowedHeaders(ALLOWED_HEADERS);
        config.setExposedHeaders(EXPOSED_HEADERS);
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    static List<String> normaliseOrigins(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        return raw.stream()
            .filter(origin -> origin != null && !origin.isBlank())
            .map(String::trim)
            .toList();
    }
}
