package com.shreenidhi.microfin.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.MicrofinApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * T-30 tests I1, I2, I4 (rule 19): the Flyway job boots the app as {@code prod,migrate} with no web
 * port, migrates as {@code sn_migrate}, logs what the pipeline's verdict needs, and exits; the prod
 * profile tolerates a future migration row (rollback case).
 */
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MigrateProfileIntegrationTest {

    private static final String MIGRATE_PW = "Mig-" + UUID.randomUUID();
    private static final String APP_PW = "App-" + UUID.randomUUID();
    private static final String REPORT_PW = "Rep-" + UUID.randomUUID();

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
        .withDatabaseName("sn_core")
        .withUsername("root")
        .withStartupTimeout(Duration.ofMinutes(5))
        .withCommand(
            "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_0900_ai_ci",
            "--lower-case-table-names=1",
            "--default-time-zone=+05:30");

    private static volatile boolean usersInitialized;

    private static synchronized void ensureDbUsersInitialized() {
        if (usersInitialized) {
            return;
        }
        String sql = readDbUsersSql();
        try (Connection conn = DriverManager.getConnection(
            jdbcUrl("sn_core", "PREFERRED"), MYSQL.getUsername(), MYSQL.getPassword())) {
            try (PreparedStatement setVars = conn.prepareStatement("SET @migrate_pw = ?, @app_pw = ?, @report_pw = ?")) {
                setVars.setString(1, MIGRATE_PW);
                setVars.setString(2, APP_PW);
                setVars.setString(3, REPORT_PW);
                setVars.execute();
            }
            for (String stmt : splitSqlStatements(sql)) {
                try (Statement st = conn.createStatement()) {
                    st.execute(stmt);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to run db-users.sql against Testcontainers MySQL", ex);
        }
        usersInitialized = true;
    }

    private static String readDbUsersSql() {
        Path fromBackend = Path.of("..", "infra", "azure", "sql", "db-users.sql");
        Path path = Files.exists(fromBackend) ? fromBackend : Path.of("infra", "azure", "sql", "db-users.sql");
        try {
            return Files.readString(path);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read db-users.sql at " + path, ex);
        }
    }

    private static String[] splitSqlStatements(String rawSql) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : rawSql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--") && !trimmed.isEmpty()) {
                cleaned.append(line).append('\n');
            }
        }
        return Arrays.stream(cleaned.toString().split(";"))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toArray(String[]::new);
    }

    private static String jdbcUrl(String schema, String sslMode) {
        return String.format(
            "jdbc:mysql://%s:%d/%s?sslMode=%s&serverTimezone=Asia/Kolkata",
            MYSQL.getHost(), MYSQL.getMappedPort(3306), schema, sslMode);
    }

    /** Boots the app exactly as caj-flyway-prod does: prod,migrate, connecting as sn_migrate. */
    private static ConfigurableApplicationContext runMigrateJob() {
        ensureDbUsersInitialized();
        // command-line args: highest precedence, so they beat application-prod.yml's :3306 URL
        return new SpringApplicationBuilder(MicrofinApplication.class)
            .profiles("prod", "migrate")
            .run(
                "--spring.datasource.url=" + jdbcUrl("sn_core", "REQUIRED"),
                "--DB_HOST=" + MYSQL.getHost(),
                "--DB_USER=sn_migrate",
                "--DB_PASSWORD=" + MIGRATE_PW,
                "--FLYWAY_USER=sn_migrate",
                "--FLYWAY_PASSWORD=" + MIGRATE_PW,
                "--app.migrate.exit-jvm=false");
    }

    @Test
    @Order(1)
    void i1MigrateJobAppliesAllScriptsWithoutWebOrJobs(CapturedOutput output) throws Exception {
        // Boot re-initialises Logback, so stdout capture (not a logback appender) is the reliable tap.
        ConfigurableApplicationContext ctx = runMigrateJob();

        // MigrationRunner closed the context (exit code path); no web server existed
        assertThat(ctx.isActive()).isFalse();
        assertThat(output.getAll()).doesNotContain("Tomcat started on port");

        // the pipeline's verdict evidence (rule 10.5 case A)
        assertThat(output.getAll()).contains("Successfully applied");
        assertThat(output.getAll()).contains("Current version of schema");

        try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_report", REPORT_PW);
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                "SELECT DISTINCT installed_by FROM sn_core.flyway_schema_history WHERE installed_rank > 0")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("sn_migrate");
                assertThat(rs.next()).isFalse();
            }
            // no scheduled job ran in the migration job (SchedulingConfig is @Profile("!migrate"))
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM sn_core.job_run_log")) {
                rs.next();
                assertThat(rs.getLong(1)).isZero();
            }
        }
    }

    @Test
    @Order(2)
    void i2SecondRunValidatesAndReportsUpToDate(CapturedOutput output) {
        runMigrateJob();

        assertThat(output.getAll()).contains("Successfully validated");
        assertThat(output.getAll()).containsAnyOf("is up to date", "No migration necessary");
        assertThat(output.getAll()).contains("Current version of schema");
    }

    @Test
    @Order(3)
    void i4ProdToleratesFutureMigrationRow() throws Exception {
        // a rollback leaves a newer release's history row behind (rule 19: ignore-migration-patterns *:future)
        try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW);
             Statement st = conn.createStatement()) {
            st.executeUpdate(
                "INSERT INTO sn_core.flyway_schema_history "
                    + "(installed_rank, version, description, type, script, checksum, installed_by, execution_time, success) "
                    + "SELECT MAX(installed_rank) + 1, '999', 'T-30 future probe', 'SQL', 'V999__t30_future_probe.sql', 0, "
                    + "'sn_migrate', 1, 1 FROM sn_core.flyway_schema_history");
        }
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(MicrofinApplication.class)
            .profiles("prod")
            .run(
                "--spring.datasource.url=" + jdbcUrl("sn_core", "REQUIRED"),
                "--DB_HOST=" + MYSQL.getHost(),
                "--DB_USER=sn_app",
                "--DB_PASSWORD=" + APP_PW,
                "--REPORT_DB_HOST=" + MYSQL.getHost(),
                "--REPORT_DB_USER=sn_report",
                "--REPORT_DB_PASSWORD=" + REPORT_PW,
                "--spring.flyway.enabled=true",
                "--FLYWAY_USER=sn_migrate",
                "--FLYWAY_PASSWORD=" + MIGRATE_PW,
                "--CORS_ALLOWED_ORIGINS=https://app.example.test",
                "--APP_DOWNLOAD_URL=https://app.example.test/downloads/shreenidhi-finance.apk",
                "--FILE_STORE_SIGNING_KEY=" + UUID.randomUUID() + "-" + UUID.randomUUID(),
                "--APP_JWT_SECRET=" + java.util.Base64.getEncoder()
                    .encodeToString("prod-profile-test-placeholder-no-tokens-issued-here".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "--server.port=0")) {
            assertThat(ctx.isActive()).isTrue();
        } finally {
            try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW);
                 Statement st = conn.createStatement()) {
                st.executeUpdate("DELETE FROM sn_core.flyway_schema_history WHERE version = '999'");
            }
        }
    }
}
