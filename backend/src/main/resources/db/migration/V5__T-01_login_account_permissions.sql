-- backend/src/main/resources/db/migration/V4__T-01_login_account_permissions.sql
-- T-01: login audit event check; account and password-reset permissions, granted to ADMIN (T-03 rule 14).
-- created_by = 1 (system user, T-07). No users are seeded: the first admin comes from the environment.

ALTER TABLE sn_core.login_audit
    ADD CONSTRAINT ck_login_audit_event
        CHECK (event IN ('LOGIN_OK', 'LOGIN_FAIL', 'LOGOUT', 'LOCKED', 'PASSWORD_RESET'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.view',        'SCREEN', NULL, 'My account',                                       'BOTH', 800, 0, @now, 1),
 ('user.password.reset', 'API',    NULL, 'Reset a user''s password and unlock the account',  'BOTH', 810, 0, @now, 1);

SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.password.change', 'API', @account, 'Change own password',          'BOTH', 801, 0, @now, 1),
 ('account.workspace.pick',  'API', @account, 'Pick or switch the workspace', 'BOTH', 802, 0, @now, 1),
 ('account.logout',          'API', @account, 'Log out',                      'BOTH', 803, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('account.view', 'account.password.change', 'account.workspace.pick', 'account.logout',
                  'user.password.reset')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
