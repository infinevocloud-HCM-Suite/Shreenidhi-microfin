package com.shreenidhi.microfin.common.config;

import com.shreenidhi.microfin.common.persistence.ReportDatasourceProperties;
import com.shreenidhi.microfin.common.web.CorsProperties;
import com.shreenidhi.microfin.core.auth.AppVersionProperties;
import jakarta.annotation.PostConstruct;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Verifies mandatory production configuration before serving traffic. */
@Configuration
@Profile("prod")
@EnableConfigurationProperties({
    CorsProperties.class, AppVersionProperties.class, ReportDatasourceProperties.class
})
public class ProdStartupCheck {

    private final CorsProperties corsProperties;
    private final AppVersionProperties appVersionProperties;
    private final ReportDatasourceProperties reportDatasourceProperties;
    private final Environment environment;

    public ProdStartupCheck(
        CorsProperties corsProperties,
        AppVersionProperties appVersionProperties,
        ReportDatasourceProperties reportDatasourceProperties,
        Environment environment
    ) {
        this.corsProperties = corsProperties;
        this.appVersionProperties = appVersionProperties;
        this.reportDatasourceProperties = reportDatasourceProperties;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        // T-30 rule 19: the Flyway migration job (prod,migrate) serves no requests — CORS and the
        // APK download URL are meaningless there, and caj-flyway-prod's env does not carry them.
        if (environment.acceptsProfiles(Profiles.of("migrate"))) {
            return;
        }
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
        // T-30 rule 23 (U4): the migration job runs without a download URL; the serving app never does.
        String downloadUrl = appVersionProperties.getDownloadUrl();
        if (downloadUrl == null || downloadUrl.isBlank()) {
            throw new IllegalStateException(
                "APP_DOWNLOAD_URL must be set when prod profile is active");
        }
        if (!downloadUrl.startsWith("https://")) {
            throw new IllegalStateException(
                "APP_DOWNLOAD_URL must use https://; invalid value: " + downloadUrl);
        }
        String reportHost = reportDatasourceProperties.getHost();
        if (reportHost == null || reportHost.isBlank()) {
            throw new IllegalStateException(
                "REPORT_DB_HOST must be set when prod profile is active");
        }
        String reportUser = reportDatasourceProperties.getUser();
        String reportPassword = reportDatasourceProperties.getPassword();
        if (reportUser == null || reportUser.isBlank() || reportPassword == null || reportPassword.isEmpty()) {
            throw new IllegalStateException(
                "REPORT_DB_USER and REPORT_DB_PASSWORD must be set when prod profile is active");
        }
    }
}
