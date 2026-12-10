-- backend/src/main/resources/db/migration/V8__T-05_default_workspace_check.sql
-- T-05: users.default_workspace is NULL (ask each time), BUSINESS or GROUP. No data change.

ALTER TABLE sn_core.users
    ADD CONSTRAINT ck_users_default_workspace
        CHECK (default_workspace IS NULL OR default_workspace IN ('BUSINESS', 'GROUP'));
