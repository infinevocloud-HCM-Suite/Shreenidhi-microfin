-- tools/migration/sql/00_staging_tables.sql
-- Applied to local sn_legacy only (NEVER a Flyway migration and NEVER deployed to production).

CREATE TABLE IF NOT EXISTS sn_legacy.migration_run (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    step_name     VARCHAR(60)   NOT NULL,
    mode          VARCHAR(20)   NOT NULL,
    started_at    DATETIME(3)   NOT NULL,
    finished_at   DATETIME(3)   NULL,
    status        VARCHAR(20)   NOT NULL,
    counts_json   JSON          NULL,
    error_summary VARCHAR(1000) NULL,
    PRIMARY KEY (id),
    KEY ix_migration_run_step (step_name, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sn_legacy.migration_diff (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    run_id        BIGINT        NOT NULL,
    loan_type     VARCHAR(20)   NOT NULL,
    entity_kind   VARCHAR(40)   NOT NULL,
    legacy_key    VARCHAR(64)   NOT NULL,
    figure        VARCHAR(64)   NOT NULL,
    legacy_value  VARCHAR(255)  NULL,
    new_value     VARCHAR(255)  NULL,
    difference    VARCHAR(255)  NULL,
    status        VARCHAR(20)   NOT NULL DEFAULT 'OPEN',
    chosen_source VARCHAR(20)   NULL,
    reason        VARCHAR(500)  NULL,
    PRIMARY KEY (id),
    KEY ix_migration_diff_run (run_id, status),
    KEY ix_migration_diff_key (loan_type, entity_kind, legacy_key, figure),
    CONSTRAINT fk_migration_diff_run FOREIGN KEY (run_id) REFERENCES sn_legacy.migration_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sn_legacy.migration_decision (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    loan_type     VARCHAR(20)   NOT NULL,
    entity_kind   VARCHAR(40)   NOT NULL,
    legacy_key    VARCHAR(64)   NOT NULL,
    figure        VARCHAR(64)   NOT NULL,
    chosen_source VARCHAR(20)   NOT NULL,
    chosen_value  VARCHAR(255)  NULL,
    reason        VARCHAR(500)  NOT NULL,
    decided_at    DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_migration_decision (loan_type, entity_kind, legacy_key, figure)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sn_legacy.migration_id_map (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    entity_kind   VARCHAR(30) NOT NULL,
    legacy_id     BIGINT      NOT NULL,
    legacy_code   VARCHAR(64) NULL,
    target_schema VARCHAR(30) NOT NULL,
    target_table  VARCHAR(64) NOT NULL,
    target_id     BIGINT      NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_migration_id_map (entity_kind, legacy_id),
    KEY ix_migration_id_map_target (target_schema, target_table, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
