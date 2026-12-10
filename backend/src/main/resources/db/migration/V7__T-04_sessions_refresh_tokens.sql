-- backend/src/main/resources/db/migration/V7__T-04_sessions_refresh_tokens.sql
-- T-04: refresh-token sessions (family, client kind, workspace), per-login cut-off, login-audit events,
-- session settings, admin session permissions granted to ADMIN. created_by = 1 (system user, T-07).

ALTER TABLE sn_core.refresh_token
    ADD COLUMN family_id          CHAR(36)    NOT NULL AFTER login_id,
    ADD COLUMN client_kind        VARCHAR(10) NOT NULL AFTER family_id,
    ADD COLUMN workspace          VARCHAR(10) NULL     AFTER client_kind,
    ADD COLUMN session_started_at DATETIME(3) NOT NULL AFTER device,
    ADD COLUMN revoke_reason      VARCHAR(30) NULL     AFTER revoked_at,
    ADD COLUMN ip                 VARCHAR(45) NULL     AFTER revoke_reason,
    ADD KEY ix_refresh_token_family (family_id),
    ADD KEY ix_refresh_token_live (login_id, revoked_at, expires_at),
    ADD CONSTRAINT ck_refresh_token_client CHECK (client_kind IN ('WEB', 'APP')),
    ADD CONSTRAINT ck_refresh_token_workspace CHECK (workspace IS NULL OR workspace IN ('BUSINESS', 'GROUP')),
    ADD CONSTRAINT ck_refresh_token_reason CHECK (revoke_reason IS NULL OR revoke_reason IN
        ('ROTATED', 'LOGOUT', 'SESSION_LIMIT', 'REUSE', 'PASSWORD_CHANGED', 'PASSWORD_RESET',
         'ADMIN_ENDED', 'DEACTIVATED', 'ACCESS_CHANGED')),
    ADD CONSTRAINT ck_refresh_token_revoked CHECK ((revoked_at IS NULL) = (revoke_reason IS NULL));

ALTER TABLE sn_core.user_login
    ADD COLUMN sessions_valid_after DATETIME(3) NULL AFTER last_login_at;

ALTER TABLE sn_core.login_audit DROP CHECK ck_login_audit_event;
ALTER TABLE sn_core.login_audit
    ADD CONSTRAINT ck_login_audit_event
        CHECK (event IN ('LOGIN_OK', 'LOGIN_FAIL', 'LOGOUT', 'LOCKED', 'PASSWORD_RESET',
                         'SESSION_ENDED', 'TOKEN_REUSE'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('session.idle_minutes_office', '30',  'INT', 0, 'Minutes without use before a web session ends (L2)',                  @now, 1),
 ('session.idle_minutes_app',    '720', 'INT', 0, 'Minutes without use before a phone-app session ends (L2)',            @now, 1),
 ('session.max_hours',           '12',  'INT', 0, 'Hours after login when any session ends',                             @now, 1),
 ('session.max_active',          '2',   'INT', 0, 'Sessions one person may have at once; a new login ends the oldest',   @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('user.session.view', 'API', NULL, 'See a user''s active sessions', 'BOTH', 811, 0, @now, 1),
 ('user.session.end',  'API', NULL, 'End a user''s sessions',        'BOTH', 812, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('user.session.view', 'user.session.end')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
