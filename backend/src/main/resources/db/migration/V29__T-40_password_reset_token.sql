-- backend/src/main/resources/db/migration/V29__T-40_password_reset_token.sql
-- T-40: single-use, hashed password reset tokens for self-service forgot-password by email.

CREATE TABLE sn_core.password_reset_token (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    login_id     BIGINT       NOT NULL,
    token_hash   CHAR(64)     NOT NULL,
    expires_at   DATETIME(3)  NOT NULL,
    used_at      DATETIME(3)  NULL,
    revoked_at   DATETIME(3)  NULL,
    requested_ip VARCHAR(45)  NULL,
    used_ip      VARCHAR(45)  NULL,
    created_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NOT NULL,
    updated_at   DATETIME(3)  NULL,
    updated_by   BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prt_token_hash (token_hash),
    KEY ix_prt_login_live (login_id, used_at, revoked_at, expires_at),
    CONSTRAINT fk_prt_login FOREIGN KEY (login_id) REFERENCES sn_core.user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
