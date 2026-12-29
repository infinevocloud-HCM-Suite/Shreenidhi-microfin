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
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.reports.OnReportDatasource;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.TestSecurityConfig;
import com.shreenidhi.microfin.common.security.WithCurrentUser;
import com.shreenidhi.microfin.ledger.accounts.LoanAccountPermissions;
import com.shreenidhi.microfin.reports.query.ReportJdbc;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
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

    @Autowired
    ReportJdbc reportJdbc;

    @Autowired
    @Qualifier("reportPoolDataSource")
    DataSource reportPoolDataSource;

    @DynamicPropertySource
    static void registerProdProperties(DynamicPropertyRegistry registry) {
        ensureDbUsersInitialized();
        registry.add("DB_HOST", MYSQL::getHost);
        registry.add("spring.datasource.url", () -> jdbcUrl("sn_core", "REQUIRED"));
        registry.add("DB_USER", () -> "sn_app");
        registry.add("DB_PASSWORD", () -> APP_PW);
        registry.add("REPORT_DB_HOST", MYSQL::getHost);
        registry.add("REPORT_DB_USER", () -> "sn_report");
        registry.add("REPORT_DB_PASSWORD", () -> REPORT_PW);
        // T-30 rule 19: the prod app has no FLYWAY_* credentials; the schema is migrated beforehand
        // (ensureDbUsersInitialized) the way caj-flyway-prod does it, as sn_migrate.
        registry.add("CORS_ALLOWED_ORIGINS", () -> "https://app.example.test,https://localhost");
        registry.add("APP_DOWNLOAD_URL", () -> "https://app.example.test/downloads/shreenidhi-finance.apk");
        registry.add("APP_MIN_VERSION_CODE", () -> "1042"); // T-30 I5–I7; only X-Client: APP requests see it
        registry.add("FILE_STORE_SIGNING_KEY", () -> TEST_SIGNING_KEY);
        registry.add("APP_JWT_SECRET", () -> TEST_JWT_SECRET);
    }

    private static synchronized void ensureDbUsersInitialized() {
        if (usersInitialized) {
            return;
        }
        runDbUsersScript();
        migrateAsSnMigrate();
        usersInitialized = true;
    }

    /**
     * Applies every Flyway script as sn_migrate, as the migration job does (T-30 rule 19), including the
     * afterMigrate grants callback that gives sn_app its per-table privileges (app.db.app-user in
     * application-migrate.yml plays the same role in the real job).
     */
    private static void migrateAsSnMigrate() {
        org.flywaydb.core.Flyway.configure()
            .dataSource(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW)
            .schemas("sn_core", "sn_business", "sn_group")
            .defaultSchema("sn_core")
            .createSchemas(true)
            .locations("classpath:db/migration")
            .callbacks(new com.shreenidhi.microfin.common.persistence.AppGrantsFlywayCallback(
                null, "sn_app", "%", false))
            .load()
            .migrate();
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
        // I3: the app context (sn_app) left the history untouched — every row was written by sn_migrate.
        try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_report", REPORT_PW);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE installed_by <> 'sn_migrate'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isZero();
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

    // T-30 I5: an outdated app is refused before login, with CORS headers and no audit row.
    @Test
    void i5OutdatedAppLoginGets426WithCorsAndNoAuditRow() throws Exception {
        long auditRowsBefore = countLoginAuditRows();
        mockMvc.perform(post("/api/auth/login")
                .header("Origin", "https://localhost")
                .header("X-Client", "APP")
                .header("X-App-Version", "1041")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"asha.k\",\"password\":\"secret-pass-1\"}"))
            .andExpect(status().isUpgradeRequired())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost"))
            .andExpect(jsonPath("$.code").value("APP_UPDATE_REQUIRED"))
            .andExpect(jsonPath("$.title").value("App update required"))
            .andExpect(jsonPath("$.minVersionCode").value(1042))
            .andExpect(jsonPath("$.downloadUrl")
                .value("https://app.example.test/downloads/shreenidhi-finance.apk"))
            .andExpect(jsonPath("$.requestId").exists());
        assertThat(countLoginAuditRows()).isEqualTo(auditRowsBefore);
    }

    // T-30 I6: a current app version reaches the login flow (401 BAD_CREDENTIALS, not 426).
    @Test
    void i6CurrentAppVersionReachesLogin() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                .header("Origin", "https://localhost")
                .header("X-Client", "APP")
                .header("X-App-Version", "1042")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"asha.k\",\"password\":\"wrong-pass-999\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    // T-30 I7: the filter refuses before authorisation, even with a valid user and action.
    @Test
    @WithCurrentUser(id = 7, actions = {"test.me"})
    void i7OutdatedAppWithTokenStillGets426() throws Exception {
        mockMvc.perform(get("/api/test/me")
                .header("X-Client", "APP")
                .header("X-App-Version", "1041"))
            .andExpect(status().isUpgradeRequired())
            .andExpect(jsonPath("$.code").value("APP_UPDATE_REQUIRED"));
    }

    private long countLoginAuditRows() throws SQLException {
        try (Connection conn = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_report", REPORT_PW);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM sn_core.login_audit")) {
            rs.next();
            return rs.getLong(1);
        }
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

    // T-26 I12: ReportJdbc uses sn_report (read-only), INSERT fails, and T-21 export runs as sn_report + writes log on primary.
    @Test
    void i12ReportDatasourceRoutesQueriesToSnReportAndRejectsWrites() throws Exception {
        String dbUser = reportJdbc.inSnapshot(() ->
            reportJdbc.queryForObject("SELECT USER()", Map.of(), (rs, rowNum) -> rs.getString(1)));
        assertThat(dbUser).startsWith("sn_report@");

        // ReportJdbc has no write method (rule 18); prove the pool's user is denied writes at the DB.
        assertThatThrownBy(() -> {
            try (Connection c = reportPoolDataSource.getConnection();
                 Statement st = c.createStatement()) {
                st.executeUpdate(
                    "INSERT INTO sn_core.report_download_log (user_id, report_code, loan_type, format, row_count, at, created_at, created_by) "
                        + "VALUES (1, 'LOAN_REPORT', 'BUSINESS', 'SCREEN', 0, NOW(3), NOW(3), 1)");
            }
        }).isInstanceOf(SQLException.class);

        Authentication exportAuth = AccessAuthentications.from(
            new AccessClaims(1L, LoanType.BUSINESS, Set.of(1L), Map.of(
                LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL,
                LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL)),
            "admin", "Admin");

        long snReportSelectsBeforeList = countSnReportSelects();
        mockMvc.perform(get("/api/loans")
                .with(SecurityMockMvcRequestPostProcessors.authentication(exportAuth)))
            .andExpect(status().isOk());
        long snReportSelectsAfterList = countSnReportSelects();
        assertThat(snReportSelectsAfterList).isEqualTo(snReportSelectsBeforeList);

        mockMvc.perform(get("/api/loans/export").param("format", "XLSX")
                .with(SecurityMockMvcRequestPostProcessors.authentication(exportAuth)))
            .andExpect(status().isOk());
        long snReportSelectsAfterExport = countSnReportSelects();
        assertThat(snReportSelectsAfterExport).isGreaterThan(snReportSelectsAfterList);

        String loggedUser = reportJdbc.inSnapshot(() ->
            reportJdbc.queryForObject(
                "SELECT report_code FROM sn_core.report_download_log ORDER BY id DESC LIMIT 1",
                Map.of(),
                (rs, rowNum) -> rs.getString(1)));
        assertThat(loggedUser).isEqualTo("LOAN_ACCOUNTS");

        try (Connection mig = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), "sn_migrate", MIGRATE_PW);
             Statement st = mig.createStatement()) {
            st.executeUpdate("DELETE FROM sn_core.report_download_log WHERE report_code = 'LOAN_ACCOUNTS'");
        }
    }

    private long countSnReportSelects() throws SQLException {
        try (Connection root = DriverManager.getConnection(jdbcUrl("sn_core", "REQUIRED"), MYSQL.getUsername(), MYSQL.getPassword());
             Statement st = root.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COALESCE(SUM(COUNT_STAR), 0) FROM performance_schema.events_statements_summary_by_user_by_event_name "
                     + "WHERE USER = 'sn_report' AND EVENT_NAME = 'statement/sql/select'")) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
