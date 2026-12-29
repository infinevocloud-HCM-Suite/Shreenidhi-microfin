-- backend/src/main/resources/db/migration/V34__T-55_period_due_permissions.sql
-- T-55: Period Due List report permission and ADMIN grant.
-- Next free version after V33__T-19_loan_pipeline_screen.sql. created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);
SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.period_due.view', 'SCREEN', @report_view, 'Reports: view Period Due List', 'BOTH', 709, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.period_due.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'report.period_due.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
