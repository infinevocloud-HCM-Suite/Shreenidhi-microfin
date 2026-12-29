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
            .withPropertyValues(
                "app.cors.allowed-origins=https://app.example.test",
                "app.android.download-url=https://app.example.test/downloads/shreenidhi-finance.apk",
                "app.reports.datasource.host=mysql.example.test",
                "app.reports.datasource.user=sn_report",
                "app.reports.datasource.password=test-only-secret")
            .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void failsWhenReportDbCredentialsBlankInProd() {
        contextRunner
            .withPropertyValues(
                "app.cors.allowed-origins=https://app.example.test",
                "app.android.download-url=https://app.example.test/downloads/shreenidhi-finance.apk",
                "app.reports.datasource.host=mysql.example.test",
                "app.reports.datasource.user=",
                "app.reports.datasource.password=")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("REPORT_DB_USER");
            });
    }

    @Test
    void failsWhenReportDbHostBlankInProd() {
        contextRunner
            .withPropertyValues(
                "app.cors.allowed-origins=https://app.example.test",
                "app.android.download-url=https://app.example.test/downloads/shreenidhi-finance.apk",
                "app.reports.datasource.host=")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("REPORT_DB_HOST");
            });
    }

    // T-30 U4: APP_DOWNLOAD_URL is mandatory in prod, except in the migration job.
    @Test
    void failsWhenDownloadUrlEmptyInProd() {
        contextRunner
            .withPropertyValues("app.cors.allowed-origins=https://app.example.test")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("APP_DOWNLOAD_URL");
            });
    }

    @Test
    void failsWhenDownloadUrlIsNotHttpsInProd() {
        contextRunner
            .withPropertyValues(
                "app.cors.allowed-origins=https://app.example.test",
                "app.android.download-url=http://app.example.test/downloads/shreenidhi-finance.apk")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .rootCause()
                    .hasMessageContaining("APP_DOWNLOAD_URL")
                    .hasMessageContaining("https://");
            });
    }

    @Test
    void migrateProfileStartsWithoutDownloadUrl() {
        new ApplicationContextRunner()
            .withUserConfiguration(ProdStartupCheck.class)
            .withPropertyValues(
                "spring.profiles.active=prod,migrate",
                "app.cors.allowed-origins=https://app.example.test")
            .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
