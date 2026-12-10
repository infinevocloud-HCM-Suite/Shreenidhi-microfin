-- backend/src/main/resources/db/migration/V9__T-24_roles_users_admin.sql
-- T-24: single-branch flag and role-name uniqueness on roles; unique phone per login; Roles/Users permission codes,
-- parents for the existing user/permission codes, ADMIN grants (T-03 rule 14). created_by = 1 (system user).

ALTER TABLE sn_core.roles
    ADD COLUMN single_branch TINYINT(1) NOT NULL DEFAULT 0 AFTER system_role,
    ADD UNIQUE KEY uk_roles_name_type (name, loan_type);

ALTER TABLE sn_core.user_login
    ADD UNIQUE KEY uk_user_login_phone (phone);

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('role.view', 'SCREEN', NULL, 'Roles', 'BOTH', 820, 0, @now, 1),
 ('user.view', 'SCREEN', NULL, 'Users', 'BOTH', 830, 1, @now, 1);

SET @role_view = (SELECT id FROM sn_core.permission WHERE code = 'role.view');
SET @user_view = (SELECT id FROM sn_core.permission WHERE code = 'user.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('role.edit',       'BUTTON', @role_view, 'Add, edit, deactivate roles and their permissions', 'BOTH', 821, 0, @now, 1),
 ('user.edit',       'BUTTON', @user_view, 'Add and edit users, their roles and branches',      'BOTH', 831, 1, @now, 1),
 ('user.deactivate', 'BUTTON', @user_view, 'Deactivate and reactivate users',                   'BOTH', 832, 1, @now, 1);

UPDATE sn_core.permission SET parent_id = @role_view, updated_at = @now, updated_by = 1
 WHERE code = 'permission.view';
UPDATE sn_core.permission SET parent_id = @user_view, updated_at = @now, updated_by = 1
 WHERE code IN ('user.password.reset', 'user.session.view', 'user.session.end');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('role.view', 'role.edit', 'user.view', 'user.edit', 'user.deactivate')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

