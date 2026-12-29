package com.shreenidhi.microfin.common.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.MicrofinApplication;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.migration.MigrationFileSupport.DownloadResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * End-to-end Testcontainers tests for T-29 Part B ({@code 06-files}, I6–I10, rules 13 and 17)
 * using an embedded loopback HTTP server and 100% synthetic data.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FileMigrationIntegrationTest {

    private static final String MIGRATE_PW = "mig-" + UUID.randomUUID();
    private static final String APP_PW = "app-" + UUID.randomUUID();
    private static final String JWT_SECRET = java.util.Base64.getEncoder().encodeToString(
        ("test-jwt-secret-" + UUID.randomUUID() + "-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
    private static final String SIGNING_KEY = "test-sign-" + UUID.randomUUID();
    private static final String SECRET_PATH_TOKEN = "secret-bucket-9911";
    private static final String SECRET_NAME_TOKEN = "secret_orig_name_8822";

    private static final byte[] SAMPLE_JPEG = new byte[]{
        (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
        0x00, 0x10, 'J', 'F', 'I', 'F', 0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00
    };
    private static final byte[] SAMPLE_PNG = new byte[]{
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R', 0x00
    };
    private static final byte[] SAMPLE_PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    static Path tempFileStoreDir;

    private static MySQLContainer mysql;
    private static JdbcTemplate jdbc;
    private static HttpServer server;
    private static String baseUrl;
    private static ConfigurableApplicationContext migrationCtx;
    private static FileMigrationCoordinator coordinator;
    private static FileStore fileStore;
    private static MigrationFileSupport fileSupport;
    private static final AtomicInteger flakyAttempts = new AtomicInteger();

    @BeforeAll
    static void setUp() throws Exception {
        server = startTestHttpServer();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        Path initDir = Files.exists(Path.of("../infra/mysql-init"))
            ? Path.of("../infra/mysql-init")
            : Path.of("infra/mysql-init");
        mysql = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("sn_core")
            .withUsername(TestcontainersConfiguration.APP_USER)
            .withPassword(APP_PW)
            .withEnv("DB_USER", TestcontainersConfiguration.APP_USER)
            .withEnv("DB_PASSWORD", APP_PW)
            .withEnv("FLYWAY_USER", TestcontainersConfiguration.MIGRATE_USER)
            .withEnv("FLYWAY_PASSWORD", MIGRATE_PW)
            .withStartupTimeout(Duration.ofMinutes(5))
            .withCopyFileToContainer(
                MountableFile.forHostPath(initDir.resolve("01-schemas.sql").toAbsolutePath().normalize()),
                "/docker-entrypoint-initdb.d/01-schemas.sql")
            .withCopyFileToContainer(
                MountableFile.forHostPath(initDir.resolve("02-users.sh").toAbsolutePath().normalize(), 0755),
                "/docker-entrypoint-initdb.d/02-users.sh")
            .withCommand(
                "--character-set-server=utf8mb4",
                "--collation-server=utf8mb4_0900_ai_ci",
                "--lower-case-table-names=1",
                "--default-time-zone=+05:30");
        mysql.start();

        var res = mysql.execInContainer(
            "mysql", "-uroot", "-p" + mysql.getPassword(), "-e",
            "CREATE DATABASE IF NOT EXISTS sn_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; "
                + "GRANT ALL PRIVILEGES ON sn_legacy.* TO 'sn_migrate'@'%'; FLUSH PRIVILEGES;");
        if (res.getExitCode() != 0) {
            throw new IllegalStateException("Failed to create sn_legacy: " + res.getStderr());
        }

        String jdbcUrl = "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306)
            + "/sn_core?serverTimezone=Asia/Kolkata&allowPublicKeyRetrieval=true&useSSL=false";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
            jdbcUrl, TestcontainersConfiguration.MIGRATE_USER, MIGRATE_PW));

        try (ConfigurableApplicationContext fwCtx = new SpringApplicationBuilder(MicrofinApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("migrate")
            .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test-fw", Map.ofEntries(
                    Map.entry("spring.config.import", ""),
                    Map.entry("spring.datasource.url", jdbcUrl),
                    Map.entry("spring.datasource.username", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("spring.datasource.password", MIGRATE_PW),
                    Map.entry("spring.flyway.enabled", "true"),
                    Map.entry("spring.flyway.url", jdbcUrl),
                    Map.entry("spring.flyway.user", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("spring.flyway.password", MIGRATE_PW),
                    Map.entry("FLYWAY_USER", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("FLYWAY_PASSWORD", MIGRATE_PW),
                    Map.entry("app.db.app-user", TestcontainersConfiguration.APP_USER),
                    Map.entry("app.migrate.exit-jvm", "false"),
                    Map.entry("app.auth.token.secret", JWT_SECRET),
                    Map.entry("app.files.signing-key", SIGNING_KEY)
                ))))
            .run()) {
            assertThat(fwCtx.containsBean("fileMigrationRunner")).isFalse();
            assertThat(fwCtx.containsBean("fileMigrationCoordinator")).isFalse();
        }

        seedTargetsAndLegacyFiles();

        migrationCtx = new SpringApplicationBuilder(MicrofinApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("migration")
            .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test-mig-files", Map.ofEntries(
                    Map.entry("spring.config.import", ""),
                    Map.entry("spring.datasource.url", jdbcUrl),
                    Map.entry("spring.datasource.username", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("spring.datasource.password", MIGRATE_PW),
                    Map.entry("FLYWAY_USER", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("FLYWAY_PASSWORD", MIGRATE_PW),
                    Map.entry("spring.flyway.enabled", "false"),
                    Map.entry("app.migration.scope", "none"),
                    Map.entry("app.migration.exit-jvm", "false"),
                    Map.entry("app.migration.files.allow-loopback-http", "true"),
                    Map.entry("app.migration.files.retry-delay-ms", "10"),
                    Map.entry("app.files.store", "local"),
                    Map.entry("app.files.dir", tempFileStoreDir.toAbsolutePath().toString()),
                    Map.entry("app.files.upload.max-pdf-bytes", "2048"),
                    Map.entry("app.auth.token.secret", JWT_SECRET),
                    Map.entry("app.files.signing-key", SIGNING_KEY)
                ))))
            .run();

        coordinator = migrationCtx.getBean(FileMigrationCoordinator.class);
        fileStore = migrationCtx.getBean(FileStore.class);
        fileSupport = migrationCtx.getBean(MigrationFileSupport.class);
    }

    @AfterAll
    static void tearDown() {
        if (migrationCtx != null) {
            migrationCtx.close();
        }
        if (server != null) {
            server.stop(0);
        }
        if (mysql != null) {
            mysql.stop();
        }
    }

    @Test
    @Order(1)
    void rule17_trialModeCopiesSampleAndHeadChecksRemaining() {
        Map<String, Object> trialCounts = coordinator.migrateFiles("TRIAL", "ALL", 1);
        assertThat(((Number) trialCounts.get("filesCopied")).intValue()).isGreaterThanOrEqualTo(2);
        assertThat(((Number) trialCounts.get("headChecked")).intValue()).isGreaterThan(0);
        assertThat(((Number) trialCounts.get("headBroken")).intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(2)
    void i6_i7_fullRunCopiesAllValidFilesAppliesRule13AndSkipsBadFiles() {
        Map<String, Object> fullCounts = coordinator.migrateFiles("FULL", "ALL", 50);

        // Customer files: LF-1 (PHOTO), LF-2 (AADHAAR newer active), LF-3 (AADHAAR older inactive, retried 503->200)
        Integer custFiles = jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.customer_file", Integer.class);
        assertThat(custFiles).isEqualTo(3);

        Integer activeAadhaar = jdbc.queryForObject(
            "SELECT active FROM sn_business.customer_file WHERE migrated_from = '2'", Integer.class);
        Map<String, Object> olderAadhaar = jdbc.queryForMap(
            "SELECT active, remove_reason, removed_by FROM sn_business.customer_file WHERE migrated_from = '3'");
        assertThat(activeAadhaar).isEqualTo(1);
        assertThat(((Number) olderAadhaar.get("active")).intValue()).isEqualTo(0);
        assertThat(olderAadhaar.get("remove_reason")).isEqualTo("older legacy file");
        assertThat(((Number) olderAadhaar.get("removed_by")).longValue()).isEqualTo(1L);

        // Byte fidelity in FileStore
        Map<String, Object> photoRow = jdbc.queryForMap(
            "SELECT storage_key, content_type, size_bytes, original_size_bytes FROM sn_business.customer_file WHERE migrated_from = '1'");
        assertThat(photoRow.get("content_type")).isEqualTo("image/jpeg");
        assertThat(((Number) photoRow.get("size_bytes")).longValue()).isEqualTo(SAMPLE_JPEG.length);
        assertThat(((Number) photoRow.get("original_size_bytes")).longValue()).isEqualTo(SAMPLE_JPEG.length);
        try (var storedStream = fileStore.get(photoRow.get("storage_key").toString())) {
            assertThat(storedStream.readAllBytes()).isEqualTo(SAMPLE_JPEG);
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }

        // Application files: LF-4 (GUARANTOR PDF), SVF-1 (SHOP), DF-1 (DISBURSEMENT -> OTHER)
        Integer appFiles = jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.application_file", Integer.class);
        assertThat(appFiles).isEqualTo(3);
        String disbType = jdbc.queryForObject(
            "SELECT file_type FROM sn_business.application_file WHERE migrated_from = 'DF-1'", String.class);
        assertThat(disbType).isEqualTo("OTHER");

        // Group member_file: M-1 (MEMBER PHOTO), N-1 (NOMINEE AADHAAR)
        Integer memberFiles = jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.member_file", Integer.class);
        assertThat(memberFiles).isEqualTo(2);

        // Group loan_document: LD-1 matched -> OK, LD-2 unmatched -> listed
        Map<String, Object> matchedDoc = jdbc.queryForMap(
            "SELECT verification_status, verified_by, verified_at FROM sn_group.loan_document WHERE migrated_from = '1'");
        assertThat(matchedDoc.get("verification_status")).isEqualTo("OK");
        assertThat(matchedDoc.get("verified_by")).isNotNull();
        assertThat(matchedDoc.get("verified_at")).isNotNull();

        // I7: HTML, oversized PDF, 404, external non-HTTPS URL, and unmatched loan_document skipped & recorded
        assertThat(((Number) fullCounts.get("filesSkippedFailed")).intValue()).isEqualTo(5);
        List<String> fullRunDiffs = jdbc.queryForList(
            "SELECT difference FROM sn_legacy.migration_diff "
                + "WHERE run_id = (SELECT MAX(id) FROM sn_legacy.migration_run WHERE step_name = '06-files')",
            String.class);
        assertThat(fullRunDiffs).contains(
            "TYPE_NOT_ALLOWED", "FILE_TOO_LARGE", "HTTP_NOT_FOUND", "INVALID_URL", "UNMATCHED_LOAN_DOCUMENT");
    }

    @Test
    @Order(3)
    void i8_reRunningFilesStepIsIdempotentWithZeroNewCopies() {
        int custBefore = jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.customer_file", Integer.class);
        int appBefore = jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.application_file", Integer.class);
        int memBefore = jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.member_file", Integer.class);
        int docBefore = jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.loan_document", Integer.class);

        Map<String, Object> secondRun = coordinator.migrateFiles("FULL", "ALL", 50);
        assertThat(((Number) secondRun.get("filesCopied")).intValue()).isEqualTo(0);
        assertThat(((Number) secondRun.get("filesSkippedExisting")).intValue()).isEqualTo(9);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.customer_file", Integer.class)).isEqualTo(custBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_business.application_file", Integer.class)).isEqualTo(appBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.member_file", Integer.class)).isEqualTo(memBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.loan_document", Integer.class)).isEqualTo(docBefore);
    }

    @Test
    @Order(4)
    void i9_storedFileIsDeletedWhenDbInsertFails() {
        DownloadResult downloaded = fileSupport.downloadAndStore(
            "LF-ROLLBACK", FileCategory.CUSTOMER_DOCUMENT, baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.png", "roll.png");
        assertThat(downloaded.success()).isTrue();
        String key = downloaded.stored().key();
        assertThat(fileStore.exists(key)).isTrue();

        assertThatThrownBy(() -> fileSupport.insertWithRollback("LF-ROLLBACK", downloaded.stored(), () -> {
            throw new IllegalStateException("SIMULATED_DB_FAILURE");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(fileStore.exists(key)).isFalse();
    }

    @Test
    @Order(5)
    void i10_legacyUrlsAndOriginalFilenamesNeverAppearInLogsOrStagingTables(CapturedOutput output) {
        String logs = output.getAll();
        assertThat(logs).doesNotContain(SECRET_PATH_TOKEN);
        assertThat(logs).doesNotContain(SECRET_NAME_TOKEN);

        List<Map<String, Object>> runs = jdbc.queryForList("SELECT * FROM sn_legacy.migration_run");
        List<Map<String, Object>> diffs = jdbc.queryForList("SELECT * FROM sn_legacy.migration_diff");
        assertThat(runs.toString()).doesNotContain(SECRET_PATH_TOKEN).doesNotContain(SECRET_NAME_TOKEN);
        assertThat(diffs.toString()).doesNotContain(SECRET_PATH_TOKEN).doesNotContain(SECRET_NAME_TOKEN);
    }

    private static HttpServer startTestHttpServer() throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/", FileMigrationIntegrationTest::handleHttp);
        http.start();
        return http;
    }

    private static void handleHttp(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        byte[] payload;
        int status = 200;

        if (path.endsWith("/valid.jpg") || path.endsWith("/" + SECRET_NAME_TOKEN + ".jpg")) {
            payload = SAMPLE_JPEG;
        } else if (path.endsWith("/valid.png")) {
            payload = SAMPLE_PNG;
        } else if (path.endsWith("/valid.pdf")) {
            payload = SAMPLE_PDF;
        } else if (path.endsWith("/flaky.jpg")) {
            if ("GET".equals(method) && flakyAttempts.incrementAndGet() <= 2) {
                status = 503;
                payload = "unavailable".getBytes(StandardCharsets.US_ASCII);
            } else {
                payload = SAMPLE_JPEG;
            }
        } else if (path.endsWith("/bad_html.jpg")) {
            payload = "<html><body>bad</body></html>".getBytes(StandardCharsets.US_ASCII);
        } else if (path.endsWith("/oversize.pdf")) {
            byte[] filler = new byte[4096];
            Arrays.fill(filler, (byte) 'A');
            payload = new byte[SAMPLE_PDF.length + filler.length];
            System.arraycopy(SAMPLE_PDF, 0, payload, 0, SAMPLE_PDF.length);
            System.arraycopy(filler, 0, payload, SAMPLE_PDF.length, filler.length);
        } else {
            status = 404;
            payload = new byte[0];
        }

        ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
        if ("HEAD".equals(method)) {
            ex.getResponseHeaders().set("Content-Length", String.valueOf(payload.length));
            ex.sendResponseHeaders(status, -1);
        } else {
            ex.sendResponseHeaders(status, payload.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(payload);
            }
        }
        ex.close();
    }

    private static void seedTargetsAndLegacyFiles() {
        jdbc.update("INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES ('S9', 'State File', 1, NOW(3), 1)");
        Long stateId = jdbc.queryForObject("SELECT id FROM sn_core.state WHERE code = 'S9'", Long.class);
        jdbc.update("INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by) VALUES (?, 'R09', 'Region File', 1, NOW(3), 1)", stateId);
        Long regionId = jdbc.queryForObject("SELECT id FROM sn_core.region WHERE code = 'R09'", Long.class);
        jdbc.update("INSERT INTO sn_core.branch (region_id, code, name, loan_type, active, created_at, created_by) VALUES (?, 'B009', 'File Branch', 'BOTH', 1, NOW(3), 1)", regionId);
        Long branchId = jdbc.queryForObject("SELECT id FROM sn_core.branch WHERE code = 'B009'", Long.class);
        Long blProdId = jdbc.queryForObject("SELECT id FROM sn_core.loan_product WHERE code = 'BL-STD'", Long.class);
        Long glProdId = jdbc.queryForObject("SELECT id FROM sn_core.loan_product WHERE code = 'GL-STD'", Long.class);

        jdbc.update("INSERT INTO sn_business.customer "
            + "(customer_number, aadhaar_number, name, phone, address, branch_id, state_id, migrated_from, created_at, created_by) "
            + "VALUES ('C009', '999900009999', 'File Customer', '9876500099', '9 Test St', ?, ?, '1', NOW(3), 1)", branchId, stateId);
        Long custId = jdbc.queryForObject("SELECT id FROM sn_business.customer WHERE customer_number = 'C009'", Long.class);

        jdbc.update("INSERT INTO sn_business.loan_application "
            + "(application_number, customer_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, current_stage, stage_status, status, applied_on, migrated_from, created_at, created_by) "
            + "VALUES ('BA-1', ?, ?, ?, 10000.00, 2.0000, 'MONTHLY', 'FLAT', 'DAILY', 3, 'DISBURSED', 'DONE', 'DISBURSED', '2026-01-01', '1', NOW(3), 1)",
            custId, branchId, blProdId);
        Long app1Id = jdbc.queryForObject("SELECT id FROM sn_business.loan_application WHERE migrated_from = '1'", Long.class);

        jdbc.update("INSERT INTO sn_business.loan_application "
            + "(application_number, customer_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, current_stage, stage_status, status, applied_on, migrated_from, created_at, created_by) "
            + "VALUES ('BA-2', ?, ?, ?, 12000.00, 2.0000, 'MONTHLY', 'FLAT', 'DAILY', 3, 'APPLY', 'FAILED', 'REJECTED', '2026-01-02', '2', NOW(3), 1)",
            custId, branchId, blProdId);

        jdbc.update("INSERT INTO sn_business.guarantor "
            + "(application_id, seq_no, name, phone, aadhaar_number, relation, active, created_at, created_by) "
            + "VALUES (?, 1, 'Syn Guarantor', '9876511199', '888877779999', 'BROTHER', 1, NOW(3), 1)", app1Id);

        jdbc.update("INSERT INTO sn_group.centre "
            + "(centre_number, name, branch_id, meeting_day, status, migrated_from, created_at, created_by) "
            + "VALUES ('C009', 'File Centre', ?, 'MON', 'ACTIVE', '1', NOW(3), 1)", branchId);
        Long centreId = jdbc.queryForObject("SELECT id FROM sn_group.centre WHERE centre_number = 'C009'", Long.class);

        jdbc.update("INSERT INTO sn_group.member "
            + "(member_number, aadhaar_number, first_name, last_name, date_of_birth, phone, branch_id, status, migrated_from, created_at, created_by) "
            + "VALUES ('M009', '777700009911', 'Syn', 'MemberFile', '1992-01-10', '9876600099', ?, 'ACTIVE', '1', NOW(3), 1)", branchId);
        Long memberId = jdbc.queryForObject("SELECT id FROM sn_group.member WHERE member_number = 'M009'", Long.class);

        jdbc.update("INSERT INTO sn_group.nominee "
            + "(member_id, name, relation, migrated_from, created_at, created_by) "
            + "VALUES (?, 'Syn NomineeFile', 'SPOUSE', '1', NOW(3), 1)", memberId);

        jdbc.update("INSERT INTO sn_group.member_loan_application "
            + "(application_number, member_id, centre_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, current_stage, stage_status, status, applied_on, migrated_from, created_at, created_by) "
            + "VALUES ('ML-SYN-F1', ?, ?, ?, ?, 10000.00, 2.0000, 'MONTHLY', 'FLAT', 'WEEKLY', 3, 'DISBURSED', 'DONE', 'DISBURSED', '2026-01-01', '1', NOW(3), 1)",
            memberId, centreId, branchId, glProdId);

        jdbc.execute("CREATE TABLE sn_legacy.migration_run ("
            + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, step_name VARCHAR(60) NOT NULL, mode VARCHAR(20) NOT NULL, "
            + "started_at DATETIME(3) NOT NULL, finished_at DATETIME(3) NULL, status VARCHAR(20) NOT NULL, "
            + "counts_json JSON NULL, error_summary VARCHAR(1000) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.migration_diff ("
            + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, run_id BIGINT NOT NULL, loan_type VARCHAR(20) NOT NULL, "
            + "entity_kind VARCHAR(40) NOT NULL, legacy_key VARCHAR(64) NOT NULL, figure VARCHAR(64) NOT NULL, "
            + "legacy_value VARCHAR(255) NULL, new_value VARCHAR(255) NULL, difference VARCHAR(255) NULL, "
            + "status VARCHAR(20) NOT NULL DEFAULT 'OPEN', chosen_source VARCHAR(20) NULL, reason VARCHAR(500) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.migration_decision ("
            + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, loan_type VARCHAR(20) NOT NULL, entity_kind VARCHAR(40) NOT NULL, "
            + "legacy_key VARCHAR(64) NOT NULL, figure VARCHAR(64) NOT NULL, chosen_source VARCHAR(20) NOT NULL, "
            + "chosen_value VARCHAR(255) NULL, reason VARCHAR(500) NOT NULL, decided_at DATETIME(3) NOT NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.migration_id_map ("
            + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, entity_kind VARCHAR(30) NOT NULL, legacy_id BIGINT NOT NULL, "
            + "legacy_code VARCHAR(64) NULL, target_schema VARCHAR(30) NOT NULL, target_table VARCHAR(64) NOT NULL, "
            + "target_id BIGINT NOT NULL, updated_at DATETIME(3) NOT NULL, UNIQUE KEY uk_map (entity_kind, legacy_id))");
        jdbc.update("INSERT INTO sn_legacy.migration_id_map (entity_kind, legacy_id, legacy_code, target_schema, target_table, target_id, updated_at) VALUES "
            + "('MEMBER', 1, 'M009', 'sn_group', 'member', ?, NOW(3))", memberId);

        jdbc.execute("CREATE TABLE sn_legacy.loan_files ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, file_type VARCHAR(60) NOT NULL, "
            + "file_url VARCHAR(1000) NOT NULL, file_name VARCHAR(255) NULL, uploaded_at DATETIME NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.shop_verification_files ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, file_type VARCHAR(60) NOT NULL, "
            + "file_url VARCHAR(1000) NOT NULL, file_name VARCHAR(255) NULL, uploaded_at DATETIME NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.disbursement_files ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, file_type VARCHAR(60) NOT NULL, "
            + "file_url VARCHAR(1000) NOT NULL, file_name VARCHAR(255) NULL, uploaded_at DATETIME NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.member_files ("
            + "id BIGINT PRIMARY KEY, member_id VARCHAR(255) NOT NULL, file_type VARCHAR(60) NOT NULL, "
            + "file_url VARCHAR(1000) NOT NULL, file_name VARCHAR(255) NULL, uploaded_at DATETIME NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.nominee_files ("
            + "id BIGINT PRIMARY KEY, nominee_id BIGINT NOT NULL, file_type VARCHAR(60) NOT NULL, "
            + "file_url VARCHAR(1000) NOT NULL, file_name VARCHAR(255) NULL, uploaded_at DATETIME NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_documents ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, applies_to VARCHAR(30) NULL, "
            + "file_type VARCHAR(60) NOT NULL, verification_status VARCHAR(30) NULL, verified_by VARCHAR(50) NULL, "
            + "verified_at DATETIME NULL, remarks VARCHAR(300) NULL)");

        jdbc.update("INSERT INTO sn_legacy.loan_files VALUES "
            + "(1, 1, 'BORROWER_PHOTO', ?, ?, '2026-01-10 10:00:00'), "
            + "(2, 1, 'AADHAR', ?, 'aadhaar_new.png', '2026-01-12 10:00:00'), "
            + "(3, 2, 'AADHAR', ?, 'aadhaar_old.jpg', '2026-01-05 10:00:00'), "
            + "(4, 1, 'GUARANTOR1_AADHAR', ?, 'g1_aadhaar.pdf', '2026-01-10 10:00:00'), "
            + "(5, 1, 'BUSINESS_PROOF_FILE', ?, 'bad_html.jpg', '2026-01-10 10:00:00'), "
            + "(6, 1, 'PAN', ?, 'oversize.pdf', '2026-01-10 10:00:00'), "
            + "(7, 1, 'SIGNATURE', ?, 'missing.jpg', '2026-01-10 10:00:00'), "
            + "(8, 1, 'BANK_STATEMENT', 'http://external-insecure.example.test/raw.pdf', 'ext.pdf', '2026-01-10 10:00:00')",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/" + SECRET_NAME_TOKEN + ".jpg", SECRET_NAME_TOKEN + ".jpg",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.png",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/flaky.jpg",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.pdf",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/bad_html.jpg",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/oversize.pdf",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/missing_404.jpg");

        jdbc.update("INSERT INTO sn_legacy.shop_verification_files VALUES (1, 1, 'SHOP_FRONT_PHOTO', ?, 'shop.jpg', '2026-01-10 11:00:00')",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.jpg");
        jdbc.update("INSERT INTO sn_legacy.disbursement_files VALUES (1, 1, 'DISBURSEMENT_RECEIPT', ?, 'receipt.pdf', '2026-01-10 12:00:00')",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.pdf");
        jdbc.update("INSERT INTO sn_legacy.member_files VALUES (1, 'M009', 'MEMBER_PHOTO', ?, 'mem.jpg', '2026-01-10 10:00:00')",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.jpg");
        jdbc.update("INSERT INTO sn_legacy.nominee_files VALUES (1, 1, 'NOMINEE_AADHAR', ?, 'nom.png', '2026-01-10 10:00:00')",
            baseUrl + "/" + SECRET_PATH_TOKEN + "/valid.png");
        jdbc.update("INSERT INTO sn_legacy.loan_documents VALUES "
            + "(1, 'ML-SYN-F1', 'MEMBER', 'MEMBER_PHOTO', 'VERIFIED', NULL, '2026-01-11 09:00:00', NULL), "
            + "(2, 'ML-SYN-F1', 'MEMBER', 'MEMBER_PAN', 'PENDING', NULL, NULL, NULL)");
    }
}
