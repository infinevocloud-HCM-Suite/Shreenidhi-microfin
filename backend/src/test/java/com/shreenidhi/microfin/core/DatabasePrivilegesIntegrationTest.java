package com.shreenidhi.microfin.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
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
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Verifies least-privilege grants from {@code infra/mysql-init/01-schemas.sql} (architecture §6a A2, test I15). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DatabasePrivilegesIntegrationTest {

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    JdbcTemplate rootJdbc;

    private JdbcTemplate appJdbc;

    @BeforeEach
    void setup() {
        DriverManagerDataSource appDs = new DriverManagerDataSource(
            mysqlContainer.getJdbcUrl(), "sn_app", "change-me-app");
        this.appJdbc = new JdbcTemplate(appDs);

        for (String schema : List.of("sn_business", "sn_group")) {
            rootJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            rootJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            rootJdbc.update("DELETE FROM " + schema + ".cash_handover");
            rootJdbc.update("DELETE FROM " + schema + ".loan_charge");
            rootJdbc.update("DELETE FROM " + schema + ".loan_installment");
            rootJdbc.update("DELETE FROM " + schema + ".loan_status_history");
            rootJdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        rootJdbc.update("DELETE FROM sn_core.audit_log");
        rootJdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I15
    void snAppCanInsertImmutableTablesAndUpdateMutableTablesButCannotUpdateOrDeleteImmutableTables() {
        Timestamp now = Timestamp.from(Instant.parse("2026-01-20T09:00:00Z"));

        // Mutable table INSERT + UPDATE as sn_app succeeds
        appJdbc.update(
            "INSERT INTO sn_core.state (code, name, active, created_at, created_by) VALUES (?, ?, 1, ?, 1)",
            "MH", "Maharashtra", now);
        appJdbc.update("UPDATE sn_core.state SET name = 'Maharashtra Updated' WHERE code = 'MH'");

        // Immutable sn_core.audit_log: INSERT succeeds, DELETE/UPDATE fail
        appJdbc.update(
            "INSERT INTO sn_core.audit_log (at, user_id, schema_name, table_name, row_id, action, created_at, created_by) "
                + "VALUES (?, 1, 'sn_core', 'state', 1, 'INSERT', ?, 1)",
            now, now);
        Long auditId = appJdbc.queryForObject("SELECT MAX(id) FROM sn_core.audit_log", Long.class);
        assertThat(auditId).isNotNull();

        assertThatThrownBy(() -> appJdbc.update("DELETE FROM sn_core.audit_log WHERE id = ?", auditId))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");

        assertThatThrownBy(() -> appJdbc.update(
            "UPDATE sn_core.audit_log SET reason = 'tamper' WHERE id = ?", auditId))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");

        // Immutable sn_business.loan_receipt: INSERT succeeds, UPDATE fails
        appJdbc.update(
            "INSERT INTO sn_business.loan_account (application_id, loan_number, borrower_id, branch_id, product_id, "
                + "principal, interest_rate, rate_basis, tenure_months, repayment_frequency, total_interest, total_receivable, "
                + "instalment_amount, instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, "
                + "created_at, created_by) "
                + "VALUES (3001, 'B001/25-26/00301', 1, 1, 1, 10000.00, 2.0000, 'MONTHLY', 12, 'MONTHLY', "
                + "2400.00, 12400.00, 1033.33, 12, '2026-01-01', '2026-02-01', '2027-01-01', 'ACTIVE', ?, ?, 1)",
            now, now);
        Long loanId = appJdbc.queryForObject("SELECT id FROM sn_business.loan_account WHERE application_id = 3001", Long.class);

        appJdbc.update(
            "INSERT INTO sn_business.loan_receipt (loan_id, receipt_number, request_id, receipt_date, amount, mode, "
                + "collected_by, recorded_by, recorded_at, status, created_at, created_by) "
                + "VALUES (?, 'B001/25-26/00901', 'req-i15-1', '2026-01-20', 1000.00, 'CASH', 1, 1, ?, 'POSTED', ?, 1)",
            loanId, now, now);

        assertThatThrownBy(() -> appJdbc.update(
            "UPDATE sn_business.loan_receipt SET status = 'REVERSED' WHERE receipt_number = 'B001/25-26/00901'"))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");

        assertThatThrownBy(() -> appJdbc.update(
            "DELETE FROM sn_business.loan_receipt WHERE receipt_number = 'B001/25-26/00901'"))
            .isInstanceOf(DataAccessException.class)
            .hasStackTraceContaining("command denied");
    }
}
