-- backend/src/main/resources/db/migration/V27__T-26_reports_seeds.sql
-- T-26: download-log branch column, report permissions, ADMIN grants, Reports menu, mail settings.
-- Spec drafted this as V29 assuming T-35/T-52 merged first; V27 is the next free version on develop.
-- report_schedule and report_download_log were created in V26 (T-54). created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

ALTER TABLE sn_core.report_download_log
    ADD COLUMN branch_id BIGINT NULL AFTER loan_type,
    ADD KEY ix_report_download_branch_at (branch_id, at);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.view', 'SCREEN', NULL, 'Reports: open Reports', 'BOTH', 700, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.view');

SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, v.kind, @report_view, v.label, 'BOTH', v.sort_order, v.scope_applies, @now, 1
  FROM (SELECT 'report.loan.view' AS code, 'SCREEN' AS kind, 'Reports: view Loan Report' AS label, 701 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'report.daily_collection.view', 'SCREEN', 'Reports: view Daily Collection Report', 702, 1
        UNION ALL SELECT 'report.overdue_emi.view',      'SCREEN', 'Reports: view Overdue EMI Report',      703, 1
        UNION ALL SELECT 'report.agent_efficiency.view', 'SCREEN', 'Reports: view Agent Efficiency Report', 704, 1
        UNION ALL SELECT 'report.export',                'BUTTON', 'Reports: download Excel and PDF',       705, 0
        UNION ALL SELECT 'report.schedule.view',         'SCREEN', 'Reports: view Report Schedules',        706, 1
        UNION ALL SELECT 'report.download_log.view',     'SCREEN', 'Reports: view the download log',        708, 1) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

SET @report_schedule_view = (SELECT id FROM sn_core.permission WHERE code = 'report.schedule.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.schedule.manage', 'BUTTON', @report_schedule_view, 'Reports: add, edit, pause or run Report Schedules', 'BOTH', 707, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.schedule.manage');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('report.view', 'report.loan.view', 'report.daily_collection.view', 'report.overdue_emi.view',
                  'report.agent_efficiency.view', 'report.export', 'report.schedule.view',
                  'report.schedule.manage', 'report.download_log.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'reports', 'GROUP', NULL, 'menu.reports', 'Reports', NULL, 'report', NULL, 'BOTH', 500, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'reports');

SET @g_reports = (SELECT id FROM sn_core.menu_item WHERE item_key = 'reports');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT v.item_key, 'ITEM', @g_reports, CONCAT('menu.', v.item_key), v.label, v.path, v.icon, p.id, 'BOTH', v.sort_order, 0, @now, 1
  FROM (SELECT 'reports-hub' AS item_key, 'Reports' AS label, '/app/reports' AS path, 'report' AS icon, 'report.view' AS code, 510 AS sort_order
        UNION ALL SELECT 'report-schedules', 'Report Schedules', '/app/reports/schedules', 'schedule', 'report.schedule.view',     520
        UNION ALL SELECT 'report-downloads', 'Download Log',     '/app/reports/downloads', 'history',  'report.download_log.view', 530) v
  JOIN sn_core.permission p ON p.code = v.code
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = v.item_key);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT v.k, v.val, v.t, v.n, v.d, @now, 1
  FROM (SELECT 'report.email_max_retries' AS k, '3' AS val, 'INT' AS t, 0 AS n, 'Retries after a failed scheduled report or mail before an alert (K4)' AS d
        UNION ALL SELECT 'report.email_alert_recipients', NULL, 'TEXT', 1, 'Comma-separated emails told when a scheduled report fails; empty = active ADMIN users'
        UNION ALL SELECT 'report.email_allowed_domains',  NULL, 'TEXT', 1, 'Comma-separated email domains allowed as report recipients; empty = no schedule can be saved') v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting s WHERE s.setting_key = v.k);
