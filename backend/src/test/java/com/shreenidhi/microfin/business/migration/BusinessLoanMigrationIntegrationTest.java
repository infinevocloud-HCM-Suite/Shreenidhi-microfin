package com.shreenidhi.microfin.business.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.MicrofinApplication;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * End-to-end Testcontainers tests for T-45 Part B (I1–I9) using 100% synthetic data only.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BusinessLoanMigrationIntegrationTest {

    private static final String MIGRATE_PW = "mig-" + UUID.randomUUID();
    private static final String APP_PW = "app-" + UUID.randomUUID();
    private static final String JWT_SECRET = java.util.Base64.getEncoder().encodeToString(
        ("test-jwt-secret-" + UUID.randomUUID() + "-" + UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    private static final String SIGNING_KEY = "test-sign-" + UUID.randomUUID();

    private static MySQLContainer mysql;
    private static JdbcTemplate jdbc;
    private static ConfigurableApplicationContext migrationCtx;
    private static Map<String, Object> firstRunCounts;
    private static Long branchId;
    private static Long customerId;
    private static Long agentUserId;
    private static Long mgrUserId;

    @BeforeAll
    static void setUp() {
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

        // Grant sn_migrate full access to sn_legacy (local-only staging schema)
        try {
            var res = mysql.execInContainer(
                "mysql", "-uroot", "-p" + mysql.getPassword(), "-e",
                "CREATE DATABASE IF NOT EXISTS sn_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; "
                    + "GRANT ALL PRIVILEGES ON sn_legacy.* TO 'sn_migrate'@'%'; FLUSH PRIVILEGES;");
            if (res.getExitCode() != 0) {
                throw new IllegalStateException("Failed to create sn_legacy: " + res.getStderr());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize sn_legacy", ex);
        }

        jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306)
                + "/sn_core?serverTimezone=Asia/Kolkata&allowPublicKeyRetrieval=true&useSSL=false",
            TestcontainersConfiguration.MIGRATE_USER, MIGRATE_PW));

        String jdbcUrl = "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306)
            + "/sn_core?serverTimezone=Asia/Kolkata&allowPublicKeyRetrieval=true&useSSL=false";

        // 1. First run Flyway using normal migrate profile (without BusinessLoanMigrationRunner)
        try (ConfigurableApplicationContext fwCtx = new SpringApplicationBuilder(MicrofinApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("migrate")
            .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.MapPropertySource("test-fw", Map.ofEntries(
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
            // I9: verify migration beans are NOT loaded when migration profile is inactive
            assertThat(fwCtx.containsBean("businessLoanMigrationService")).isFalse();
            assertThat(fwCtx.containsBean("businessLoanMigrationRunner")).isFalse();
        }

        seedTargetMastersAndStaging();
        seedLegacyFixtures();

        // 2. Boot the real migration profile (runs BusinessLoanMigrationRunner once)
        migrationCtx = new SpringApplicationBuilder(MicrofinApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("migration")
            .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.MapPropertySource("test-mig", Map.ofEntries(
                    Map.entry("spring.config.import", ""),
                    Map.entry("spring.datasource.url", jdbcUrl),
                    Map.entry("spring.datasource.username", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("spring.datasource.password", MIGRATE_PW),
                    Map.entry("FLYWAY_USER", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("FLYWAY_PASSWORD", MIGRATE_PW),
                    Map.entry("spring.flyway.enabled", "false"),
                    Map.entry("app.migration.exit-jvm", "false"),
                    Map.entry("app.auth.token.secret", JWT_SECRET),
                    Map.entry("app.files.signing-key", SIGNING_KEY)
                ))))
            .run();
        firstRunCounts = jdbc.queryForMap(
            "SELECT status, counts_json FROM sn_legacy.migration_run WHERE step_name = '04-loans-replay' ORDER BY id DESC LIMIT 1");
    }

    @AfterAll
    static void tearDown() {
        if (migrationCtx != null) {
            migrationCtx.close();
        }
        if (mysql != null) {
            mysql.stop();
        }
    }

    @Test
    @Order(1)
    void i1_cleanLoanWithDisbursementAndDailyPayments() {
        assertThat(firstRunCounts.get("status")).isEqualTo("SUCCESS");
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, principal, total_interest, total_receivable, instalment_count, cached_outstanding, status "
                + "FROM sn_business.loan_account WHERE migrated_from = '1'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat((BigDecimal) loan.get("principal")).isEqualByComparingTo("10000.00");
        assertThat((BigDecimal) loan.get("total_interest")).isEqualByComparingTo("600.00");
        assertThat((BigDecimal) loan.get("total_receivable")).isEqualByComparingTo("10600.00");
        assertThat(((Number) loan.get("instalment_count")).intValue()).isEqualTo(90);
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("10300.00");
        assertThat(loan.get("status")).isEqualTo(LoanStatus.ACTIVE.name());

        Integer receiptCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_receipt WHERE loan_id = ? AND status = 'POSTED'", Integer.class, loanId);
        assertThat(receiptCount).isEqualTo(2);
        BigDecimal allocated = jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_business.loan_allocation a "
                + "JOIN sn_business.loan_receipt r ON r.id = a.receipt_id WHERE r.loan_id = ?",
            BigDecimal.class, loanId);
        assertThat(allocated).isEqualByComparingTo("300.00");

        // Journal balanced across all migrated loans
        BigDecimal dr = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_business.journal_line WHERE direction = 'DEBIT'", BigDecimal.class);
        BigDecimal cr = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_business.journal_line WHERE direction = 'CREDIT'", BigDecimal.class);
        assertThat(dr).isGreaterThan(BigDecimal.ZERO).isEqualByComparingTo(cr);

        // Agent assignment copied (rule 20)
        Integer assigns = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ? AND agent_user_id = ?",
            Integer.class, loanId, agentUserId);
        assertThat(assigns).isEqualTo(1);
    }

    @Test
    @Order(2)
    void i2_loanWithOpenAndWaivedPenaltyAllocatesCorrectly() {
        Long loanId = jdbc.queryForObject(
            "SELECT id FROM sn_business.loan_account WHERE migrated_from = '2'", Long.class);
        BigDecimal netPenalty = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_business.loan_charge "
                + "WHERE loan_id = ? AND charge_type IN ('PENALTY', 'WAIVER')",
            BigDecimal.class, loanId);
        assertThat(netPenalty).isEqualByComparingTo("100.00");
        Integer penaltyRows = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_charge WHERE loan_id = ? AND charge_type = 'PENALTY'",
            Integer.class, loanId);
        assertThat(penaltyRows).isEqualTo(2);
        Integer waiverRows = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_charge w "
                + "JOIN sn_business.loan_charge p ON p.id = w.reverses_charge_id "
                + "WHERE w.loan_id = ? AND w.charge_type = 'WAIVER' AND p.charge_type = 'PENALTY' AND w.amount = -50.00",
            Integer.class, loanId);
        assertThat(waiverRows).isEqualTo(1);

        BigDecimal penAllocated = jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_business.loan_allocation a "
                + "JOIN sn_business.loan_receipt r ON r.id = a.receipt_id "
                + "WHERE r.loan_id = ? AND a.kind = 'PENALTY'",
            BigDecimal.class, loanId);
        assertThat(penAllocated).isEqualByComparingTo("100.00");

        BigDecimal outstanding = jdbc.queryForObject(
            "SELECT cached_outstanding FROM sn_business.loan_account WHERE id = ?", BigDecimal.class, loanId);
        assertThat(outstanding).isEqualByComparingTo("10450.00");
    }

    @Test
    @Order(3)
    void i3_loanWithPaymentAndReversalRestoresOutstanding() {
        Long loanId = jdbc.queryForObject(
            "SELECT id FROM sn_business.loan_account WHERE migrated_from = '3'", Long.class);
        Integer rcptCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_receipt WHERE loan_id = ?", Integer.class, loanId);
        assertThat(rcptCount).isEqualTo(2);

        BigDecimal netPaid = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_business.loan_receipt WHERE loan_id = ?", BigDecimal.class, loanId);
        assertThat(netPaid).isEqualByComparingTo("0.00");

        BigDecimal outstanding = jdbc.queryForObject(
            "SELECT cached_outstanding FROM sn_business.loan_account WHERE id = ?", BigDecimal.class, loanId);
        assertThat(outstanding).isEqualByComparingTo("10600.00");
    }

    @Test
    @Order(4)
    void i4_foreclosedLoanSetsStatusAndRebate() {
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, status, cached_outstanding FROM sn_business.loan_account WHERE migrated_from = '4'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat(loan.get("status")).isEqualTo(LoanStatus.FORECLOSED.name());
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("0.00");

        BigDecimal rebate = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_business.loan_charge WHERE loan_id = ? AND charge_type = 'REBATE'",
            BigDecimal.class, loanId);
        assertThat(rebate).isEqualByComparingTo("-400.00");
    }

    @Test
    @Order(5)
    void i5_fullyPaidLoanIsClosedWithStatusHistory() {
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, status, cached_outstanding FROM sn_business.loan_account WHERE migrated_from = '5'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat(loan.get("status")).isEqualTo(LoanStatus.CLOSED.name());
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("0.00");

        Integer histCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_status_history WHERE loan_id = ? AND to_status = 'CLOSED'",
            Integer.class, loanId);
        assertThat(histCount).isEqualTo(1);
    }

    @Test
    @Order(6)
    void i6_overpaidLoanIsRolledBackAndListed() {
        Integer exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_account WHERE migrated_from = '6'", Integer.class);
        assertThat(exists).isEqualTo(0);

        Integer diffs = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff "
                + "WHERE legacy_key = 'APP-6' AND entity_kind = 'LOAN_REPLAY_CONFLICT'",
            Integer.class);
        assertThat(diffs).isEqualTo(1);
    }

    @Test
    @Order(7)
    void i7_loanWithoutDisbursementDateOrAmountIsSkippedNotGuessed() {
        Integer missingDateLoan = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_account WHERE migrated_from = '7'", Integer.class);
        assertThat(missingDateLoan).isEqualTo(0);
        Integer missingDateDiff = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff "
                + "WHERE legacy_key = 'APP-7' AND difference = 'MISSING_DISBURSED_DATE'",
            Integer.class);
        assertThat(missingDateDiff).isEqualTo(1);

        Integer zeroAmtApp = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_application WHERE migrated_from = '8'", Integer.class);
        assertThat(zeroAmtApp).isEqualTo(0);
        Integer zeroAmtDiff = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff "
                + "WHERE legacy_key = 'APP-8' AND difference = 'MISSING_AMOUNT'",
            Integer.class);
        assertThat(zeroAmtDiff).isEqualTo(1);

        // A payment without a date is never placed on the disbursement date: the loan is rolled back and listed
        Integer noDateLoan = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_account WHERE migrated_from = '9'", Integer.class);
        assertThat(noDateLoan).isEqualTo(0);
        Integer noDateDiff = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff "
                + "WHERE legacy_key = 'APP-9' AND difference = 'TXN_DATE_MISSING'",
            Integer.class);
        assertThat(noDateDiff).isEqualTo(1);
    }

    @Test
    @Order(9)
    void i9_migrationProfileRunsNoScheduledJobs() {
        assertThat(migrationCtx.containsBean("schedulingConfig")).isFalse();
        assertThat(migrationCtx.containsBean(
            "org.springframework.context.annotation.internalScheduledAnnotationProcessor")).isFalse();
    }

    @Test
    @Order(8)
    void i8_secondRunCreatesNoDuplicateRows() {
        int loansBefore = count("sn_business.loan_account");
        int appsBefore = count("sn_business.loan_application");
        int rcptsBefore = count("sn_business.loan_receipt");
        int chargesBefore = count("sn_business.loan_charge");
        int jrnlBefore = count("sn_business.journal_entry");
        int shopBefore = count("sn_business.shop_verification");
        int teleBefore = count("sn_business.tele_verification");
        int feeBefore = count("sn_business.processing_fee");
        int disbBefore = count("sn_business.disbursement");
        int assignBefore = count("sn_business.agent_loan_assignment");

        BusinessLoanMigrationService service = migrationCtx.getBean(BusinessLoanMigrationService.class);
        Map<String, Object> second = service.migrateBusinessLoans();
        assertThat(second.get("loansMigrated")).isEqualTo(0);
        assertThat(second.get("loansSkippedExisting")).isEqualTo(5);

        assertThat(count("sn_business.loan_account")).isEqualTo(loansBefore);
        assertThat(count("sn_business.loan_application")).isEqualTo(appsBefore);
        assertThat(count("sn_business.loan_receipt")).isEqualTo(rcptsBefore);
        assertThat(count("sn_business.loan_charge")).isEqualTo(chargesBefore);
        assertThat(count("sn_business.journal_entry")).isEqualTo(jrnlBefore);
        assertThat(count("sn_business.shop_verification")).isEqualTo(shopBefore);
        assertThat(count("sn_business.tele_verification")).isEqualTo(teleBefore);
        assertThat(count("sn_business.processing_fee")).isEqualTo(feeBefore);
        assertThat(count("sn_business.disbursement")).isEqualTo(disbBefore);
        assertThat(count("sn_business.agent_loan_assignment")).isEqualTo(assignBefore);
    }

    private static int count(String table) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return c == null ? 0 : c;
    }

    private static void seedTargetMastersAndStaging() {
        jdbc.update("INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES ('S1', 'State One', 1, NOW(3), 1)");
        Long stateId = jdbc.queryForObject("SELECT id FROM sn_core.state WHERE code = 'S1'", Long.class);
        jdbc.update("INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by) VALUES (?, 'R01', 'Region One', 1, NOW(3), 1)", stateId);
        Long regionId = jdbc.queryForObject("SELECT id FROM sn_core.region WHERE code = 'R01'", Long.class);
        jdbc.update("INSERT INTO sn_core.branch (region_id, code, name, loan_type, active, created_at, created_by) VALUES (?, 'B001', 'Branch One', 'BUSINESS', 1, NOW(3), 1)", regionId);
        branchId = jdbc.queryForObject("SELECT id FROM sn_core.branch WHERE code = 'B001'", Long.class);

        jdbc.update("INSERT INTO sn_core.user_login (username, email, password_hash, must_reset_password, active, created_at, created_by) VALUES ('agent.syn', 'agent@example.test', '!', 1, 1, NOW(3), 1)");
        Long login1 = jdbc.queryForObject("SELECT id FROM sn_core.user_login WHERE username = 'agent.syn'", Long.class);
        jdbc.update("INSERT INTO sn_core.users (login_id, first_name, employee_code, active, created_at, created_by) VALUES (?, 'Agent', '10001', 1, NOW(3), 1)", login1);
        agentUserId = jdbc.queryForObject("SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, login1);

        jdbc.update("INSERT INTO sn_core.user_login (username, email, password_hash, must_reset_password, active, created_at, created_by) VALUES ('mgr.syn', 'mgr@example.test', '!', 1, 1, NOW(3), 1)");
        Long login2 = jdbc.queryForObject("SELECT id FROM sn_core.user_login WHERE username = 'mgr.syn'", Long.class);
        jdbc.update("INSERT INTO sn_core.users (login_id, first_name, employee_code, active, created_at, created_by) VALUES (?, 'Manager', '10003', 1, NOW(3), 1)", login2);
        mgrUserId = jdbc.queryForObject("SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, login2);

        jdbc.update("INSERT INTO sn_business.customer "
            + "(customer_number, aadhaar_number, name, phone, address, branch_id, state_id, migrated_from, created_at, created_by) "
            + "VALUES ('C001', '999900001111', 'Synth Customer', '9876500001', '1 Test St', ?, ?, '1', NOW(3), 1)", branchId, stateId);
        customerId = jdbc.queryForObject("SELECT id FROM sn_business.customer WHERE customer_number = 'C001'", Long.class);

        // Staging tables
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
            + "('BRANCH', 1, 'B001', 'sn_core', 'branch', ?, NOW(3)), "
            + "('CUSTOMER', 1, 'C001', 'sn_business', 'customer', ?, NOW(3)), "
            + "('USER', 1, '10001', 'sn_core', 'users', ?, NOW(3)), "
            + "('USER', 3, '10003', 'sn_core', 'users', ?, NOW(3))",
            branchId, customerId, agentUserId, mgrUserId);
    }

    private static void seedLegacyFixtures() {
        jdbc.execute("CREATE TABLE sn_legacy.loan_applications ("
            + "id BIGINT PRIMARY KEY, customer_id BIGINT NOT NULL, branch_id BIGINT NOT NULL, loan_amount DECIMAL(15,2) NOT NULL, "
            + "existing_loan_amount DECIMAL(15,2) NULL, loan_purpose VARCHAR(255) NULL, business_address VARCHAR(255) NULL, "
            + "current_stage VARCHAR(255) NOT NULL, stage_status VARCHAR(255) NOT NULL, submission_date DATE NOT NULL, "
            + "rejection_reason TEXT NULL, interest_basis VARCHAR(10) NULL, interest_rate DECIMAL(9,4) NULL, "
            + "tenure_months INT NULL, rate_set_by VARCHAR(50) NULL, created_by_user_id VARCHAR(50) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.guarantors ("
            + "id BIGINT PRIMARY KEY, aadhar VARCHAR(255) NULL, business VARCHAR(255) NULL, name VARCHAR(255) NULL, "
            + "phone VARCHAR(255) NULL, relation VARCHAR(255) NULL, loan_application_id BIGINT NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.televerification_records ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, applicant_overall_status VARCHAR(255) NULL, "
            + "applicant_overall_remarks TEXT NULL, guarantor1_overall_status VARCHAR(255) NULL, guarantor1_overall_remarks TEXT NULL, "
            + "guarantor2_overall_status VARCHAR(255) NULL, guarantor2_overall_remarks TEXT NULL, verification_date DATE NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.shop_verification_records ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, shop_address_verified BIT(1) NULL, "
            + "business_activity_verified BIT(1) NULL, shop_existence_verified BIT(1) NULL, overall_status VARCHAR(255) NULL, "
            + "remarks TEXT NULL, verification_date DATE NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.processing_fee_records ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, amount_paid DECIMAL(15,2) NOT NULL, "
            + "fee_percent DECIMAL(5,2) NULL, calculated_fee DECIMAL(12,2) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.disbursement_records ("
            + "id BIGINT PRIMARY KEY, agent_id BIGINT NULL, disbursed_amount DECIMAL(15,2) NOT NULL, "
            + "disbursement_date DATE NULL, loan_application_id BIGINT NOT NULL, payment_method VARCHAR(255) NULL, "
            + "transaction_reference VARCHAR(255) NULL, collection_agent_user_id VARCHAR(255) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_schedule ("
            + "id BIGINT PRIMARY KEY, loan_application_id BIGINT NOT NULL, interest_rate DECIMAL(9,4) NOT NULL, "
            + "interest_rate_input DECIMAL(9,4) NULL, interest_basis VARCHAR(10) NULL, disbursed_amount DECIMAL(15,2) NOT NULL, "
            + "disbursed_date DATE NULL, interest_amount DECIMAL(15,2) NOT NULL, total_amount DECIMAL(15,2) NOT NULL, "
            + "total_paid_amount DECIMAL(15,2) NOT NULL, total_outstanding_amount DECIMAL(15,2) NOT NULL, "
            + "penalty_amount DECIMAL(15,2) NOT NULL, tenure INT NOT NULL, status VARCHAR(30) NOT NULL, "
            + "loan_start_date DATE NULL, loan_end_date DATE NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.penalty ("
            + "id BIGINT PRIMARY KEY, create_date DATETIME(6) NULL, update_date DATETIME(6) NULL, update_by BIGINT NULL, "
            + "loan_application_id BIGINT NOT NULL, penalty_amount DECIMAL(15,2) NOT NULL, paid_amount DECIMAL(15,2) NULL, "
            + "penalty_period VARCHAR(7) NULL, status VARCHAR(20) NOT NULL, reason VARCHAR(255) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_transaction ("
            + "id BIGINT PRIMARY KEY, create_date DATETIME(6) NULL, loan_application_id BIGINT NOT NULL, "
            + "paid_amount DECIMAL(15,2) NOT NULL, transaction_type VARCHAR(40) NOT NULL, payment_method VARCHAR(30) NULL, "
            + "reference_number VARCHAR(50) NULL, collected_by_user_id VARCHAR(50) NULL, emi_only TINYINT(1) NOT NULL DEFAULT 0)");
        // Legacy has no business foreclosure table: FORECLOSED is a loan_schedule status only (spec §3 row 4).
        jdbc.execute("CREATE TABLE sn_legacy.agent_customer_assignments ("
            + "id BIGINT PRIMARY KEY, agent_user_id VARCHAR(255) NOT NULL, loan_application_id BIGINT NOT NULL, "
            + "allocation_type VARCHAR(10) NOT NULL, valid_from DATE NOT NULL, valid_to DATE NULL, "
            + "ended_at DATETIME NULL, assigned_by VARCHAR(50) NULL, ended_by VARCHAR(50) NULL, end_reason VARCHAR(50) NULL)");

        // Apps 1..9 covering I1..I7 (9: a payment without a date)
        jdbc.update("INSERT INTO sn_legacy.loan_applications (id, customer_id, branch_id, loan_amount, current_stage, stage_status, submission_date, interest_basis, interest_rate, tenure_months) VALUES "
            + "(1, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(2, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(3, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(4, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(5, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(6, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(7, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(8, 1, 1, 0.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3),"
            + "(9, 1, 1, 10000.00, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3)");

        jdbc.update("INSERT INTO sn_legacy.guarantors (id, aadhar, business, name, phone, relation, loan_application_id) VALUES "
            + "(1, '888877776666', 'Shop', 'Synth G1', '9876511111', 'BROTHER', 1)");
        jdbc.update("INSERT INTO sn_legacy.televerification_records (id, loan_application_id, applicant_overall_status, guarantor1_overall_status, verification_date) VALUES "
            + "(1, 1, 'VERIFIED', 'VERIFIED', '2026-01-01')");
        jdbc.update("INSERT INTO sn_legacy.shop_verification_records (id, loan_application_id, shop_address_verified, business_activity_verified, shop_existence_verified, overall_status, remarks, verification_date) VALUES "
            + "(1, 1, b'1', b'1', b'1', 'APPROVED', 'Ok', '2026-01-01')");
        jdbc.update("INSERT INTO sn_legacy.processing_fee_records (id, loan_application_id, amount_paid, fee_percent, calculated_fee) VALUES "
            + "(1, 1, 450.00, 4.50, 450.00)");

        jdbc.update("INSERT INTO sn_legacy.disbursement_records (id, disbursed_amount, disbursement_date, loan_application_id, payment_method, transaction_reference, collection_agent_user_id) VALUES "
            + "(1, 10000.00, '2026-01-01', 1, 'BANK_TRANSFER', 'D-1', '10001'),"
            + "(2, 10000.00, '2026-01-01', 2, 'CASH', NULL, '10001'),"
            + "(3, 10000.00, '2026-01-01', 3, 'CASH', NULL, '10001'),"
            + "(4, 10000.00, '2026-01-01', 4, 'CASH', NULL, '10001'),"
            + "(5, 10000.00, '2026-01-01', 5, 'CASH', NULL, '10001'),"
            + "(6, 10000.00, '2026-01-01', 6, 'CASH', NULL, '10001'),"
            + "(7, 10000.00, NULL, 7, 'CASH', NULL, '10001'),"
            + "(9, 10000.00, '2026-01-01', 9, 'CASH', NULL, '10001')");

        jdbc.update("INSERT INTO sn_legacy.loan_schedule (id, loan_application_id, interest_rate, interest_rate_input, interest_basis, disbursed_amount, disbursed_date, interest_amount, total_amount, total_paid_amount, total_outstanding_amount, penalty_amount, tenure, status) VALUES "
            + "(1, 1, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 300.00, 10300.00, 0.00, 3, 'ACTIVE'),"
            + "(2, 2, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 250.00, 10450.00, 100.00, 3, 'ACTIVE'),"
            + "(3, 3, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 0.00, 10600.00, 0.00, 3, 'ACTIVE'),"
            + "(4, 4, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 10200.00, 0.00, 0.00, 3, 'FORECLOSED'),"
            + "(5, 5, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 10600.00, 0.00, 0.00, 3, 'CLOSED'),"
            + "(6, 6, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 12000.00, 0.00, 0.00, 3, 'ACTIVE'),"
            + "(7, 7, 24.0, 2.0000, 'MONTHLY', 10000.00, NULL, 600.00, 10600.00, 0.00, 10600.00, 0.00, 3, 'ACTIVE'),"
            + "(9, 9, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 100.00, 10500.00, 0.00, 3, 'ACTIVE')");

        // I2: open penalty 100 + waived penalty 50
        jdbc.update("INSERT INTO sn_legacy.penalty (id, create_date, update_date, update_by, loan_application_id, penalty_amount, paid_amount, penalty_period, status, reason) VALUES "
            + "(1, '2026-02-01 10:00:00', NULL, NULL, 2, 100.00, 100.00, '2026-02', 'PENALTY_PAID', 'Late'),"
            + "(2, '2026-02-02 10:00:00', '2026-02-03 10:00:00', 3, 2, 50.00, 0.00, '2026-03', 'PENALTY_WAIVED', 'Waived')");

        // I1, I2, I3 (payment + reversal), I4 (last payment on a FORECLOSED schedule is the settlement:
        // 10200 against 10600 outstanding gives a 400 rebate), I5 (full pay), I6 (overpay), I7 (txn without date)
        jdbc.update("INSERT INTO sn_legacy.loan_transaction (id, create_date, loan_application_id, paid_amount, transaction_type, payment_method, reference_number, collected_by_user_id) VALUES "
            + "(1, '2026-01-10 10:00:00', 1, 150.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001'),"
            + "(2, '2026-01-11 10:00:00', 1, 150.00, 'PAYMENT_ADDED', 'UPI', 'UTR-1', '10001'),"
            + "(3, '2026-02-05 10:00:00', 2, 250.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001'),"
            + "(4, '2026-01-15 10:00:00', 3, 500.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001'),"
            + "(5, '2026-01-16 10:00:00', 3, 500.00, 'PAYMENT_REVERSAL', 'CASH', NULL, '10001'),"
            + "(6, '2026-02-10 10:00:00', 5, 10600.00, 'PAYMENT_ADDED', 'UPI', 'UTR-5', '10001'),"
            + "(7, '2026-02-10 10:00:00', 6, 12000.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001'),"
            + "(8, '2026-02-01 10:00:00', 4, 10200.00, 'PAYMENT_ADDED', 'BANK_TRANSFER', 'FCL-4', '10003'),"
            + "(9, NULL, 9, 100.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001')");

        jdbc.update("INSERT INTO sn_legacy.agent_customer_assignments (id, agent_user_id, loan_application_id, allocation_type, valid_from, assigned_by) VALUES "
            + "(1, '10001', 1, 'PERMANENT', '2026-01-01', '10003')");
    }
}
