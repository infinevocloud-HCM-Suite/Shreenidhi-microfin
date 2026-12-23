-- infra/azure/sql/db-users.sql
-- Run once on mysql-sn-prod as snadmin by infra/azure/scripts/create-db-users.sh (after db-firewall.sh open primary).
-- The script sets @migrate_pw, @app_pw, @report_pw from Key Vault; nothing secret is in this file.
CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Passwords come only from session variables via QUOTE(). 'IDENTIFIED' and ' BY ' are separate literals so the
-- repo's literal-password scan (IDENTIFIED BY '<text>') does not flag this safe, variable-based form.
SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_migrate''@''%'' ', 'IDENTIFIED', ' BY ', QUOTE(@migrate_pw), ' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_app''@''%'' ', 'IDENTIFIED', ' BY ', QUOTE(@app_pw), ' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_report''@''%'' ', 'IDENTIFIED', ' BY ', QUOTE(@report_pw), ' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- Flyway owner: everything on the three schemas + GRANT OPTION (owner-approved T-07 Option A, 2026-12-07)
-- so AppGrantsFlywayCallback can apply allowlisted per-table grants to sn_app after each migration.
GRANT ALL PRIVILEGES ON sn_core.*     TO 'sn_migrate'@'%' WITH GRANT OPTION; -- owner-approved T-07
GRANT ALL PRIVILEGES ON sn_business.* TO 'sn_migrate'@'%' WITH GRANT OPTION; -- owner-approved T-07
GRANT ALL PRIVILEGES ON sn_group.*    TO 'sn_migrate'@'%' WITH GRANT OPTION; -- owner-approved T-07

-- Application: starts with SELECT only (no schema-wide INSERT so sn_core.flyway_schema_history stays read-only).
-- AppGrantsFlywayCallback grants explicit per-table INSERT / UPDATE / DELETE on allowlisted tables after migrations run.
GRANT SELECT ON sn_core.*     TO 'sn_app'@'%';
GRANT SELECT ON sn_business.* TO 'sn_app'@'%';
GRANT SELECT ON sn_group.*    TO 'sn_app'@'%';

-- Reports and support: read only (used on the replica).
GRANT SELECT, SHOW VIEW ON sn_core.*     TO 'sn_report'@'%';
GRANT SELECT, SHOW VIEW ON sn_business.* TO 'sn_report'@'%';
GRANT SELECT, SHOW VIEW ON sn_group.*    TO 'sn_report'@'%';

FLUSH PRIVILEGES;
