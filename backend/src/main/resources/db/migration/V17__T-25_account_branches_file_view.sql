-- backend/src/main/resources/db/migration/V17__T-25_account_branches_file_view.sql
-- T-25: two implicit account codes (my branches, open a signed file link), granted to ADMIN as T-03 requires.
-- created_by = 1 (system user, T-07). sort_order 805/806 follows T-06's account.menu.view (804).

SET @now = CURRENT_TIMESTAMP(3);
SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.branches',  'API', @account, 'List my branches (filters)',  'BOTH', 805, 0, @now, 1),
 ('account.file.view', 'API', @account, 'Open a signed document link', 'BOTH', 806, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('account.branches', 'account.file.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
