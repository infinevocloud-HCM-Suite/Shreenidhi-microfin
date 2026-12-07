-- Runs once, on first start of an empty data volume (and in Testcontainers).
-- Creates the three application schemas and the two least-privilege database users (architecture §6a A2).

CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- In docker-compose, MYSQL_USER creates sn_app with DB_PASSWORD before this runs; IF NOT EXISTS keeps that password.
-- In Testcontainers (where MYSQL_USER is not set), this creates sn_app so privilege tests can connect as sn_app.
CREATE USER IF NOT EXISTS 'sn_app'@'%'     IDENTIFIED BY 'change-me-app';
CREATE USER IF NOT EXISTS 'sn_migrate'@'%' IDENTIFIED BY 'change-me-migrate';

-- Migration user: full DDL + DML on the three schemas only (runs Flyway).
GRANT ALL PRIVILEGES ON sn_core.*     TO 'sn_migrate'@'%';
GRANT ALL PRIVILEGES ON sn_business.* TO 'sn_migrate'@'%';
GRANT ALL PRIVILEGES ON sn_group.*    TO 'sn_migrate'@'%';

-- Application user (sn_app): append-only (SELECT, INSERT) on immutable audit/money tables,
-- and full DML (SELECT, INSERT, UPDATE, DELETE) on all other tables.
-- MySQL privileges are additive (table-level REVOKE cannot override schema-level GRANT), so we grant
-- SELECT, INSERT at schema level and UPDATE, DELETE explicitly on every mutable table.
GRANT SELECT, INSERT ON sn_core.*     TO 'sn_app'@'%';
GRANT SELECT, INSERT ON sn_business.* TO 'sn_app'@'%';
GRANT SELECT, INSERT ON sn_group.*    TO 'sn_app'@'%';

-- sn_core mutable tables (everything except audit_log)
GRANT UPDATE, DELETE ON sn_core.job_run_log         TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.user_login          TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.users               TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.roles               TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.permission          TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.role_permission     TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.user_role           TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.user_branch         TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.refresh_token       TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.login_audit         TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.state               TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.region              TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.branch              TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.number_sequence     TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.stage               TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_core.notification_outbox TO 'sn_app'@'%';

-- sn_business mutable tables (everything except loan_charge, loan_receipt, loan_allocation)
GRANT UPDATE, DELETE ON sn_business.loan_account        TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_business.loan_installment    TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_business.cash_handover       TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_business.loan_status_history TO 'sn_app'@'%';

-- sn_group mutable tables (everything except loan_charge, loan_receipt, loan_allocation)
GRANT UPDATE, DELETE ON sn_group.loan_account        TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_group.loan_installment    TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_group.cash_handover       TO 'sn_app'@'%';
GRANT UPDATE, DELETE ON sn_group.loan_status_history TO 'sn_app'@'%';

FLUSH PRIVILEGES;
