package com.shreenidhi.microfin.group.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.MicrofinApplication;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * End-to-end Testcontainers tests for T-14 Part 2 (G1–G9, G11) using 100% synthetic group loan fixtures.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GroupLoanMigrationIntegrationTest {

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
    private static Long centreId;
    private static Long m1Id;
    private static Long m2Id;
    private static Long m3Id;
    private static Long m4Id;
    private static Long m5Id;
    private static Long m6Id;
    private static Long m7Id;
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

        String jdbcUrl = "jdbc:mysql://" + mysql.getHost() + ":" + mysql.getMappedPort(3306)
            + "/sn_core?serverTimezone=Asia/Kolkata&allowPublicKeyRetrieval=true&useSSL=false";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
            jdbcUrl, TestcontainersConfiguration.MIGRATE_USER, MIGRATE_PW));

        // 1. Verify G11: group migration beans are NOT loaded when migration profile is inactive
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
            assertThat(fwCtx.containsBean("groupLoanMigrationService")).isFalse();
            assertThat(fwCtx.containsBean("groupLoanMigrationRunner")).isFalse();
        }

        seedTargetMastersAndStaging();
        seedLegacyFixtures();

        // 2. Boot migration profile scoped to group loans (runs GroupLoanMigrationRunner once)
        migrationCtx = new SpringApplicationBuilder(MicrofinApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("migration")
            .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test-mig-group", Map.ofEntries(
                    Map.entry("spring.config.import", ""),
                    Map.entry("spring.datasource.url", jdbcUrl),
                    Map.entry("spring.datasource.username", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("spring.datasource.password", MIGRATE_PW),
                    Map.entry("FLYWAY_USER", TestcontainersConfiguration.MIGRATE_USER),
                    Map.entry("FLYWAY_PASSWORD", MIGRATE_PW),
                    Map.entry("spring.flyway.enabled", "false"),
                    Map.entry("app.migration.scope", "group"),
                    Map.entry("app.migration.exit-jvm", "false"),
                    Map.entry("app.auth.token.secret", JWT_SECRET),
                    Map.entry("app.files.signing-key", SIGNING_KEY)
                ))))
            .run();
        firstRunCounts = jdbc.queryForMap(
            "SELECT status, counts_json FROM sn_legacy.migration_run WHERE step_name = '04b-group-loans-replay' ORDER BY id DESC LIMIT 1");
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
    void g1_weeklyLoanDisbursementScheduleReceiptsAndBalancedJournal() {
        assertThat(firstRunCounts.get("status")).isEqualTo("SUCCESS");
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, principal, total_interest, total_receivable, repayment_frequency, "
                + "start_date, instalment_count, cached_outstanding, status "
                + "FROM sn_group.loan_account WHERE migrated_from = '1'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat((BigDecimal) loan.get("principal")).isEqualByComparingTo("10000.00");
        assertThat((BigDecimal) loan.get("total_interest")).isEqualByComparingTo("600.00");
        assertThat((BigDecimal) loan.get("total_receivable")).isEqualByComparingTo("10600.00");
        assertThat(loan.get("repayment_frequency")).isEqualTo("WEEKLY");
        assertThat(((Number) loan.get("instalment_count")).intValue()).isEqualTo(12);
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("9600.00");
        assertThat(loan.get("status")).isEqualTo(LoanStatus.ACTIVE.name());

        java.sql.Date firstDue = jdbc.queryForObject(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            java.sql.Date.class, loanId);
        assertThat(firstDue.toLocalDate().toString()).isEqualTo("2026-01-08");

        Integer rcpts = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_receipt WHERE loan_id = ? AND status = 'POSTED'", Integer.class, loanId);
        assertThat(rcpts).isEqualTo(2);

        Map<String, Object> fee = jdbc.queryForMap(
            "SELECT fee_amount, other_fee_amount, amount_paid, status FROM sn_group.processing_fee WHERE application_id = "
                + "(SELECT application_id FROM sn_group.loan_account WHERE id = ?)",
            loanId);
        assertThat((BigDecimal) fee.get("fee_amount")).isEqualByComparingTo("200.00");
        assertThat((BigDecimal) fee.get("other_fee_amount")).isEqualByComparingTo("50.00");
        assertThat((BigDecimal) fee.get("amount_paid")).isEqualByComparingTo("200.00");
        assertThat(fee.get("status")).isEqualTo("PAID");

        BigDecimal dr = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_group.journal_line WHERE direction = 'DEBIT'", BigDecimal.class);
        BigDecimal cr = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_group.journal_line WHERE direction = 'CREDIT'", BigDecimal.class);
        assertThat(dr).isGreaterThan(BigDecimal.ZERO).isEqualByComparingTo(cr);
    }

    @Test
    @Order(2)
    void g2_dailyAndMonthlyLoansKeepFrequencyAndFirstDueDate() {
        Map<String, Object> daily = jdbc.queryForMap(
            "SELECT id, repayment_frequency, instalment_count FROM sn_group.loan_account WHERE migrated_from = '2'");
        assertThat(daily.get("repayment_frequency")).isEqualTo("DAILY");
        assertThat(((Number) daily.get("instalment_count")).intValue()).isEqualTo(90);
        java.sql.Date dailyFirstDue = jdbc.queryForObject(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            java.sql.Date.class, ((Number) daily.get("id")).longValue());
        assertThat(dailyFirstDue.toLocalDate().toString()).isEqualTo("2026-01-02");

        Map<String, Object> monthly = jdbc.queryForMap(
            "SELECT id, repayment_frequency, instalment_count FROM sn_group.loan_account WHERE migrated_from = '3'");
        assertThat(monthly.get("repayment_frequency")).isEqualTo("MONTHLY");
        assertThat(((Number) monthly.get("instalment_count")).intValue()).isEqualTo(3);
        java.sql.Date monthlyFirstDue = jdbc.queryForObject(
            "SELECT due_date FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            java.sql.Date.class, ((Number) monthly.get("id")).longValue());
        assertThat(monthlyFirstDue.toLocalDate().toString()).isEqualTo("2026-02-01");
    }

    @Test
    @Order(3)
    void g3_openPaidAndWaivedPenaltiesMatchNetFixture() {
        Long loanId = jdbc.queryForObject(
            "SELECT id FROM sn_group.loan_account WHERE migrated_from = '4'", Long.class);
        Integer penaltyCharges = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_charge WHERE loan_id = ? AND charge_type = 'PENALTY'",
            Integer.class, loanId);
        Integer waiverCharges = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_charge WHERE loan_id = ? AND charge_type = 'WAIVER'",
            Integer.class, loanId);
        // 4 legacy penalty rows -> 4 PENALTY charges (partly-paid-then-waived GPEN-6 stays 1 charge + 1 WAIVER).
        assertThat(penaltyCharges).isEqualTo(4);
        assertThat(waiverCharges).isEqualTo(2);

        Map<String, Object> gp6 = jdbc.queryForMap(
            "SELECT id, amount FROM sn_group.loan_charge "
                + "WHERE loan_id = ? AND charge_type = 'PENALTY' AND reason LIKE '%[MIG:GPEN-6]%'",
            loanId);
        assertThat((BigDecimal) gp6.get("amount")).isEqualByComparingTo("80.00");
        BigDecimal gp6Waiver = jdbc.queryForObject(
            "SELECT amount FROM sn_group.loan_charge WHERE reverses_charge_id = ? AND charge_type = 'WAIVER'",
            BigDecimal.class, ((Number) gp6.get("id")).longValue());
        assertThat(gp6Waiver).isEqualByComparingTo("-50.00");

        BigDecimal netPenalty = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_group.loan_charge "
                + "WHERE loan_id = ? AND charge_type IN ('PENALTY', 'WAIVER')",
            BigDecimal.class, loanId);
        assertThat(netPenalty).isEqualByComparingTo("205.00");

        BigDecimal penAllocated = jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_group.loan_allocation a "
                + "JOIN sn_group.loan_receipt r ON r.id = a.receipt_id "
                + "WHERE r.loan_id = ? AND a.kind = 'PENALTY'",
            BigDecimal.class, loanId);
        assertThat(penAllocated).isEqualByComparingTo("105.00");
    }

    @Test
    @Order(4)
    void g4_emiOnlyPaymentLeavesOpenPenaltyUntouched() {
        Long loanId = jdbc.queryForObject(
            "SELECT id FROM sn_group.loan_account WHERE migrated_from = '5'", Long.class);
        BigDecimal penAllocated = jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_group.loan_allocation a "
                + "JOIN sn_group.loan_receipt r ON r.id = a.receipt_id "
                + "WHERE r.loan_id = ? AND a.kind = 'PENALTY'",
            BigDecimal.class, loanId);
        assertThat(penAllocated).isEqualByComparingTo("0.00");

        BigDecimal emiAllocated = jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_group.loan_allocation a "
                + "JOIN sn_group.loan_receipt r ON r.id = a.receipt_id "
                + "WHERE r.loan_id = ? AND a.kind IN ('INTEREST', 'PRINCIPAL')",
            BigDecimal.class, loanId);
        assertThat(emiAllocated).isEqualByComparingTo("500.00");
    }

    @Test
    @Order(5)
    void g5_foreclosedLoanWithRebateAndWaivedPenalty() {
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, status, cached_outstanding FROM sn_group.loan_account WHERE migrated_from = '6'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat(loan.get("status")).isEqualTo(LoanStatus.FORECLOSED.name());
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("0.00");

        BigDecimal rebate = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_group.loan_charge WHERE loan_id = ? AND charge_type = 'REBATE'",
            BigDecimal.class, loanId);
        assertThat(rebate).isEqualByComparingTo("-200.00");

        BigDecimal waiver = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM sn_group.loan_charge WHERE loan_id = ? AND charge_type = 'WAIVER'",
            BigDecimal.class, loanId);
        assertThat(waiver).isEqualByComparingTo("-100.00");

        Integer fclRows = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.foreclosure WHERE loan_id = ? AND status = 'SETTLED'",
            Integer.class, loanId);
        assertThat(fclRows).isEqualTo(1);
    }

    @Test
    @Order(6)
    void g6_fullyPaidLoanClosesWithStatusHistory() {
        Map<String, Object> loan = jdbc.queryForMap(
            "SELECT id, status, cached_outstanding FROM sn_group.loan_account WHERE migrated_from = '7'");
        Long loanId = ((Number) loan.get("id")).longValue();
        assertThat(loan.get("status")).isEqualTo(LoanStatus.CLOSED.name());
        assertThat((BigDecimal) loan.get("cached_outstanding")).isEqualByComparingTo("0.00");

        Integer hist = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_status_history WHERE loan_id = ? AND to_status = 'CLOSED'",
            Integer.class, loanId);
        assertThat(hist).isEqualTo(1);
    }

    @Test
    @Order(7)
    void g7_and_g8_missingDisbursementMissingRateAndOneTimeFormula() {
        // G7: No disbursement -> skipped & listed; missing rate -> skipped & listed; zero orphan DISBURSED apps
        assertThat(countWhere("sn_group.loan_account", "migrated_from = '8'")).isEqualTo(0);
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '8'")).isEqualTo(0);
        assertThat(countDiff("ML-8", "MISSING_DISBURSEMENT")).isEqualTo(1);

        assertThat(countWhere("sn_group.loan_account", "migrated_from = '9'")).isEqualTo(0);
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '9'")).isEqualTo(0);
        assertThat(countDiff("ML-9", "MISSING_RATE")).isEqualTo(1);

        // G8: NULL basis matching formula on loan_amount -> migrated even when disbursed_amount != loan_amount;
        // blank stage on disbursed loan -> NULL current_stage + STAGE_NOT_SET diff.
        Map<String, Object> app10 = jdbc.queryForMap(
            "SELECT rate_basis, current_stage FROM sn_group.member_loan_application WHERE migrated_from = '10'");
        assertThat(app10.get("rate_basis")).isEqualTo("MONTHLY");
        assertThat(app10.get("current_stage")).isNull();
        assertThat(countDiff("ML-10", "STAGE_NOT_SET")).isEqualTo(1);
        String basis10 = jdbc.queryForObject(
            "SELECT rate_basis FROM sn_group.loan_account WHERE migrated_from = '10'", String.class);
        assertThat(basis10).isEqualTo("MONTHLY");

        assertThat(countWhere("sn_group.loan_account", "migrated_from = '11'")).isEqualTo(0);
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '11'")).isEqualTo(0);
        assertThat(countDiff("ML-11", "INVALID_ONE_TIME_INTEREST")).isEqualTo(1);

        // Applied unknown stage -> NULL stage + STAGE_NOT_SET diff; Rejected -> REJECTED status
        Map<String, Object> app12 = jdbc.queryForMap(
            "SELECT status, current_stage FROM sn_group.member_loan_application WHERE migrated_from = '12'");
        assertThat(app12.get("status")).isEqualTo("IN_PROGRESS");
        assertThat(app12.get("current_stage")).isNull();
        assertThat(countDiff("ML-12", "STAGE_NOT_SET")).isEqualTo(1);

        String app13Status = jdbc.queryForObject(
            "SELECT status FROM sn_group.member_loan_application WHERE migrated_from = '13'", String.class);
        assertThat(app13Status).isEqualTo("REJECTED");

        // §2 rule 10: APPLIED with missing rate/basis/tenure/frequency is still copied (GL-STD defaults)
        String app14Status = jdbc.queryForObject(
            "SELECT status FROM sn_group.member_loan_application WHERE migrated_from = '14'", String.class);
        assertThat(app14Status).isEqualTo("IN_PROGRESS");
        assertThat(countDiff("ML-14", "TERMS_DEFAULTED")).isEqualTo(1);

        // §3 row 3: second open APPLIED loan for same member detected up front with readable code
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '15'")).isEqualTo(0);
        assertThat(countDiff("ML-15", "MEMBER_HAS_OPEN_APPLICATION")).isEqualTo(1);

        // §10 edge cases: pre-disbursement payment and over-receivable payment roll back that loan and list it
        assertThat(countWhere("sn_group.loan_account", "migrated_from = '16'")).isEqualTo(0);
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '16'")).isEqualTo(0);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff WHERE legacy_key = 'ML-16' AND entity_kind = 'LOAN_REPLAY_CONFLICT' AND new_value = 'QUARANTINED'",
            Integer.class)).isEqualTo(1);

        assertThat(countWhere("sn_group.loan_account", "migrated_from = '17'")).isEqualTo(0);
        assertThat(countWhere("sn_group.member_loan_application", "migrated_from = '17'")).isEqualTo(0);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff WHERE legacy_key = 'ML-17' AND entity_kind = 'LOAN_REPLAY_CONFLICT' AND new_value = 'QUARANTINED'",
            Integer.class)).isEqualTo(1);

        // §10 edge case: unmapped legacy collector maps to system user (1) and is listed
        Long gr102Collector = jdbc.queryForObject(
            "SELECT collected_by FROM sn_group.loan_receipt WHERE migrated_from = 'GR-102'", Long.class);
        assertThat(gr102Collector).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff WHERE legacy_key = 'ML-1' AND entity_kind = 'STAFF_UNMAPPED' AND figure = 'collected_by'",
            Integer.class)).isEqualTo(1);

        // §10 edge case: loan_collection row with no receipt is replayed as one payment of its amount on its date
        Long loan2Id = jdbc.queryForObject(
            "SELECT id FROM sn_group.loan_account WHERE migrated_from = '2'", Long.class);
        Map<String, Object> gcol = jdbc.queryForMap(
            "SELECT loan_id, amount, receipt_date FROM sn_group.loan_receipt WHERE migrated_from = 'GCOL-1'");
        assertThat(((Number) gcol.get("loan_id")).longValue()).isEqualTo(loan2Id);
        assertThat(new BigDecimal(gcol.get("amount").toString())).isEqualByComparingTo("200.00");
        assertThat(gcol.get("receipt_date").toString()).isEqualTo("2026-01-10");
        assertThat(jdbc.queryForObject(
            "SELECT COALESCE(SUM(a.amount), 0) FROM sn_group.loan_allocation a "
                + "JOIN sn_group.loan_receipt r ON r.id = a.receipt_id WHERE r.migrated_from = 'GCOL-1'",
            BigDecimal.class)).isEqualByComparingTo("200.00");

        // §10 edge case: foreclosure row for a loan that is not FORECLOSED in legacy is listed; loan migrated without it
        Long loan3Id = jdbc.queryForObject(
            "SELECT id FROM sn_group.loan_account WHERE migrated_from = '3'", Long.class);
        assertThat(jdbc.queryForObject(
            "SELECT status FROM sn_group.loan_account WHERE id = ?", String.class, loan3Id)).isEqualTo("ACTIVE");
        assertThat(countWhere("sn_group.foreclosure", "loan_id = " + loan3Id)).isEqualTo(0);
        assertThat(countDiff("ML-3", "LOAN_NOT_FORECLOSED")).isEqualTo(1);
    }

    @Test
    @Order(8)
    void g9_secondRunIsIdempotentAcrossAllTables() {
        int loansBefore = countTable("sn_group.loan_account");
        int appsBefore = countTable("sn_group.member_loan_application");
        int rcptsBefore = countTable("sn_group.loan_receipt");
        int chargesBefore = countTable("sn_group.loan_charge");
        int jrnlBefore = countTable("sn_group.journal_entry");
        int teleBefore = countTable("sn_group.tele_verification");
        int feeBefore = countTable("sn_group.processing_fee");
        int disbBefore = countTable("sn_group.disbursement");
        int fclBefore = countTable("sn_group.foreclosure");
        java.util.List<Map<String, Object>> diffsBefore = jdbc.queryForList(
            "SELECT loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference "
                + "FROM sn_legacy.migration_diff WHERE loan_type = 'GROUP'");
        Long maxRunBefore = jdbc.queryForObject(
            "SELECT COALESCE(MAX(run_id), 0) FROM sn_legacy.migration_diff", Long.class);

        GroupLoanMigrationService service = migrationCtx.getBean(GroupLoanMigrationService.class);
        Map<String, Object> second = service.migrateGroupLoans();
        assertThat(second.get("loansMigrated")).isEqualTo(0);
        assertThat(second.get("loansSkippedExisting")).isEqualTo(8);

        assertThat(countTable("sn_group.loan_account")).isEqualTo(loansBefore);
        assertThat(countTable("sn_group.member_loan_application")).isEqualTo(appsBefore);
        assertThat(countTable("sn_group.loan_receipt")).isEqualTo(rcptsBefore);
        assertThat(countTable("sn_group.loan_charge")).isEqualTo(chargesBefore);
        assertThat(countTable("sn_group.journal_entry")).isEqualTo(jrnlBefore);
        assertThat(countTable("sn_group.tele_verification")).isEqualTo(teleBefore);
        assertThat(countTable("sn_group.processing_fee")).isEqualTo(feeBefore);
        assertThat(countTable("sn_group.disbursement")).isEqualTo(disbBefore);
        assertThat(countTable("sn_group.foreclosure")).isEqualTo(fclBefore);

        // §10 "same report": migration_diff is per run; the second run re-lists only the skipped and
        // quarantined loans, every line identical to one from the first run, nothing new
        java.util.List<Map<String, Object>> diffsRun2 = jdbc.queryForList(
            "SELECT loan_type, entity_kind, legacy_key, figure, legacy_value, new_value, difference "
                + "FROM sn_legacy.migration_diff WHERE loan_type = 'GROUP' AND run_id > ?", maxRunBefore);
        assertThat(diffsRun2).isNotEmpty();
        assertThat(diffsBefore).containsAll(diffsRun2);
        assertThat(diffsRun2).extracting(r -> String.valueOf(r.get("legacy_key")))
            .doesNotContain("ML-1", "ML-2", "ML-3", "ML-4", "ML-5", "ML-6", "ML-7", "ML-10");
    }

    @Test
    @Order(9)
    void g11_migrationProfileRunsNoScheduledJobs() {
        assertThat(migrationCtx.containsBean("schedulingConfig")).isFalse();
        assertThat(migrationCtx.containsBean(
            "org.springframework.context.annotation.internalScheduledAnnotationProcessor")).isFalse();
    }

    private static int countTable(String table) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return c == null ? 0 : c;
    }

    private static int countWhere(String table, String where) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + where, Integer.class);
        return c == null ? 0 : c;
    }

    private static int countDiff(String legacyKey, String diffCode) {
        Integer c = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_legacy.migration_diff WHERE legacy_key = ? AND difference = ?",
            Integer.class, legacyKey, diffCode);
        return c == null ? 0 : c;
    }

    private static void seedTargetMastersAndStaging() {
        jdbc.update("INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES ('S2', 'State Two', 1, NOW(3), 1)");
        Long stateId = jdbc.queryForObject("SELECT id FROM sn_core.state WHERE code = 'S2'", Long.class);
        jdbc.update("INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by) VALUES (?, 'R02', 'Region Two', 1, NOW(3), 1)", stateId);
        Long regionId = jdbc.queryForObject("SELECT id FROM sn_core.region WHERE code = 'R02'", Long.class);
        jdbc.update("INSERT INTO sn_core.branch (region_id, code, name, loan_type, active, created_at, created_by) VALUES (?, 'B004', 'Group Branch', 'GROUP', 1, NOW(3), 1)", regionId);
        branchId = jdbc.queryForObject("SELECT id FROM sn_core.branch WHERE code = 'B004'", Long.class);

        jdbc.update("INSERT INTO sn_core.user_login (username, email, password_hash, must_reset_password, active, created_at, created_by) VALUES ('grp.agent', 'gagent@example.test', '!', 1, 1, NOW(3), 1)");
        Long login1 = jdbc.queryForObject("SELECT id FROM sn_core.user_login WHERE username = 'grp.agent'", Long.class);
        jdbc.update("INSERT INTO sn_core.users (login_id, first_name, employee_code, active, created_at, created_by) VALUES (?, 'GroupAgent', '10002', 1, NOW(3), 1)", login1);
        agentUserId = jdbc.queryForObject("SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, login1);

        jdbc.update("INSERT INTO sn_core.user_login (username, email, password_hash, must_reset_password, active, created_at, created_by) VALUES ('grp.mgr', 'gmgr@example.test', '!', 1, 1, NOW(3), 1)");
        Long login2 = jdbc.queryForObject("SELECT id FROM sn_core.user_login WHERE username = 'grp.mgr'", Long.class);
        jdbc.update("INSERT INTO sn_core.users (login_id, first_name, employee_code, active, created_at, created_by) VALUES (?, 'GroupMgr', '10003', 1, NOW(3), 1)", login2);
        mgrUserId = jdbc.queryForObject("SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, login2);

        jdbc.update("INSERT INTO sn_group.centre (centre_number, name, branch_id, meeting_day, status, migrated_from, created_at, created_by) "
            + "VALUES ('C001', 'Syn Centre', ?, 'MON', 'ACTIVE', '1', NOW(3), 1)", branchId);
        centreId = jdbc.queryForObject("SELECT id FROM sn_group.centre WHERE centre_number = 'C001'", Long.class);

        m1Id = insertMember("M001", "777700001101", "9876600001", "1");
        m2Id = insertMember("M002", "777700001102", "9876600002", "2");
        m3Id = insertMember("M003", "777700001103", "9876600003", "3");
        m4Id = insertMember("M004", "777700001104", "9876600004", "4");
        m5Id = insertMember("M005", "777700001105", "9876600005", "5");
        m6Id = insertMember("M006", "777700001106", "9876600006", "6");
        m7Id = insertMember("M007", "777700001107", "9876600007", "7");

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
            + "('CENTRE', 1, 'C001', 'sn_group', 'centre', ?, NOW(3)), "
            + "('MEMBER', 1, 'M001', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 2, 'M002', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 3, 'M003', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 4, 'M004', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 5, 'M005', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 6, 'M006', 'sn_group', 'member', ?, NOW(3)), "
            + "('MEMBER', 7, 'M007', 'sn_group', 'member', ?, NOW(3)), "
            + "('USER', 2, '10002', 'sn_core', 'users', ?, NOW(3)), "
            + "('USER', 3, '10003', 'sn_core', 'users', ?, NOW(3))",
            centreId, m1Id, m2Id, m3Id, m4Id, m5Id, m6Id, m7Id, agentUserId, mgrUserId);
    }

    private static Long insertMember(String num, String aadhaar, String phone, String mig) {
        jdbc.update("INSERT INTO sn_group.member "
            + "(member_number, aadhaar_number, first_name, last_name, date_of_birth, phone, branch_id, status, migrated_from, created_at, created_by) "
            + "VALUES (?, ?, 'Syn', ?, '1992-01-10', ?, ?, 'ACTIVE', ?, NOW(3), 1)",
            num, aadhaar, num, phone, branchId, mig);
        return jdbc.queryForObject("SELECT id FROM sn_group.member WHERE member_number = ?", Long.class, num);
    }

    private static void seedLegacyFixtures() {
        jdbc.execute("CREATE TABLE sn_legacy.member_loans ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, member_id VARCHAR(255) NOT NULL, "
            + "center_id VARCHAR(255) NOT NULL, loan_amount DECIMAL(15,2) NOT NULL, interest_rate DECIMAL(9,4) NULL, "
            + "interest_basis VARCHAR(20) NULL, tenure_months INT NULL, interest_amount DECIMAL(15,2) NULL, "
            + "total_payable_amount DECIMAL(15,2) NULL, emi_frequency VARCHAR(20) NULL, miscellenous_fee DECIMAL(15,2) NULL, "
            + "loan_purpose VARCHAR(200) NULL, stage VARCHAR(50) NULL, status VARCHAR(30) NOT NULL, "
            + "applied_date DATE NOT NULL, rejection_reason VARCHAR(500) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_televerification ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, call_date DATE NULL, "
            + "called_by VARCHAR(50) NULL, call_status VARCHAR(30) NULL, result VARCHAR(30) NULL, remarks VARCHAR(500) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_processing_fee ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, processing_fee DECIMAL(9,4) NULL, "
            + "fee_amount DECIMAL(15,2) NULL, fee_amount_received DECIMAL(15,2) NULL, payment_mode VARCHAR(30) NULL, "
            + "payment_status VARCHAR(20) NULL, paid_date DATE NULL, collected_by VARCHAR(50) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_disbursement ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, disbursed_amount DECIMAL(15,2) NOT NULL, "
            + "disbursed_date DATE NULL, payment_mode VARCHAR(30) NULL, reference_number VARCHAR(80) NULL, disbursed_by VARCHAR(50) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_emi ("
            + "id BIGINT PRIMARY KEY, emi_id VARCHAR(255) NULL, member_loan_id VARCHAR(255) NOT NULL, "
            + "installment_no INT NOT NULL, due_date DATE NOT NULL, emi_amount DECIMAL(15,2) NOT NULL, paid_amount DECIMAL(15,2) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_penalty ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, emi_id VARCHAR(255) NULL, "
            + "penalty_amount DECIMAL(15,2) NOT NULL, paid_amount DECIMAL(15,2) NULL, penalty_status VARCHAR(30) NOT NULL, "
            + "calculated_date DATE NULL, waived_at DATETIME NULL, waived_by VARCHAR(50) NULL, waive_reason VARCHAR(500) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_collection ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, receipt_id VARCHAR(40) NULL, "
            + "collected_amount DECIMAL(15,2) NULL, collection_date DATE NULL, payment_mode VARCHAR(30) NULL, collected_by VARCHAR(50) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_collection_receipt ("
            + "id BIGINT PRIMARY KEY, receipt_id VARCHAR(40) NOT NULL, member_loan_id VARCHAR(255) NOT NULL, "
            + "total_amount DECIMAL(15,2) NOT NULL, payment_mode VARCHAR(30) NULL, reference_number VARCHAR(80) NULL, "
            + "collected_by VARCHAR(50) NULL, collection_date DATE NULL, emi_only BIT(1) DEFAULT b'0', "
            + "emi_applied_amount DECIMAL(15,2) NULL, penalty_applied_amount DECIMAL(15,2) NULL)");
        jdbc.execute("CREATE TABLE sn_legacy.loan_foreclosure ("
            + "id BIGINT PRIMARY KEY, member_loan_id VARCHAR(255) NOT NULL, outstanding_amount DECIMAL(15,2) NULL, "
            + "penalty_amount DECIMAL(15,2) NULL, penalty_waived_amount DECIMAL(15,2) NULL, rebate_amount DECIMAL(15,2) NULL, "
            + "settlement_amount DECIMAL(15,2) NULL, settlement_date DATE NULL, payment_mode VARCHAR(30) NULL, "
            + "reference_number VARCHAR(80) NULL, approved_by VARCHAR(50) NULL, remarks VARCHAR(500) NULL)");

        jdbc.update("INSERT INTO sn_legacy.member_loans VALUES "
            + "(1, 'ML-1', 'M001', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 50.00, 'Weekly G1', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(2, 'ML-2', 'M002', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'DAILY', 0.00, 'Daily G2', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(3, 'ML-3', 'M003', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'Monthly G2', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(4, 'ML-4', 'M004', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'Penalties G3', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(5, 'ML-5', 'M005', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 0.00, 'EmiOnly G4', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(6, 'ML-6', 'M006', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'Foreclose G5', 'DISBURSED', 'FORECLOSED', '2026-01-01', NULL),"
            + "(7, 'ML-7', 'M007', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'Closed G6', 'DISBURSED', 'COMPLETED', '2026-01-01', NULL),"
            + "(8, 'ML-8', 'M001', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'NoDisb G7', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(9, 'ML-9', 'M002', 'C001', 10000.00, NULL, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'NoRate G7', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(10, 'ML-10', 'M003', 'C001', 10000.00, 2.0000, NULL, 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'OneTimeFit G8', '', 'ACTIVE', '2026-01-01', NULL),"
            + "(11, 'ML-11', 'M004', 'C001', 10000.00, 2.0000, NULL, 3, 900.00, 10900.00, 'MONTHLY', 0.00, 'OneTimeBad G8', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(12, 'ML-12', 'M001', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 0.00, 'AppliedApp', 'UNKNOWN_CUSTOM', 'APPLIED', '2026-01-05', NULL),"
            + "(13, 'ML-13', 'M002', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 0.00, 'RejectedApp', 'TELE_PENDING', 'REJECTED', '2026-01-06', 'Rejected synthetic'),"
            + "(14, 'ML-14', 'M005', 'C001', 8000.00, NULL, NULL, NULL, NULL, NULL, NULL, 0.00, 'AppliedNoTerms', 'APPLY', 'APPLIED', '2026-01-07', NULL),"
            + "(15, 'ML-15', 'M001', 'C001', 5000.00, 2.0000, 'MONTHLY', 3, 300.00, 5300.00, 'WEEKLY', 0.00, 'DupOpenApp', 'APPLY', 'APPLIED', '2026-01-08', NULL),"
            + "(16, 'ML-16', 'M006', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'PreDisbPay', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),"
            + "(17, 'ML-17', 'M007', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'OverReceivable', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL)");

        jdbc.update("INSERT INTO sn_legacy.loan_televerification VALUES "
            + "(1, 'ML-1', '2026-01-01', '10002', 'SUCCESS', 'VERIFIED', 'Call verified')");
        jdbc.update("INSERT INTO sn_legacy.loan_processing_fee VALUES "
            + "(1, 'ML-1', 2.0000, 200.00, 200.00, 'CASH', 'PAID', '2026-01-01', '10002')");

        // Disbursements (no row for ML-8 -> G7; ML-10 disbursed 9800 != loan_amount 10000 to verify single Rule 16 check)
        jdbc.update("INSERT INTO sn_legacy.loan_disbursement VALUES "
            + "(1, 'ML-1', 10000.00, '2026-01-01', 'BANK_TRANSFER', 'GD-1', '10002'),"
            + "(2, 'ML-2', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(3, 'ML-3', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(4, 'ML-4', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(5, 'ML-5', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(6, 'ML-6', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(7, 'ML-7', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(10, 'ML-10', 9800.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(11, 'ML-11', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),"
            + "(16, 'ML-16', 10000.00, '2026-01-10', 'CASH', NULL, '10002'),"
            + "(17, 'ML-17', 10000.00, '2026-01-01', 'CASH', NULL, '10002')");

        // First due dates for weekly & monthly loans
        jdbc.update("INSERT INTO sn_legacy.loan_emi VALUES "
            + "(1, 'E-1-1', 'ML-1', 1, '2026-01-08', 815.38, 0.00),"
            + "(2, 'E-3-1', 'ML-3', 1, '2026-02-01', 3533.33, 0.00),"
            + "(3, 'E-4-1', 'ML-4', 1, '2026-02-01', 3533.33, 0.00),"
            + "(4, 'E-5-1', 'ML-5', 1, '2026-01-08', 815.38, 0.00),"
            + "(5, 'E-6-1', 'ML-6', 1, '2026-02-01', 3533.33, 0.00),"
            + "(6, 'E-7-1', 'ML-7', 1, '2026-02-01', 3533.33, 0.00),"
            + "(7, 'E-10-1', 'ML-10', 1, '2026-02-01', 3533.33, 0.00),"
            + "(8, 'E-16-1', 'ML-16', 1, '2026-02-10', 3533.33, 0.00),"
            + "(9, 'E-17-1', 'ML-17', 1, '2026-02-01', 3533.33, 0.00)");

        // G3: open 100 (2026-02-05), paid 75 (2026-02-01), full waiver 50 (2026-02-02 -> 2026-02-03),
        // and partly-paid-then-waived 80 / 30 (2026-01-30, GR-400 pays 30 on 2026-01-31, remaining 50 waived 2026-02-03)
        jdbc.update("INSERT INTO sn_legacy.loan_penalty VALUES "
            + "(1, 'ML-4', 'E-4-1', 100.00, 0.00, 'UNPAID', '2026-02-05', NULL, NULL, 'Open penalty'),"
            + "(2, 'ML-4', 'E-4-1', 75.00, 75.00, 'PAID', '2026-02-01', NULL, NULL, 'Paid penalty'),"
            + "(3, 'ML-4', 'E-4-1', 50.00, 0.00, 'WAIVED', '2026-02-02', '2026-02-03 10:00:00', '10003', 'Waived penalty'),"
            + "(4, 'ML-5', 'E-5-1', 100.00, 0.00, 'UNPAID', '2026-01-10', NULL, NULL, 'Untouched by emi_only'),"
            + "(5, 'ML-6', 'E-6-1', 100.00, 0.00, 'UNPAID', '2026-02-05', NULL, NULL, 'Foreclosure waives'),"
            + "(6, 'ML-4', 'E-4-1', 80.00, 30.00, 'WAIVED', '2026-01-30', '2026-02-03 10:00:00', '10003', 'Partly paid then waived')");

        // G1 (2 receipts; GR-102 unmapped collector 99999 -> system user 1), G3, G4, G6, ML-16 pre-disb, ML-17 over-receivable
        jdbc.update("INSERT INTO sn_legacy.loan_collection_receipt VALUES "
            + "(1, 'GR-101', 'ML-1', 500.00, 'CASH', NULL, '10002', '2026-01-08', b'0', 500.00, 0.00),"
            + "(2, 'GR-102', 'ML-1', 500.00, 'UPI', 'GUTR-102', '99999', '2026-01-15', b'0', 500.00, 0.00),"
            + "(3, 'GR-401', 'ML-4', 300.00, 'CASH', NULL, '10002', '2026-02-04', b'0', 225.00, 75.00),"
            + "(4, 'GR-501', 'ML-5', 500.00, 'CASH', NULL, '10002', '2026-01-12', b'1', 500.00, 0.00),"
            + "(5, 'GR-701', 'ML-7', 10600.00, 'BANK_TRANSFER', 'GBNK-701', '10002', '2026-02-10', b'0', 10600.00, 0.00),"
            + "(6, 'GR-400', 'ML-4', 30.00, 'CASH', NULL, '10002', '2026-01-31', b'0', 0.00, 30.00),"
            + "(7, 'GR-1601', 'ML-16', 500.00, 'CASH', NULL, '10002', '2026-01-05', b'0', 500.00, 0.00),"
            + "(8, 'GR-1701', 'ML-17', 11000.00, 'CASH', NULL, '10002', '2026-01-15', b'0', 11000.00, 0.00)");

        // §10: receiptless loan_collection row on ML-2 -> one payment of 200 on 2026-01-10 (GCOL-1)
        jdbc.update("INSERT INTO sn_legacy.loan_collection VALUES "
            + "(1, 'ML-2', NULL, 200.00, '2026-01-10', 'CASH', '10002')");

        // G5 foreclosure with waived penalty 100 + rebate 200 -> 10400 settlement;
        // §10: foreclosure row on ML-3, which is ACTIVE in legacy -> listed, loan migrated without it
        jdbc.update("INSERT INTO sn_legacy.loan_foreclosure VALUES "
            + "(1, 'ML-6', 10600.00, 100.00, 100.00, 200.00, 10400.00, '2026-02-15', 'UPI', 'GFCL-6', '10003', 'Syn group foreclosure'),"
            + "(2, 'ML-3', 10600.00, 0.00, 0.00, 0.00, 10600.00, '2026-02-20', 'CASH', NULL, '10003', 'Syn stray foreclosure')");
    }
}
