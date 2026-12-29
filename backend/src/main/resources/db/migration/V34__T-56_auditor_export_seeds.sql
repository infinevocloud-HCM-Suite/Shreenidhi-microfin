-- backend/src/main/resources/db/migration/V34__T-56_auditor_export_seeds.sql
-- T-56: auditor export permission, ADMIN grant, and Reports menu item (decision A6).
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.auditor.export', 'SCREEN', @report_view,
       'Reports: auditor export (journal, trial balance, loan statements)',
       'BOTH', 709, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.auditor.export');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'report.auditor.export'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

SET @g_reports = (SELECT id FROM sn_core.menu_item WHERE item_key = 'reports');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'auditor-export', 'ITEM', @g_reports, 'menu.auditor-export', 'Auditor Export',
       '/app/reports/auditor-export', 'download', p.id, 'BOTH', 540, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'report.auditor.export'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'auditor-export');
