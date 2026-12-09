package com.shreenidhi.microfin_auth_fixtures;

import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.AccessTokenProperties;
import com.shreenidhi.microfin.common.time.ClockConfig;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

/** Minimal startup app in a separate package so SpringBootTest never picks it up as a root configuration. */
@SpringBootConfiguration
@EnableConfigurationProperties(AccessTokenProperties.class)
@Import({ClockConfig.class, AccessTokenCodec.class})
public class MissingSecretStartupApp {
}
