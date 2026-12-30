package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for V29 seeds, menu items, settings, and insert-only download log (T-26 I1). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ReportSeedAndMenuIntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired MySQLContainer mysql;
    @Autowired @Qualifier("primaryPoolDataSource") DataSource primaryDataSource;

    @Test // I1
    void seedsReportPermissionsMenuItemsSettingsBranchIdColumnAndInsertOnlyGrants() {
        List<String> permCodes = jdbc.queryForList(
            "SELECT code FROM sn_core.permission WHERE code LIKE 'report.%' ORDER BY sort_order ASC",
            String.class);
        assertThat(permCodes).containsExactly(
            "report.view",
            "report.loan.view",
            "report.daily_collection.view",
            "report.overdue_emi.view",
            "report.agent_efficiency.view",
            "report.export",
            "report.schedule.view",
            "report.schedule.manage",
            "report.download_log.view",
            "report.period_due.view",
            "report.auditor.export");

        Integer adminGrantCount = jdbc.queryForObject("""
            SELECT COUNT(*)
              FROM sn_core.role_permission rp
              JOIN sn_core.roles r ON r.id = rp.role_id
              JOIN sn_core.permission p ON p.id = rp.permission_id
             WHERE r.code = 'ADMIN'
               AND p.code LIKE 'report.%'
               AND rp.scope = 'ALL'
            """, Integer.class);
        assertThat(adminGrantCount).isEqualTo(11);

        List<Map<String, Object>> menuItems = jdbc.queryForList("""
            SELECT m.item_key, m.kind, m.path, m.icon, m.phone_bar_allowed, m.sort_order, p.code AS perm
              FROM sn_core.menu_item m
              LEFT JOIN sn_core.permission p ON p.id = m.permission_id
             WHERE m.item_key IN ('reports', 'reports-hub', 'report-schedules', 'report-downloads')
             ORDER BY m.sort_order ASC
            """);
        assertThat(menuItems).hasSize(4);
        assertThat(menuItems.get(0).get("item_key")).isEqualTo("reports");
        assertThat(menuItems.get(0).get("kind")).isEqualTo("GROUP");
        assertThat(menuItems.get(1).get("path")).isEqualTo("/app/reports");
        assertThat(menuItems.get(1).get("perm")).isEqualTo("report.view");
        assertThat(menuItems.get(2).get("path")).isEqualTo("/app/reports/schedules");
        assertThat(menuItems.get(2).get("icon")).isEqualTo("schedule");
        assertThat(menuItems.get(3).get("path")).isEqualTo("/app/reports/downloads");
        assertThat(menuItems.get(3).get("icon")).isEqualTo("history");
        for (Map<String, Object> m : menuItems) {
            assertThat(m.get("phone_bar_allowed")).isIn(false, 0, 0L);
        }

        Map<String, Object> settings = jdbc.queryForMap("""
            SELECT MAX(CASE WHEN setting_key = 'report.email_max_retries' THEN setting_value END) AS max_retries,
                   COUNT(*) AS cnt
              FROM sn_core.app_setting
             WHERE setting_key IN (
                 'report.email_max_retries',
                 'report.email_alert_recipients',
                 'report.email_allowed_domains'
             )
            """);
        assertThat(((Number) settings.get("cnt")).intValue()).isEqualTo(3);
        assertThat(settings.get("max_retries")).isEqualTo("3");

        Integer hasBranchId = jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.columns
             WHERE table_schema = 'sn_core' AND table_name = 'report_download_log' AND column_name = 'branch_id'
            """, Integer.class);
        assertThat(hasBranchId).isEqualTo(1);

        // sn_app may INSERT and SELECT report_download_log, never UPDATE or DELETE
        JdbcTemplate appJdbc = new JdbcTemplate(primaryDataSource);
        appJdbc.update("""
            INSERT INTO sn_core.report_download_log
                (user_id, report_code, loan_type, branch_id, format, filters_json, row_count, at, created_at, created_by)
            VALUES (1, 'LOAN_REPORT', 'BUSINESS', NULL, 'SCREEN', '{}', 0, NOW(3), NOW(3), 1)
            """);

        assertThatThrownBy(() -> appJdbc.update("UPDATE sn_core.report_download_log SET row_count = 99"))
            .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> appJdbc.update("DELETE FROM sn_core.report_download_log"))
            .isInstanceOf(DataAccessException.class);

        TestcontainersConfiguration.migrateJdbcTemplate(mysql)
            .update("DELETE FROM sn_core.report_download_log");
    }
}

