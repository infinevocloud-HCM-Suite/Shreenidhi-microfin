-- backend/src/main/resources/db/migration/V24__T-34_business_application.sql
-- Spec drafted this as V23; T-21 merged first and took V23, so this is V24 (owner review 2026-12-23).
-- T-34: business loan applications, guarantors, guarantor lock rows, application files,
-- loan_account.application_id FK, pipeline.application.view permission. created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== loan_application
CREATE TABLE sn_business.loan_application (
    id                      BIGINT        NOT NULL AUTO_INCREMENT,
    application_number      VARCHAR(30)   NOT NULL,
    customer_id             BIGINT        NOT NULL,
    branch_id               BIGINT        NOT NULL,                 -- sn_core.branch (no cross-schema FK)
    product_id              BIGINT        NOT NULL,                 -- sn_core.loan_product (no cross-schema FK)
    requested_amount        DECIMAL(15,2) NOT NULL,
    sanctioned_amount       DECIMAL(15,2) NULL,
    interest_rate           DECIMAL(9,4)  NOT NULL,
    rate_basis              VARCHAR(30)   NOT NULL,                 -- MONTHLY, ANNUAL
    interest_method         VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    repayment_frequency     VARCHAR(30)   NOT NULL DEFAULT 'DAILY', -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    rate_overridden_by      BIGINT        NULL,                     -- sn_core.users.id when overridden
    tenure_months           INT           NOT NULL,
    loan_purpose            VARCHAR(200)  NULL,
    has_existing_loan       TINYINT(1)    NOT NULL DEFAULT 0,
    existing_loan_amount    DECIMAL(15,2) NULL,
    existing_loan_provider  VARCHAR(150)  NULL,
    existing_loan_end_date  DATE          NULL,
    shop_address            VARCHAR(500)  NULL,
    years_in_business       INT           NULL,
    monthly_income          DECIMAL(15,2) NULL,
    terms_accepted          TINYINT(1)    NOT NULL DEFAULT 0,
    current_stage           VARCHAR(30)   NULL,                     -- written only by StageEngine via the port
    stage_status            VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    status                  VARCHAR(20)   NOT NULL DEFAULT 'IN_PROGRESS',
    rejection_reason        VARCHAR(500)  NULL,
    applied_on              DATE          NOT NULL,
    migrated_from           VARCHAR(50)   NULL,
    in_progress_customer_id BIGINT        GENERATED ALWAYS AS (
        CASE WHEN status IN ('IN_PROGRESS', 'APPROVED') THEN customer_id ELSE NULL END
    ) STORED,
    version                 BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_app_number (application_number),
    UNIQUE KEY uk_loan_app_migrated_from (migrated_from),
    UNIQUE KEY uk_loan_app_in_progress_customer (in_progress_customer_id),
    KEY ix_loan_app_customer (customer_id),
    KEY ix_loan_app_branch_stage (branch_id, current_stage, status),
    KEY ix_loan_app_status (status),
    KEY ix_loan_app_created_by (created_by),
    CONSTRAINT fk_loan_app_customer    FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id),
    CONSTRAINT ck_loan_app_rate_basis  CHECK (rate_basis IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT ck_loan_app_method      CHECK (interest_method IN ('FLAT')),
    CONSTRAINT ck_loan_app_frequency   CHECK (repayment_frequency IN ('DAILY', 'WEEKLY', 'FORTNIGHTLY', 'MONTHLY')),
    CONSTRAINT ck_loan_app_stage_stat  CHECK (stage_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_loan_app_status      CHECK (status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED')),
    CONSTRAINT ck_loan_app_amounts     CHECK (requested_amount > 0 AND (sanctioned_amount IS NULL OR sanctioned_amount > 0)),
    CONSTRAINT ck_loan_app_extra       CHECK ((monthly_income IS NULL OR monthly_income >= 0)
                                          AND (years_in_business IS NULL OR years_in_business BETWEEN 0 AND 99))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== guarantor & guarantor_lock
CREATE TABLE sn_business.guarantor (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    seq_no             INT          NOT NULL,                         -- 1, 2
    customer_id        BIGINT       NULL,                             -- set when the Aadhaar belongs to a customer
    name               VARCHAR(150) NOT NULL,
    phone              CHAR(10)     NOT NULL,
    aadhaar_number     CHAR(12)     NOT NULL,
    pan_number         CHAR(10)     NULL,
    relation           VARCHAR(40)  NOT NULL,                         -- lookup_value.code of RELATION
    relation_other     VARCHAR(100) NULL,
    occupation         VARCHAR(100) NULL,                             -- optional free text (D11)
    address            VARCHAR(500) NULL,
    active             TINYINT(1)   NOT NULL DEFAULT 1,
    deactivated_at     DATETIME(3)  NULL,
    deactivated_by     BIGINT       NULL,
    active_seq_key     INT          GENERATED ALWAYS AS (IF(active = 1, seq_no, NULL)) STORED,
    active_aadhaar_key CHAR(12)     GENERATED ALWAYS AS (IF(active = 1, aadhaar_number, NULL)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guarantor_app_seq (application_id, active_seq_key),
    UNIQUE KEY uk_guarantor_app_aadhaar (application_id, active_aadhaar_key),
    KEY ix_guarantor_aadhaar (aadhaar_number, active),
    KEY ix_guarantor_customer (customer_id),
    CONSTRAINT fk_guarantor_app      FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_guarantor_customer FOREIGN KEY (customer_id)    REFERENCES sn_business.customer (id),
    CONSTRAINT ck_guarantor_seq      CHECK (seq_no IN (1, 2)),
    CONSTRAINT ck_guarantor_active   CHECK (active IN (0, 1)),
    CONSTRAINT ck_guarantor_deact    CHECK ((active = 1 AND deactivated_at IS NULL)
                                         OR (active = 0 AND deactivated_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.guarantor_lock (
    aadhaar_number CHAR(12)    NOT NULL,
    created_at     DATETIME(3) NOT NULL,
    created_by     BIGINT      NOT NULL,
    PRIMARY KEY (aadhaar_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== application_file (guarantor and shop files)
CREATE TABLE sn_business.application_file (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    guarantor_id        BIGINT       NULL,
    applies_to          VARCHAR(20)  NOT NULL,                    -- GUARANTOR, SHOP (applicant KYC is customer_file)
    file_type           VARCHAR(40)  NOT NULL,                    -- lookup_value.code of FILE_TYPE
    storage_key         VARCHAR(255) NOT NULL,
    file_name           VARCHAR(255) NOT NULL,
    content_type        VARCHAR(50)  NOT NULL,
    size_bytes          BIGINT       NOT NULL,
    original_size_bytes BIGINT       NOT NULL,
    sha256              CHAR(64)     NOT NULL,
    uploaded_at         DATETIME(3)  NOT NULL,
    active              TINYINT(1)   NOT NULL DEFAULT 1,
    removed_at          DATETIME(3)  NULL,
    removed_by          BIGINT       NULL,
    remove_reason       VARCHAR(200) NULL,
    migrated_from       VARCHAR(50)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_file_storage_key (storage_key),
    UNIQUE KEY uk_app_file_migrated_from (migrated_from),
    KEY ix_app_file_app (application_id, active, applies_to, file_type),
    KEY ix_app_file_guarantor (guarantor_id),
    CONSTRAINT fk_app_file_app       FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_app_file_guarantor FOREIGN KEY (guarantor_id)   REFERENCES sn_business.guarantor (id),
    CONSTRAINT ck_app_file_applies   CHECK (applies_to IN ('GUARANTOR', 'SHOP')),
    CONSTRAINT ck_app_file_guarantor CHECK ((applies_to = 'GUARANTOR' AND guarantor_id IS NOT NULL)
                                         OR (applies_to = 'SHOP' AND guarantor_id IS NULL)),
    CONSTRAINT ck_app_file_active    CHECK (active IN (0, 1)),
    CONSTRAINT ck_app_file_removed   CHECK ((active = 1 AND removed_at IS NULL)
                                         OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== loan_account -> loan_application (rule 20)
ALTER TABLE sn_business.loan_account
    ADD CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id);

-- ===================================================================== permission & ADMIN grant
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'pipeline.application.view', 'API', NULL, 'Applications: list and read', 'BOTH', 602, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'pipeline.application.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'pipeline.application.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
