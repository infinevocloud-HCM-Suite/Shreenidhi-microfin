package com.shreenidhi.microfin.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.common.security.TestSecurityConfig;
import com.shreenidhi.microfin.common.security.WithCurrentUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.filter.AbstractRequestLoggingFilter;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("prod")
class ProdProfileIntegrationTest {

    private static final String MIGRATE_PW = "Mig-" + UUID.randomUUID();
    private static final String APP_PW = "App-" + UUID.randomUUID();
    private static final String REPORT_PW = "Rep-" + UUID.randomUUID();
    private static final String TEST_SIGNING_KEY = UUID.randomUUID() + "-" + UUID.randomUUID();
    private static final String TEST_JWT_SECRET = generateJwtSecret();

    private static String generateJwtSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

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

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ApplicationContext applicationContext;

    @DynamicPropertySource
    static void registerProdProperties(DynamicPropertyRegistry registry) {
        ensureDbUsersInitialized();
        registry.add("DB_HOST", MYSQL::getHost);
        registry.add("spring.datasource.url", () -> jdbcUrl("sn_core", "REQUIRED"));
        registry.add("DB_USER", () -> "sn_app");
        registry.add("DB_PASSWORD", () -> APP_PW);
        registry.add("FLYWAY_USER", () -> "sn_migrate");
        registry.add("FLYWAY_PASSWORD", () -> MIGRATE_PW);
        registry.add("CORS_ALLOWED_ORIGINS", () -> "https://app.example.test");
        registry.add("FILE_STORE_SIGNING_KEY", () -> TEST_SIGNING_KEY);
        registry.add("APP_JWT_SECRET", () -> TEST_JWT_SECRET);
    }

    private static synchronized void ensureDbUsersInitialized() {
        if (usersInitialized) {
            return;
        }
        runDbUsersScript();
        usersInitialized = true;
    }

    private static void runDbUsersScript() {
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

    @Test
    void i1ProdContextStartsFlywayRunsAsMigrateAndReadinessHidesDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.components").doesNotExist());

        try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_report", REPORT_PW);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT installed_by FROM sn_core.flyway_schema_history ORDER BY installed_rank DESC LIMIT 1")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("sn_migrate");
        }
    }

    @Test
    void i2DbUsersScriptEnforcesLeastPrivilegeSslAndIdempotency() throws Exception {
        // Re-running db-users.sql must succeed idempotently
        runDbUsersScript();

        // Non-TLS connection must be refused for REQUIRE SSL users
        assertThatThrownBy(() -> DriverManager.getConnection(jdbcUrl("sn_core", "DISABLED"), "sn_app", APP_PW))
            .isInstanceOf(SQLException.class);

        // sn_migrate can create tables in all three schemas, but cannot create a new database
        try (Connection mig = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW);
             Statement st = mig.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS sn_core.t28_probe (id INT PRIMARY KEY, val VARCHAR(20))");
            st.execute("CREATE TABLE IF NOT EXISTS sn_business.t28_probe (id INT PRIMARY KEY)");
            st.execute("CREATE TABLE IF NOT EXISTS sn_group.t28_probe (id INT PRIMARY KEY)");
            assertThatThrownBy(() -> st.execute("CREATE DATABASE other_t28_db")).isInstanceOf(SQLException.class);
        }

        // sn_app can write allowlisted mutable tables, cannot write unlisted/flyway tables, and cannot DDL
        try (Connection app = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_app", APP_PW);
             Statement st = app.createStatement()) {
            st.executeUpdate("DELETE FROM sn_core.job_run_log WHERE job_name = 't28-probe'");
            st.executeUpdate(
                "INSERT INTO sn_core.job_run_log (job_name, run_date, status, started_at, attempts, created_at, created_by) "
                    + "VALUES ('t28-probe', '2026-01-01', 'RUNNING', NOW(3), 1, NOW(3), 1)");
            st.executeUpdate("UPDATE sn_core.job_run_log SET status = 'SUCCESS' WHERE job_name = 't28-probe'");
            assertThatThrownBy(() -> st.executeUpdate("INSERT INTO sn_core.t28_probe (id, val) VALUES (1, 'a')"))
                .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.execute("CREATE TABLE sn_core.t28_denied (id INT)"))
                .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.execute("DROP TABLE sn_core.t28_probe")).isInstanceOf(SQLException.class);
        }

        // sn_report can SELECT, but cannot INSERT or CREATE TABLE
        try (Connection rep = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_report", REPORT_PW);
             Statement st = rep.createStatement();
             ResultSet rs = st.executeQuery("SELECT status FROM sn_core.job_run_log WHERE job_name = 't28-probe'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("SUCCESS");
            assertThatThrownBy(() -> st.executeUpdate("INSERT INTO sn_core.t28_probe (id, val) VALUES (2, 'c')"))
                .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> st.execute("CREATE TABLE sn_core.t28_rep_denied (id INT)"))
                .isInstanceOf(SQLException.class);
        }

        try (Connection app = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_app", APP_PW);
             Statement st = app.createStatement()) {
            st.executeUpdate("DELETE FROM sn_core.job_run_log WHERE job_name = 't28-probe'");
        }

        // Cleanup probe tables as sn_migrate
        try (Connection mig = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW);
             Statement st = mig.createStatement()) {
            st.execute("DROP TABLE sn_core.t28_probe");
            st.execute("DROP TABLE sn_business.t28_probe");
            st.execute("DROP TABLE sn_group.t28_probe");
        }
    }

    @Test
    @WithCurrentUser(id = 7, actions = {"test.me"})
    void i3CorsPreflightAndAuthorizedGetEmitAllowOriginHeader() throws Exception {
        mockMvc.perform(options("/api/test/me")
                .header("Origin", "https://app.example.test")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization, X-Request-Id"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.test"));

        mockMvc.perform(get("/api/test/me")
                .header("Origin", "https://app.example.test"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.test"));
    }

    @Test
    void i3PreflightOnProductionChainPassesWithoutToken() throws Exception {
        // Production SecurityConfig chain (not the test-only /api/test/** chain), no user and no token.
        mockMvc.perform(options("/api/business/customers")
                .header("Origin", "https://app.example.test")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization, X-Request-Id"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.test"));

        mockMvc.perform(options("/api/business/customers")
                .header("Origin", "https://evil.example.test")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void i3UnauthenticatedGetStillIncludesCorsHeadersOn401() throws Exception {
        mockMvc.perform(get("/api/test/me")
                .header("Origin", "https://app.example.test"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.test"))
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @WithCurrentUser(actions = {"test.validate"})
    void i4NoRequestLoggingFilterAndNoRequestBodyLoggedInProd() throws Exception {
        assertThat(applicationContext.getBeansOfType(AbstractRequestLoggingFilter.class)).isEmpty();

        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);

        try {
            mockMvc.perform(post("/api/test/validate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"amount": 100.00, "reference": "9876543210"}
                        """))
                .andExpect(status().isOk());

            assertThat(appender.list)
                .noneSatisfy(event -> assertThat(event.getFormattedMessage()).contains("9876543210"));
        } finally {
            root.detachAppender(appender);
        }
    }
}
