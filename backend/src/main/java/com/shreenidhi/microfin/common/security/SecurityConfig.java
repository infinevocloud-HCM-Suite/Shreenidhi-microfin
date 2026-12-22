package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenFilter;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * Stateless JWT API security (T-00, T-01).
 * Every endpoint except {@link PublicEndpoints#PATHS} and actuator health/info requires a valid token
 * and {@code @PreAuthorize("hasAuthority('<ACTION_CODE>')")}.
 */
@Configuration
@EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(
        HttpSecurity http,
        ProblemAuthEntryPoint authEntryPoint,
        ProblemAccessDeniedHandler accessDeniedHandler,
        AccessTokenCodec accessTokenCodec,
        ObjectProvider<SessionGuard> sessionGuardProvider
    ) throws Exception {
        AccessTokenFilter accessTokenFilter = new AccessTokenFilter(
            accessTokenCodec, authEntryPoint, sessionGuardProvider.getIfAvailable());
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .httpBasic(b -> b.disable())
            .formLogin(f -> f.disable())
            .headers(headers -> headers.addHeaderWriter((request, response) -> {
                String uri = request.getRequestURI();
                if (uri != null && uri.startsWith("/api/auth/")) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                }
            }))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(authEntryPoint)
                .accessDeniedHandler(accessDeniedHandler))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.POST, PublicEndpoints.PATHS.toArray(String[]::new)).permitAll()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll())
            .addFilterBefore(accessTokenFilter, AuthorizationFilter.class);
        return http.build();
    }
}
