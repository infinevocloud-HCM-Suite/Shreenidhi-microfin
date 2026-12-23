package com.shreenidhi.microfin.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I1 (version applied), I2, I3, I5–I18, I20 for T-54 (V26 remaining target tables). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RemainingTargetTablesSchemaIntegrationTest {

    private static final List<String> ALL_20_TABLES = List.of(
        "sn_core.report_schedule", "sn_core.report_download_log",
        "sn_business.document_verification", "sn_business.document_check",
        "sn_business.tele_verification", "sn_business.processing_fee",
        "sn_business.shop_verification", "sn_business.disbursement",
        "sn_group.member", "sn_group.nominee", "sn_group.member_file",
        "sn_group.centre", "sn_group.centre_agent", "sn_group.centre_member",
        "sn_group.centre_size_request", "sn_group.member_loan_application",
        "sn_group.loan_document", "sn_group.tele_verification",
        "sn_group.processing_fee", "sn_group.disbursement"
    );

    private static final Set<String> INSERT_ONLY_6 = Set.of(
        "sn_core.report_download_log",
        "sn_business.document_verification",
        "sn_business.document_check",
        "sn_business.tele_verification",
        "sn_business.shop_verification",
        "sn_group.tele_verification"
    );

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    JdbcTemplate appJdbc;

    private JdbcTemplate migrateJdbc;
    private long branchId;

    @BeforeEach
    void setUp() {
        migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        migrateJdbc.update("INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES ('KA', 'Karnataka', 1, NOW(3), 1)");
        Long stateId = migrateJdbc.queryForObject("SELECT id FROM sn_core.state WHERE code = 'KA'", Long.class);
        migrateJdbc.update("INSERT INTO sn_core.region (state_id, code, name, active, created_at, created_by) VALUES (?, 'BLR', 'Bengaluru', 1, NOW(3), 1)", stateId);
        Long regionId = migrateJdbc.queryForObject("SELECT id FROM sn_core.region WHERE code = 'BLR'", Long.class);
        migrateJdbc.update("INSERT INTO sn_core.branch (region_id, code, name, loan_type, active, created_at, created_by) VALUES (?, 'B01', 'Main', 'BOTH', 1, NOW(3), 1)", regionId);
        branchId = migrateJdbc.queryForObject("SELECT id FROM sn_core.branch WHERE code = 'B01'", Long.class);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        migrateJdbc.update("DELETE FROM sn_core.report_download_log");
        migrateJdbc.update("DELETE FROM sn_core.report_schedule");
        migrateJdbc.update("DELETE FROM sn_business.disbursement");
        migrateJdbc.update("DELETE FROM sn_business.shop_verification");
        migrateJdbc.update("DELETE FROM sn_business.processing_fee");
        migrateJdbc.update("DELETE FROM sn_business.tele_verification");
        migrateJdbc.update("DELETE FROM sn_business.document_check");
        migrateJdbc.update("DELETE FROM sn_business.document_verification");
        migrateJdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            migrateJdbc.update("DELETE FROM " + schema + ".foreclosure");
            migrateJdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_line");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            migrateJdbc.update("DELETE FROM " + schema + ".cash_handover");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_installment");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_status_history");
        }
        migrateJdbc.update("DELETE FROM sn_business.loan_account");
        migrateJdbc.update("DELETE FROM sn_business.application_file");
        migrateJdbc.update("DELETE FROM sn_business.guarantor");
        migrateJdbc.update("DELETE FROM sn_business.guarantor_lock");
        migrateJdbc.update("DELETE FROM sn_business.loan_application");
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_group.disbursement");
        migrateJdbc.update("DELETE FROM sn_group.processing_fee");
        migrateJdbc.update("DELETE FROM sn_group.tele_verification");
        migrateJdbc.update("DELETE FROM sn_group.loan_document");
        migrateJdbc.update("DELETE FROM sn_group.loan_account");
        migrateJdbc.update("DELETE FROM sn_group.member_loan_application");
        migrateJdbc.update("DELETE FROM sn_group.centre_size_request");
        migrateJdbc.update("DELETE FROM sn_group.centre_member");
        migrateJdbc.update("DELETE FROM sn_group.centre_agent");
        migrateJdbc.update("DELETE FROM sn_group.centre");
        migrateJdbc.update("DELETE FROM sn_group.member_file");
        migrateJdbc.update("DELETE FROM sn_group.nominee");
        migrateJdbc.update("DELETE FROM sn_group.member");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I2, I3
    void all20TablesFollowConventionsAndHaveNoCrossSchemaForeignKeys() {
        for (String qualified : ALL_20_TABLES) {
            String[] parts = qualified.split("\\.");
            String schema = parts[0];
            String table = parts[1];

            String collation = migrateJdbc.queryForObject(
                "SELECT table_collation FROM information_schema.tables WHERE table_schema = ? AND table_name = ?",
                String.class, schema, table);
            assertThat(collation).as("collation of %s", qualified).isEqualTo("utf8mb4_0900_ai_ci");

            List<String> cols = migrateJdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_schema = ? AND table_name = ?",
                String.class, schema, table);
            assertThat(cols).as("audit columns on %s", qualified)
                .contains("created_at", "created_by", "updated_at", "updated_by");

            Integer badFloats = migrateJdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_schema = ? AND table_name = ? AND data_type IN ('float', 'double')",
                Integer.class, schema, table);
            assertThat(badFloats).as("float/double columns on %s", qualified).isZero();

            List<Map<String, Object>> badMoney = migrateJdbc.queryForList(
                "SELECT column_name, column_type FROM information_schema.columns "
                    + "WHERE table_schema = ? AND table_name = ? AND data_type = 'decimal' "
                    + "AND (column_name LIKE '%amount%' OR column_name LIKE '%income%') "
                    + "AND column_type <> 'decimal(15,2)'",
                schema, table);
            assertThat(badMoney).as("money precision on %s", qualified).isEmpty();

            Integer crossSchemaFks = migrateJdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.key_column_usage "
                    + "WHERE table_schema = ? AND table_name = ? "
                    + "AND referenced_table_schema IS NOT NULL AND referenced_table_schema <> table_schema",
                Integer.class, schema, table);
            assertThat(crossSchemaFks).as("cross-schema FKs on %s", qualified).isZero();
        }
    }

    @Test // I1 (V26 applied), I17 (the context of this class started with ddl-auto=validate after V26)
    void v26IsAppliedAndTheContextStartsOnIt() {
        Integer applied = migrateJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE version = '26' AND success = 1 "
                + "AND script = 'V26__T-54_remaining_target_tables.sql'", Integer.class);
        assertThat(applied).isEqualTo(1);
        assertThat(appJdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
    }

    @Test // I5
    void appUserGrantsMatchInsertOnlyVsMutableAllowlists() {
        for (String qualified : ALL_20_TABLES) {
            if (INSERT_ONLY_6.contains(qualified)) {
                assertThatThrownBy(() -> appJdbc.update("UPDATE " + qualified + " SET updated_by = 1 WHERE id = -1"))
                    .as("UPDATE must be denied on %s", qualified)
                    .isInstanceOf(DataAccessException.class)
                    .hasStackTraceContaining("UPDATE command denied");
                assertThatThrownBy(() -> appJdbc.update("DELETE FROM " + qualified + " WHERE id = -1"))
                    .as("DELETE must be denied on %s", qualified)
                    .isInstanceOf(DataAccessException.class)
                    .hasStackTraceContaining("DELETE command denied");
            } else {
                assertThat(appJdbc.update("UPDATE " + qualified + " SET updated_by = 1 WHERE id = -1"))
                    .as("UPDATE must be allowed on %s", qualified).isZero();
                assertThat(appJdbc.update("DELETE FROM " + qualified + " WHERE id = -1"))
                    .as("DELETE must be allowed on %s", qualified).isZero();
            }
        }
    }

    @Test // I6, I7, I8, I20
    void businessFeeShopDisbursementAndApplicationFileConstraints() {
        long custId = TestCustomers.insert(migrateJdbc, branchId);
        long appId = TestBusinessApplications.insert(migrateJdbc, custId, branchId);

        // I6: processing_fee unique per application
        migrateJdbc.update(
            "INSERT INTO sn_business.processing_fee (application_id, fee_percent, fee_amount, status, created_at, created_by) "
                + "VALUES (?, 4.5000, 1000.00, 'DUE', NOW(3), 1)", appId);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.processing_fee (application_id, fee_percent, fee_amount, status, created_at, created_by) "
                + "VALUES (?, 4.5000, 1000.00, 'DUE', NOW(3), 1)", appId))
            .isInstanceOf(DuplicateKeyException.class);

        // I7: PAID without paid_on fails CHECK
        long appId2 = TestBusinessApplications.insert(migrateJdbc, TestCustomers.insert(migrateJdbc, branchId), branchId);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.processing_fee (application_id, fee_percent, fee_amount, status, payment_mode, created_at, created_by) "
                + "VALUES (?, 4.5000, 1000.00, 'PAID', 'CASH', NOW(3), 1)", appId2))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_biz_fee_paid");

        // I6: disbursement unique per application
        migrateJdbc.update(
            "INSERT INTO sn_business.disbursement (application_id, disbursed_amount, disbursed_on, mode, collection_agent_user_id, disbursed_by, created_at, created_by) "
                + "VALUES (?, 50000.00, '2026-01-10', 'CASH', 1, 1, NOW(3), 1)", appId);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.disbursement (application_id, disbursed_amount, disbursed_on, mode, collection_agent_user_id, disbursed_by, created_at, created_by) "
                + "VALUES (?, 50000.00, '2026-01-10', 'CASH', 1, 1, NOW(3), 1)", appId))
            .isInstanceOf(DuplicateKeyException.class);

        // I8: shop_verification checks
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.shop_verification (application_id, round_no, visit_date, visited_by, visited_at, result, reject_cause, remarks, created_at, created_by) "
                + "VALUES (?, 1, '2026-01-10', 1, NOW(3), 'REJECTED', NULL, 'no cause', NOW(3), 1)", appId))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_biz_shop_verif_cause");
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.shop_verification (application_id, round_no, visit_date, visited_by, visited_at, result, reject_cause, remarks, created_at, created_by) "
                + "VALUES (?, 1, '2026-01-10', 1, NOW(3), 'APPROVED', 'NOT_VERIFIED', 'bad cause', NOW(3), 1)", appId))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_biz_shop_verif_cause");
        migrateJdbc.update(
            "INSERT INTO sn_business.shop_verification (application_id, round_no, visit_date, visited_by, visited_at, result, reject_cause, remarks, created_at, created_by) "
                + "VALUES (?, 1, '2026-01-10', 1, NOW(3), 'APPROVED', NULL, 'looks good', NOW(3), 1)", appId);

        // I20: application_file DISBURSEMENT category
        migrateJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, created_at, created_by) "
                + "VALUES (?, NULL, 'DISBURSEMENT', 'PROOF', 'k-disb-1', 'p.jpg', 'image/jpeg', 100, 100, REPEAT('a', 64), NOW(3), NOW(3), 1)", appId);
        migrateJdbc.update(
            "INSERT INTO sn_business.guarantor (application_id, seq_no, name, phone, aadhaar_number, relation, created_at, created_by) "
                + "VALUES (?, 1, 'G One', '9876500100', '777766665555', 'BROTHER', NOW(3), 1)", appId);
        Long gId = migrateJdbc.queryForObject("SELECT id FROM sn_business.guarantor WHERE application_id = ?", Long.class, appId);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, created_at, created_by) "
                + "VALUES (?, ?, 'DISBURSEMENT', 'PROOF', 'k-disb-2', 'p.jpg', 'image/jpeg', 100, 100, REPEAT('b', 64), NOW(3), NOW(3), 1)", appId, gId))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_app_file_guarantor");
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, created_at, created_by) "
                + "VALUES (?, NULL, 'UNKNOWN', 'PROOF', 'k-disb-3', 'p.jpg', 'image/jpeg', 100, 100, REPEAT('c', 64), NOW(3), NOW(3), 1)", appId))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_app_file_applies");
    }

    @Test // I9, I10, I11, I12, I13, I14, I15, I16, I18
    void groupMemberCentreApplicationReportAndMigratedFromConstraints() {
        // I9: member duplicate Aadhaar + missing phone on non-migrated row
        long m1 = TestGroupApplications.insertMember(migrateJdbc, branchId);
        String m1Aadhaar = migrateJdbc.queryForObject("SELECT aadhaar_number FROM sn_group.member WHERE id = ?", String.class, m1);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.member (member_number, aadhaar_number, first_name, date_of_birth, phone, branch_id, created_at, created_by) "
                + "VALUES ('M-DUP', ?, 'Dup', '1990-01-01', '9999900001', ?, NOW(3), 1)", m1Aadhaar, branchId))
            .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.member (member_number, aadhaar_number, first_name, date_of_birth, phone, branch_id, created_at, created_by) "
                + "VALUES ('M-NOPHONE', '899999999999', 'NoPhone', '1990-01-01', NULL, ?, NOW(3), 1)", branchId))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_member_identity");

        // I10: second nominee for one member
        migrateJdbc.update(
            "INSERT INTO sn_group.nominee (member_id, name, relation, created_at, created_by) VALUES (?, 'Nom One', 'SPOUSE', NOW(3), 1)", m1);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.nominee (member_id, name, relation, created_at, created_by) VALUES (?, 'Nom Two', 'BROTHER', NOW(3), 1)", m1))
            .isInstanceOf(DuplicateKeyException.class);

        // I11 & I12: centres, active membership uniqueness, open agent uniqueness
        migrateJdbc.update("INSERT INTO sn_group.centre (centre_number, name, branch_id, meeting_day, migrated_from, created_at, created_by) VALUES ('C1', 'Centre 1', ?, 'MON', 'leg-c1', NOW(3), 1)", branchId);
        migrateJdbc.update("INSERT INTO sn_group.centre (centre_number, name, branch_id, meeting_day, created_at, created_by) VALUES ('C2', 'Centre 2', ?, 'TUE', NOW(3), 1)", branchId);
        long c1 = migrateJdbc.queryForObject("SELECT id FROM sn_group.centre WHERE centre_number = 'C1'", Long.class);
        long c2 = migrateJdbc.queryForObject("SELECT id FROM sn_group.centre WHERE centre_number = 'C2'", Long.class);

        migrateJdbc.update("INSERT INTO sn_group.centre_member (centre_id, member_id, joined_on, created_at, created_by) VALUES (?, ?, '2026-01-01', NOW(3), 1)", c1, m1);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre_member (centre_id, member_id, joined_on, created_at, created_by) VALUES (?, ?, '2026-01-02', NOW(3), 1)", c2, m1))
            .isInstanceOf(DuplicateKeyException.class);
        migrateJdbc.update("UPDATE sn_group.centre_member SET left_on = '2026-01-05' WHERE centre_id = ? AND member_id = ?", c1, m1);
        migrateJdbc.update("INSERT INTO sn_group.centre_member (centre_id, member_id, joined_on, created_at, created_by) VALUES (?, ?, '2026-01-06', NOW(3), 1)", c2, m1);

        migrateJdbc.update("INSERT INTO sn_group.centre_agent (centre_id, agent_user_id, start_date, created_at, created_by) VALUES (?, 1, '2026-01-01', NOW(3), 1)", c1);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre_agent (centre_id, agent_user_id, start_date, created_at, created_by) VALUES (?, 1, '2026-01-02', NOW(3), 1)", c1))
            .isInstanceOf(DuplicateKeyException.class);

        // I13: centre_size_request
        migrateJdbc.update("INSERT INTO sn_group.centre_size_request (centre_id, current_size, requested_size, status, requested_by, requested_at, created_at, created_by) VALUES (?, 10, 12, 'PENDING', 1, NOW(3), NOW(3), 1)", c1);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre_size_request (centre_id, current_size, requested_size, status, requested_by, requested_at, created_at, created_by) VALUES (?, 10, 15, 'PENDING', 1, NOW(3), NOW(3), 1)", c1))
            .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre_size_request (centre_id, current_size, requested_size, status, requested_by, requested_at, created_at, created_by) VALUES (?, 10, 10, 'PENDING', 1, NOW(3), NOW(3), 1)", c2))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_centre_size_req_size");
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre_size_request (centre_id, current_size, requested_size, status, requested_by, requested_at, decided_by, decided_at, decision_remarks, created_at, created_by) VALUES (?, 10, 12, 'REJECTED', 1, NOW(3), 1, NOW(3), NULL, NOW(3), 1)", c2))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_centre_size_req_reject");

        // I14: group application single IN_PROGRESS/APPROVED per member
        migrateJdbc.update(
            "INSERT INTO sn_group.member_loan_application (application_number, member_id, centre_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, repayment_frequency, tenure_months, status, applied_on, created_at, created_by) "
                + "VALUES ('GA-1', ?, ?, ?, 1, 20000.00, 1.5000, 'MONTHLY', 'WEEKLY', 12, 'IN_PROGRESS', '2026-01-10', NOW(3), 1)", m1, c1, branchId);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.member_loan_application (application_number, member_id, centre_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, repayment_frequency, tenure_months, status, applied_on, created_at, created_by) "
                + "VALUES ('GA-2', ?, ?, ?, 1, 20000.00, 1.5000, 'MONTHLY', 'WEEKLY', 12, 'IN_PROGRESS', '2026-01-11', NOW(3), 1)", m1, c1, branchId))
            .isInstanceOf(DuplicateKeyException.class);
        migrateJdbc.update("UPDATE sn_group.member_loan_application SET status = 'REJECTED' WHERE application_number = 'GA-1'");
        migrateJdbc.update(
            "INSERT INTO sn_group.member_loan_application (application_number, member_id, centre_id, branch_id, product_id, requested_amount, interest_rate, rate_basis, repayment_frequency, tenure_months, status, applied_on, created_at, created_by) "
                + "VALUES ('GA-2', ?, ?, ?, 1, 20000.00, 1.5000, 'MONTHLY', 'WEEKLY', 12, 'IN_PROGRESS', '2026-01-11', NOW(3), 1)", m1, c1, branchId);

        // I15: report_schedule checks & unique all-branches key
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_core.report_schedule (report_code, loan_type, branch_id, recipients, frequency, run_time, day_of_week, next_run_at, created_at, created_by) "
                + "VALUES ('RPT', 'BUSINESS', NULL, 'ops@example.test', 'WEEKLY', '09:00:00', NULL, NOW(3), NOW(3), 1)"))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_report_schedule_day");
        migrateJdbc.update(
            "INSERT INTO sn_core.report_schedule (report_code, loan_type, branch_id, recipients, frequency, run_time, day_of_week, next_run_at, created_at, created_by) "
                + "VALUES ('RPT', 'BUSINESS', NULL, 'ops@example.test', 'WEEKLY', '09:00:00', 'MON', NOW(3), NOW(3), 1)");
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_core.report_schedule (report_code, loan_type, branch_id, recipients, frequency, run_time, day_of_week, next_run_at, created_at, created_by) "
                + "VALUES ('RPT', 'BUSINESS', NULL, 'ops@example.test', 'WEEKLY', '09:00:00', 'TUE', NOW(3), NOW(3), 1)"))
            .isInstanceOf(DuplicateKeyException.class);

        // I16: duplicate migrated_from rejected. One real duplicate insert (centre already has 'leg-c1'); for
        // all 15 tables a unique index on migrated_from alone, which is what makes MySQL refuse a duplicate.
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.centre (centre_number, name, branch_id, meeting_day, migrated_from, created_at, created_by) VALUES ('C3', 'Centre 3', ?, 'MON', 'leg-c1', NOW(3), 1)", branchId))
            .isInstanceOf(DuplicateKeyException.class);
        List<String> migratedTables = migrateJdbc.queryForList(
            "SELECT CONCAT(table_schema, '.', table_name) FROM information_schema.columns "
                + "WHERE table_schema IN ('sn_core', 'sn_business', 'sn_group') AND column_name = 'migrated_from' "
                + "AND CONCAT(table_schema, '.', table_name) IN ('sn_business.processing_fee','sn_business.shop_verification','sn_business.disbursement',"
                + "'sn_group.member','sn_group.nominee','sn_group.member_file','sn_group.centre','sn_group.centre_agent',"
                + "'sn_group.centre_member','sn_group.centre_size_request','sn_group.member_loan_application',"
                + "'sn_group.loan_document','sn_group.tele_verification','sn_group.processing_fee','sn_group.disbursement')",
            String.class);
        assertThat(migratedTables).hasSize(15);
        for (String t : migratedTables) {
            String[] p = t.split("\\.");
            Integer uks = migrateJdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics s "
                    + "WHERE s.table_schema = ? AND s.table_name = ? AND s.column_name = 'migrated_from' "
                    + "AND s.non_unique = 0 AND s.seq_in_index = 1 "
                    + "AND (SELECT COUNT(*) FROM information_schema.statistics s2 WHERE s2.table_schema = s.table_schema "
                    + "AND s2.table_name = s.table_name AND s2.index_name = s.index_name) = 1",
                Integer.class, p[0], p[1]);
            assertThat(uks).as("single-column unique key on migrated_from for %s", t).isGreaterThanOrEqualTo(1);
        }

        // I18: group loan_account FKs to member and member_loan_application
        long gaId = migrateJdbc.queryForObject("SELECT id FROM sn_group.member_loan_application WHERE application_number = 'GA-2'", Long.class);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.loan_account (application_id, loan_number, borrower_id, branch_id, product_id, principal, interest_rate, rate_basis, interest_method, tenure_months, repayment_frequency, total_interest, total_receivable, instalment_amount, instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, created_at, created_by) "
                + "VALUES (?, 'GL-BAD-M', 999999, ?, 1, 1000.00, 1.5000, 'MONTHLY', 'FLAT', 12, 'WEEKLY', 180.00, 1180.00, 22.69, 52, '2026-01-10', '2026-01-17', '2027-01-09', 'ACTIVE', NOW(3), NOW(3), 1)", gaId, branchId))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("fk_loan_account_borrower");
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_group.loan_account (application_id, loan_number, borrower_id, branch_id, product_id, principal, interest_rate, rate_basis, interest_method, tenure_months, repayment_frequency, total_interest, total_receivable, instalment_amount, instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, created_at, created_by) "
                + "VALUES (999999, 'GL-BAD-A', ?, ?, 1, 1000.00, 1.5000, 'MONTHLY', 'FLAT', 12, 'WEEKLY', 180.00, 1180.00, 22.69, 52, '2026-01-10', '2026-01-17', '2027-01-09', 'ACTIVE', NOW(3), NOW(3), 1)", m1, branchId))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("fk_loan_account_application");
    }
}
