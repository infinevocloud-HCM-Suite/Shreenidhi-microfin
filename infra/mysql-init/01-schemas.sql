-- Runs once, on first start of an empty data volume (and in Testcontainers).
-- Creates the three empty application schemas; user creation and privileges live in 02-users.sh (env-driven)
-- and AppGrantsFlywayCallback (allowlisted per-table grants applied right after Flyway creates/updates tables).

CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
