-- backend/src/main/resources/db/migration/V34__T-22_dashboard_permissions.sql
-- T-22: three scoped dashboard actions under home.view, granted to ADMIN. created_by = 1 (system user, T-07).
SET @now = CURRENT_TIMESTAMP(3);
SET @home_view = (SELECT id FROM sn_core.permission WHERE code = 'home.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'SCREEN', @home_view, v.label, 'BOTH', v.sort_order, 1, @now, 1
  FROM (          SELECT 'dashboard.portfolio.view'  AS code, 'Home: portfolio cards (open loans, outstanding, overdue, penalty due)' AS label, 11 AS sort_order
        UNION ALL SELECT 'dashboard.collection.view',        'Home: collection cards (expected, collected, efficiency for a period)',       12
        UNION ALL SELECT 'dashboard.pipeline.view',          'Home: pipeline cards (applications by stage, submitted, disbursed, rejected)', 13
       ) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('dashboard.portfolio.view', 'dashboard.collection.view', 'dashboard.pipeline.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
