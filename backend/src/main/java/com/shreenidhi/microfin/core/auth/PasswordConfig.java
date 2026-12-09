package com.shreenidhi.microfin.core.auth;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Password hashing bean and timing-equalization dummy hash (T-01 rules 3, 14). */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class PasswordConfig {

    private static final int BCRYPT_STRENGTH = 12;

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(BCRYPT_STRENGTH);
    }

    @Bean
    String dummyPasswordHash(PasswordEncoder passwordEncoder) {
        return passwordEncoder.encode("shreenidhi-dummy-timing-equalizer");
    }
}
