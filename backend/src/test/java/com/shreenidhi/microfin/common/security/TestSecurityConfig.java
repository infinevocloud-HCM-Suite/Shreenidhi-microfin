package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenFilter;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/** Test-only filter chain exposing {@code /api/test/**} to authenticated users so {@code @PreAuthorize} runs. */
@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfig {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain testEndpointsSecurity(
        HttpSecurity http,
        ProblemAuthEntryPoint authEntryPoint,
        ProblemAccessDeniedHandler accessDeniedHandler,
        AccessTokenCodec accessTokenCodec,
        ObjectProvider<SessionGuard> sessionGuardProvider,
        ObjectProvider<com.shreenidhi.microfin.core.auth.AppVersionProperties> appVersionPropertiesProvider,
        ObjectProvider<tools.jackson.databind.json.JsonMapper> jsonMapperProvider
    ) throws Exception {
        AccessTokenFilter accessTokenFilter = new AccessTokenFilter(
            accessTokenCodec, authEntryPoint, sessionGuardProvider.getIfAvailable());
        // Mirror production SecurityConfig: the app-version filter runs before token authentication
        // on this chain too, so T-30 I7 exercises the real order on /api/test/**. Slices without the
        // properties bean fall back to defaults (min 0 = filter passes everything).
        var appVersionFilter = new com.shreenidhi.microfin.core.auth.AppVersionFilter(
            appVersionPropertiesProvider.getIfAvailable(com.shreenidhi.microfin.core.auth.AppVersionProperties::new),
            jsonMapperProvider.getIfAvailable(() -> tools.jackson.databind.json.JsonMapper.builder().build()));
        http
            .securityMatcher("/api/test/**")
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .httpBasic(b -> b.disable())
            .formLogin(f -> f.disable())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(authEntryPoint)
                .accessDeniedHandler(accessDeniedHandler))
            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
            .addFilterBefore(accessTokenFilter, AuthorizationFilter.class)
            .addFilterBefore(appVersionFilter, AccessTokenFilter.class);
        return http.build();
    }
}

