package com.shreenidhi.microfin.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Verifies fail-closed least-privilege grants applied via {@code 01-schemas.sql}, {@code 02-users.sh}, and
 * {@code AppGrantsFlywayCallback} (architecture §6a A2, test I15).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DatabasePrivilegesIntegrationTest {

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    JdbcTemplate appJdbc;

    @BeforeEach
    void setup() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            migrateJdbc.update("DELETE FROM " + schema + ".foreclosure");
            migrateJdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_line");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            migrateJdbc.update("DELETE FROM " + schema + ".cash_handover");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_installment");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_status_history");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        migrateJdbc.update("DELETE FROM sn_business.tele_verification");
        migrateJdbc.update("DELETE FROM sn_business.document_check");
        migrateJdbc.update("DELETE FROM sn_business.document_verification");
        migrateJdbc.update("DELETE FROM sn_business.application_file");
        migrateJdbc.update("DELETE FROM sn_business.guarantor");
        migrateJdbc.update("DELETE FROM sn_business.guarantor_lock");
        migrateJdbc.update("DELETE FROM sn_business.loan_application");
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_group.member_loan_application");
        migrateJdbc.update("DELETE FROM sn_group.centre");
        migrateJdbc.update("DELETE FROM sn_group.member");
        migrateJdbc.update("DELETE FROM sn_core.notification_outbox");
        migrateJdbc.update("DELETE FROM sn_core.stage_event");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I15
    void snAppEnforcesAppendOnlyAcrossAllEightImmutableTablesAndProtectsFlywayHistory() {
        String currentUser = appJdbc.queryForObject(
            "SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)", String.class);
        assertThat(currentUser).isEqualTo(TestcontainersConfiguration.APP_USER);

        Timestamp now = Timestamp.from(Instant.parse("2026-01-20T09:00:00Z"));

        // Mutable table INSERT + UPDATE + DELETE as sn_app succeeds
        appJdbc.update(
            "INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES (?, ?, 1, ?, 1)",
            "MH", "Maharashtra", now);
        appJdbc.update("UPDATE sn_core.state SET name = 'Maharashtra Updated' WHERE code = 'MH'");

        // 1/8: sn_core.audit_log
        appJdbc.update(
            "INSERT INTO sn_core.audit_log (at, user_id, schema_name, table_name, row_id, action, created_at, created_by) "
                + "VALUES (?, 1, 'sn_core', 'state', 1, 'INSERT', ?, 1)",
            now, now);
        Long auditId = appJdbc.queryForObject("SELECT MAX(id) FROM sn_core.audit_log", Long.class);
        assertUpdateAndDeleteDenied("sn_core.audit_log", "reason = 'tamper'", "id = " + auditId);

        // 2/8: sn_core.stage_event
        appJdbc.update(
            "INSERT INTO sn_core.stage_event (loan_type, application_id, seq, kind, from_stage, from_status, "
                + "to_stage, to_status, application_status, at, by_user_id, created_at, created_by) "
                + "VALUES ('BUSINESS', 9901, 1, 'START', 'APPLY', NULL, 'DOCUMENTS', 'PENDING', 'IN_PROGRESS', ?, 1, ?, 1)",
            now, now);
        Long stageEventId = appJdbc.queryForObject("SELECT MAX(id) FROM sn_core.stage_event", Long.class);
        assertUpdateAndDeleteDenied("sn_core.stage_event", "remarks = 'tamper'", "id = " + stageEventId);

        // 3/13: sn_core.ledger_account (read-only / append-only: UPDATE & DELETE denied)
        Long ledgerAccountId = appJdbc.queryForObject(
            "SELECT MIN(id) FROM sn_core.ledger_account", Long.class);
        assertThat(ledgerAccountId).isNotNull();
        assertUpdateAndDeleteDenied("sn_core.ledger_account", "name = 'Tampered'", "id = " + ledgerAccountId);

        // 4..13/13: loan_charge, loan_receipt, loan_allocation, journal_entry, journal_line in both sn_business and sn_group
        for (String schema : List.of("sn_business", "sn_group")) {
            long borrowerId = schema.equals("sn_business")
                ? TestCustomers.insert(appJdbc, 1L)
                : TestGroupApplications.insertMember(appJdbc, 1L);
            long appId = schema.equals("sn_business")
                ? TestBusinessApplications.insert(appJdbc, borrowerId, 1L)
                : TestGroupApplications.insert(appJdbc, borrowerId, 1L, 1L);
            String prefix = schema.equals("sn_business") ? "B001" : "G001";

            Integer legacyChargeCols = appJdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = ? AND table_name = 'loan_charge' "
                    + "AND column_name IN ('paid_amount', 'status')",
                Integer.class, schema);
            assertThat(legacyChargeCols).isZero();

            appJdbc.update(
                "INSERT INTO " + schema + ".loan_account (application_id, loan_number, borrower_id, branch_id, product_id, "
                    + "principal, interest_rate, rate_basis, tenure_months, repayment_frequency, total_interest, total_receivable, "
                    + "instalment_amount, instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, "
                    + "created_at, created_by) "
                    + "VALUES (?, ?, ?, 1, 1, 10000.00, 2.0000, 'MONTHLY', 12, 'MONTHLY', "
                    + "2400.00, 12400.00, 1033.33, 12, '2026-01-01', '2026-02-01', '2027-01-01', 'ACTIVE', ?, ?, 1)",
                appId, prefix + "/25-26/00301", borrowerId, now, now);
            Long loanId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".loan_account WHERE application_id = ?", Long.class, appId);

            appJdbc.update(
                "INSERT INTO " + schema + ".loan_installment (loan_id, seq_no, due_date, principal_due, interest_due, "
                    + "amount_due, paid_amount, status, created_at, created_by) "
                    + "VALUES (?, 1, '2026-02-01', 800.00, 200.00, 1000.00, 0.00, 'PENDING', ?, 1)",
                loanId, now);
            Long instId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".loan_installment WHERE loan_id = ? AND seq_no = 1", Long.class, loanId);

            // loan_charge (V12 dropped paid_amount & status)
            appJdbc.update(
                "INSERT INTO " + schema + ".loan_charge (loan_id, charge_type, amount, charged_on, "
                    + "created_at, created_by) VALUES (?, 'PROCESSING_FEE', 250.00, '2026-01-01', ?, 1)",
                loanId, now);
            Long chargeId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".loan_charge WHERE loan_id = ?", Long.class, loanId);
            assertUpdateAndDeleteDenied(schema + ".loan_charge", "reason = 'tamper'", "id = " + chargeId);

            // loan_receipt
            String receiptNumber = prefix + "/25-26/00901";
            appJdbc.update(
                "INSERT INTO " + schema + ".loan_receipt (loan_id, receipt_number, request_id, receipt_date, amount, mode, "
                    + "collected_by, recorded_by, recorded_at, status, outstanding_after, instalment_due_after, "
                    + "charges_due_after, created_at, created_by) "
                    + "VALUES (?, ?, ?, '2026-01-20', 1000.00, 'CASH', 1, 1, ?, 'POSTED', 0.00, 0.00, 0.00, ?, 1)",
                loanId, receiptNumber, "req-i15-" + schema, now, now);
            Long receiptId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".loan_receipt WHERE receipt_number = ?", Long.class, receiptNumber);
            assertUpdateAndDeleteDenied(schema + ".loan_receipt", "status = 'REVERSED'", "id = " + receiptId);

            // receipt_reversal_request (T-38, mutable: INSERT and UPDATE allowed for sn_app)
            appJdbc.update(
                "INSERT INTO " + schema + ".receipt_reversal_request (loan_id, receipt_id, kind, status, reason, "
                    + "requested_by, requested_at, created_at, created_by) "
                    + "VALUES (?, ?, 'CORRECTION', 'PENDING', 'Privilege check reversal', 1, ?, ?, 1)",
                loanId, receiptId, now, now);
            Long reversalReqId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".receipt_reversal_request WHERE receipt_id = ?", Long.class, receiptId);
            assertThat(appJdbc.update(
                "UPDATE " + schema + ".receipt_reversal_request SET status = 'CANCELLED', updated_at = ?, updated_by = 1 "
                    + "WHERE id = ?",
                now, reversalReqId)).isEqualTo(1);

            // foreclosure (T-12, mutable: INSERT and UPDATE allowed for sn_app; I19)
            appJdbc.update(
                "INSERT INTO " + schema + ".foreclosure (loan_id, status, requested_on, requested_by, requested_at, "
                    + "quote_date, principal_outstanding, interest_unpaid, unearned_interest, rebate_computed, "
                    + "rebate_amount, penalty_outstanding, fee_outstanding, total_outstanding, settlement_amount, "
                    + "created_at, created_by) "
                    + "VALUES (?, 'REQUESTED', '2026-01-20', 1, ?, '2026-01-20', 1000.00, 100.00, 100.00, 100.00, "
                    + "100.00, 0.00, 0.00, 1100.00, 1000.00, ?, 1)",
                loanId, now, now);
            Long fclId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".foreclosure WHERE loan_id = ?", Long.class, loanId);
            assertThat(appJdbc.update(
                "UPDATE " + schema + ".foreclosure SET status = 'REJECTED', decision_note = 'Privilege check', "
                    + "updated_at = ?, updated_by = 1 WHERE id = ?",
                now, fclId)).isEqualTo(1);

            // loan_allocation
            appJdbc.update(
                "INSERT INTO " + schema + ".loan_allocation (receipt_id, installment_id, charge_id, amount, kind, "
                    + "created_at, created_by) VALUES (?, ?, NULL, 1000.00, 'PRINCIPAL', ?, 1)",
                receiptId, instId, now);
            Long allocationId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".loan_allocation WHERE receipt_id = ?", Long.class, receiptId);
            assertUpdateAndDeleteDenied(schema + ".loan_allocation", "amount = 999.00", "id = " + allocationId);

            // journal_entry
            appJdbc.update(
                "INSERT INTO " + schema + ".journal_entry (entry_date, entry_type, loan_id, source_table, source_id, "
                    + "posted_at, created_at, created_by) "
                    + "VALUES ('2026-01-20', 'RECEIPT', ?, 'loan_receipt', ?, ?, ?, 1)",
                loanId, receiptId, now, now);
            Long journalEntryId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".journal_entry WHERE source_table = 'loan_receipt' AND source_id = ?",
                Long.class, receiptId);
            assertUpdateAndDeleteDenied(schema + ".journal_entry", "description = 'tamper'", "id = " + journalEntryId);

            // journal_line
            appJdbc.update(
                "INSERT INTO " + schema + ".journal_line (entry_id, line_no, account_id, direction, amount, "
                    + "created_at, created_by) VALUES (?, 1, ?, 'DEBIT', 1000.00, ?, 1)",
                journalEntryId, ledgerAccountId, now);
            Long journalLineId = appJdbc.queryForObject(
                "SELECT id FROM " + schema + ".journal_line WHERE entry_id = ?", Long.class, journalEntryId);
            assertUpdateAndDeleteDenied(schema + ".journal_line", "amount = 999.00", "id = " + journalLineId);

            if (schema.equals("sn_business")) {
                // document_verification
                appJdbc.update(
                    "INSERT INTO sn_business.document_verification (application_id, round_no, result, remarks, "
                        + "verified_by, verified_on, verified_at, created_at, created_by) "
                        + "VALUES (?, 1, 'APPROVED', 'OK', 1, '2026-01-20', ?, ?, 1)",
                    appId, now, now);
                Long docVerifId = appJdbc.queryForObject(
                    "SELECT id FROM sn_business.document_verification WHERE application_id = ?",
                    Long.class, appId);
                assertUpdateAndDeleteDenied(
                    "sn_business.document_verification", "remarks = 'tamper'", "id = " + docVerifId);

                // document_check
                appJdbc.update(
                    "INSERT INTO sn_business.document_check (verification_id, file_source, file_id, result, "
                        + "created_at, created_by) VALUES (?, 'CUSTOMER_FILE', 1, 'OK', ?, 1)",
                    docVerifId, now);
                Long docCheckId = appJdbc.queryForObject(
                    "SELECT id FROM sn_business.document_check WHERE verification_id = ?",
                    Long.class, docVerifId);
                assertUpdateAndDeleteDenied(
                    "sn_business.document_check", "result = 'REJECTED'", "id = " + docCheckId);

                // tele_verification
                appJdbc.update(
                    "INSERT INTO sn_business.tele_verification (application_id, person, guarantor_id, phone_called, "
                        + "attempt_no, call_date, called_at, called_by, result, created_at, created_by) "
                        + "VALUES (?, 'APPLICANT', NULL, '9876543210', 1, '2026-01-20', ?, 1, 'VERIFIED', ?, 1)",
                    appId, now, now);
                Long teleVerifId = appJdbc.queryForObject(
                    "SELECT id FROM sn_business.tele_verification WHERE application_id = ?",
                    Long.class, appId);
                assertUpdateAndDeleteDenied(
                    "sn_business.tele_verification", "remarks = 'tamper'", "id = " + teleVerifId);
            }
        }

        // flyway_schema_history: SELECT allowed, INSERT / UPDATE / DELETE all denied for sn_app
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE success = 1", Integer.class))
            .isGreaterThanOrEqualTo(2);
        assertThatThrownBy(() -> appJdbc.update(
            "INSERT INTO sn_core.flyway_schema_history "
                + "(installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) "
                + "VALUES (99, '99', 'rogue', 'SQL', 'V99__rogue.sql', 0, 'sn_app', ?, 1, 1)",
            now))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");
        assertUpdateAndDeleteDenied("sn_core.flyway_schema_history", "description = 'tamper'", "installed_rank = 1");
    }

    private void assertUpdateAndDeleteDenied(String qualifiedTable, String setClause, String whereClause) {
        assertThatThrownBy(() -> appJdbc.update("UPDATE " + qualifiedTable + " SET " + setClause + " WHERE " + whereClause))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");
        assertThatThrownBy(() -> appJdbc.update("DELETE FROM " + qualifiedTable + " WHERE " + whereClause))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");
    }
}
