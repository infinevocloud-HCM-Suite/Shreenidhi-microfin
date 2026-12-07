-- Runs once, on first start of an empty data volume (and in Testcontainers).
-- Creates the three empty application schemas and the two least-privilege database users (architecture §6a A2).

CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- In docker-compose, MYSQL_USER creates sn_app with DB_PASSWORD before this runs; IF NOT EXISTS keeps that password.
-- In Testcontainers (where MYSQL_USER is not set), this creates sn_app so privilege tests can connect as sn_app.
CREATE USER IF NOT EXISTS 'sn_app'@'%'     IDENTIFIED BY 'change-me-app';
CREATE USER IF NOT EXISTS 'sn_migrate'@'%' IDENTIFIED BY 'change-me-migrate';

-- Migration user: full DDL + DML + GRANT OPTION on the three schemas only (runs Flyway).
GRANT ALL PRIVILEGES ON sn_core.*     TO 'sn_migrate'@'%' WITH GRANT OPTION;
GRANT ALL PRIVILEGES ON sn_business.* TO 'sn_migrate'@'%' WITH GRANT OPTION;
GRANT ALL PRIVILEGES ON sn_group.*    TO 'sn_migrate'@'%' WITH GRANT OPTION;

-- Application user (sn_app): schema-wide append-only rights (SELECT, INSERT).
-- Because MySQL checks table existence at GRANT time and forbids table-level REVOKE from db.*,
-- AppGrantsFlywayCallback grants UPDATE, DELETE on all non-immutable tables right after migrations create them.
GRANT SELECT, INSERT ON sn_core.*     TO 'sn_app'@'%';
GRANT SELECT, INSERT ON sn_business.* TO 'sn_app'@'%';
GRANT SELECT, INSERT ON sn_group.*    TO 'sn_app'@'%';

FLUSH PRIVILEGES;
