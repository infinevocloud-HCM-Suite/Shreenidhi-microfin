-- V1__T-00_job_run_log.sql
CREATE TABLE sn_core.job_run_log (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    job_name      VARCHAR(80)   NOT NULL,
    run_date      DATE          NOT NULL,
    status        VARCHAR(30)   NOT NULL,
    started_at    DATETIME(3)   NOT NULL,
    finished_at   DATETIME(3)   NULL,
    rows_affected INT           NULL,
    attempts      INT           NOT NULL DEFAULT 1,
    message       VARCHAR(1000) NULL,
    created_at    DATETIME(3)   NOT NULL,
    created_by    BIGINT        NOT NULL,
    updated_at    DATETIME(3)   NULL,
    updated_by    BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_run_log_job_date (job_name, run_date),
    KEY ix_job_run_log_status (status, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

