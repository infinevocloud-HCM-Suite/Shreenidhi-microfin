-- backend/src/main/resources/db/migration/V3__T-03_permission_catalogue_admin_role.sql
-- T-03: value checks on the permission tables, the first catalogue rows, the system admin role and its grants.
-- created_by = 1 (system user, T-07). Every later migration that adds permission rows also grants them to ADMIN.

ALTER TABLE sn_core.permission
    ADD CONSTRAINT ck_permission_kind      CHECK (kind IN ('MENU', 'SCREEN', 'BUTTON', 'API')),
    ADD CONSTRAINT ck_permission_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

ALTER TABLE sn_core.roles
    ADD CONSTRAINT ck_roles_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

ALTER TABLE sn_core.role_permission
    ADD CONSTRAINT ck_role_permission_scope CHECK (scope IN ('OWN', 'BRANCH', 'ALL'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('home.view',       'SCREEN', NULL, 'Home',                                  'BOTH', 10, 0, @now, 1),
 ('permission.view', 'API',    NULL, 'Read the permission catalogue (Roles)', 'BOTH', 20, 0, @now, 1);

INSERT INTO sn_core.roles (code, name, description, loan_type, system_role, active, created_at, created_by) VALUES
 ('ADMIN', 'Administrator', 'Holds every permission with scope All. Cannot be deleted.', 'BOTH', 1, 1, @now, 1);

-- ADMIN gets every row already in the catalogue (this ticket's two, plus T-32's rows if its migration ran first).
INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

