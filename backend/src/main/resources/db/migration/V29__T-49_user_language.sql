-- backend/src/main/resources/db/migration/V29__T-49_user_language.sql
-- T-49: per-user preferred language (en / kn) and implicit account.language.change permission.

ALTER TABLE sn_core.users
    ADD COLUMN preferred_language VARCHAR(10) NOT NULL DEFAULT 'en' AFTER default_workspace,
    ADD CONSTRAINT chk_users_preferred_language CHECK (preferred_language IN ('en', 'kn'));

SET @now = CURRENT_TIMESTAMP(3);
SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
VALUES ('account.language.change', 'API', @account, 'Change own preferred language', 'BOTH', 807, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
FROM sn_core.roles r
JOIN sn_core.permission p
WHERE r.code = 'ADMIN'
  AND p.code = 'account.language.change'
  AND NOT EXISTS (
      SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id
  );
