package com.shreenidhi.microfin.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProdStartupCheckTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withUserConfiguration(ProdStartupCheck.class)
        .withPropertyValues("spring.profiles.active=prod");

    @Test
    void failsWhenAllowedOriginsEmptyInProd() {
        contextRunner
            .withPropertyValues("app.cors.allowed-origins=")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("CORS_ALLOWED_ORIGINS");
            });
    }

    @Test
    void failsWhenOriginIsNotHttpsInProd() {
        contextRunner
            .withPropertyValues("app.cors.allowed-origins=http://app.example.test")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("CORS_ALLOWED_ORIGINS")
                    .hasMessageContaining("https://");
            });
    }

    @Test
    void startsWhenAllOriginsAreHttpsInProd() {
        contextRunner
            .withPropertyValues("app.cors.allowed-origins=https://app.example.test")
            .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
