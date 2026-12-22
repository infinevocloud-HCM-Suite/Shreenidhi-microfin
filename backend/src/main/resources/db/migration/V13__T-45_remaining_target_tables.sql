-- backend/src/main/resources/db/migration/V13__T-45_remaining_target_tables.sql
-- Local side-branch target schema completion for migration testing:
-- creates the remaining 27 target tables from docs/base/database.md across sn_core (2),
-- sn_business (12), and sn_group (13). FKs on loan_account.(application_id, borrower_id)
-- remain deferred to T-33/T-34/T-41/T-42 so existing ledger tests stay green.

-- ===================================================================== sn_core: reporting (2)
CREATE TABLE sn_core.report_schedule (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    report_code   VARCHAR(40)   NOT NULL,
    loan_type     VARCHAR(30)   NOT NULL,                     -- BUSINESS, GROUP, BOTH
    branch_id     BIGINT        NULL,
    recipients    VARCHAR(1000) NOT NULL,
    frequency     VARCHAR(30)   NOT NULL,                     -- DAILY, WEEKLY, MONTHLY
    run_time      TIME          NOT NULL,
    day_of_week   TINYINT       NULL,
    day_of_month  TINYINT       NULL,
    last_run_at   DATETIME(3)   NULL,
    next_run_at   DATETIME(3)   NOT NULL,
    retry_count   INT           NOT NULL DEFAULT 0,
    active        TINYINT(1)    NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_report_schedule_next (active, next_run_at),
    KEY ix_report_schedule_branch (branch_id),
    CONSTRAINT fk_report_schedule_branch FOREIGN KEY (branch_id) REFERENCES sn_core.branch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.report_download_log (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    report_code  VARCHAR(40) NOT NULL,
    loan_type    VARCHAR(30) NOT NULL,                        -- BUSINESS, GROUP
    format       VARCHAR(20) NOT NULL,                        -- SCREEN, XLSX, PDF, EMAIL
    filters_json JSON        NULL,
    at           DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_report_download_user_at (user_id, at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: customers, pipeline, agents (12)
CREATE TABLE sn_business.customer (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    customer_number VARCHAR(30)  NOT NULL,
    aadhaar_number  CHAR(12)     NOT NULL,
    pan_number      CHAR(10)     NULL,
    name            VARCHAR(120) NOT NULL,
    gender          VARCHAR(20)  NULL,
    date_of_birth   DATE         NULL,
    marital_status  VARCHAR(30)  NULL,
    phone           VARCHAR(10)  NOT NULL,
    email           VARCHAR(120) NULL,
    address         VARCHAR(500) NOT NULL,
    district        VARCHAR(80)  NULL,
    state_id        BIGINT       NULL,                        -- sn_core.state (no cross-schema FK)
    pincode         CHAR(6)      NULL,
    business_name   VARCHAR(150) NULL,
    business_type   VARCHAR(40)  NULL,
    branch_id       BIGINT       NOT NULL,                    -- sn_core.branch (no cross-schema FK)
    status          VARCHAR(30)  NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE, INACTIVE, BLACKLISTED
    migrated_from   VARCHAR(50)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_number (customer_number),
    UNIQUE KEY uk_customer_aadhaar (aadhaar_number),
    UNIQUE KEY uk_customer_phone (phone),
    KEY ix_customer_pan (pan_number),
    KEY ix_customer_branch (branch_id),
    KEY ix_customer_migrated (migrated_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.customer_file (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    customer_id  BIGINT       NOT NULL,
    file_type    VARCHAR(40)  NOT NULL,
    storage_key  VARCHAR(255) NOT NULL,
    file_name    VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes   INT          NOT NULL,
    uploaded_at  DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_customer_file_customer (customer_id),
    CONSTRAINT fk_biz_customer_file_customer FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_application (
    id                   BIGINT        NOT NULL AUTO_INCREMENT,
    application_number   VARCHAR(30)   NOT NULL,
    customer_id          BIGINT        NOT NULL,
    branch_id            BIGINT        NOT NULL,              -- sn_core.branch
    product_id           BIGINT        NOT NULL,              -- sn_core.loan_product
    requested_amount     DECIMAL(15,2) NOT NULL DEFAULT 0,
    sanctioned_amount    DECIMAL(15,2) NULL,
    interest_rate        DECIMAL(9,4)  NOT NULL,
    rate_basis           VARCHAR(30)   NOT NULL,
    rate_overridden_by   BIGINT        NULL,
    tenure_months        INT           NOT NULL,
    loan_purpose         VARCHAR(255)  NULL,
    existing_loan_amount DECIMAL(15,2) NULL,
    shop_address         VARCHAR(500)  NULL,
    years_in_business    INT           NULL,
    monthly_income       DECIMAL(15,2) NULL,
    current_stage        VARCHAR(30)   NOT NULL,
    stage_status         VARCHAR(30)   NOT NULL,              -- PENDING, SENT_BACK, DONE, FAILED
    status               VARCHAR(30)   NOT NULL,              -- IN_PROGRESS, APPROVED, REJECTED, DISBURSED
    rejection_reason     VARCHAR(500)  NULL,
    applied_on           DATE          NOT NULL,
    migrated_from        VARCHAR(50)   NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_app_number (application_number),
    KEY ix_biz_app_customer (customer_id),
    KEY ix_biz_app_branch (branch_id),
    KEY ix_biz_app_stage (current_stage),
    KEY ix_biz_app_status (status),
    KEY ix_biz_app_migrated (migrated_from),
    CONSTRAINT fk_biz_app_customer FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.guarantor (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    seq_no         INT          NOT NULL,
    customer_id    BIGINT       NULL,
    name           VARCHAR(120) NOT NULL,
    phone          VARCHAR(10)  NOT NULL,
    aadhaar_number CHAR(12)     NOT NULL,
    pan_number     CHAR(10)     NULL,
    relation       VARCHAR(40)  NULL,
    address        VARCHAR(500) NULL,
    occupation     VARCHAR(80)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_guarantor_seq (application_id, seq_no),
    KEY ix_biz_guarantor_app (application_id),
    KEY ix_biz_guarantor_aadhaar (aadhaar_number),
    CONSTRAINT fk_biz_guarantor_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_guarantor_customer FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.application_file (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    guarantor_id   BIGINT       NULL,
    file_type      VARCHAR(40)  NOT NULL,
    storage_key    VARCHAR(255) NOT NULL,
    file_name      VARCHAR(255) NOT NULL,
    content_type   VARCHAR(100) NOT NULL,
    size_bytes     INT          NOT NULL,
    uploaded_at    DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_biz_app_file_app (application_id),
    KEY ix_biz_app_file_guarantor (guarantor_id),
    CONSTRAINT fk_biz_app_file_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_app_file_guarantor FOREIGN KEY (guarantor_id) REFERENCES sn_business.guarantor (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.document_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    result         VARCHAR(30)  NOT NULL,                     -- APPROVED, REJECTED, CORRECTION
    remarks        VARCHAR(500) NULL,
    verified_on    DATE         NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_doc_verif_app (application_id),
    CONSTRAINT fk_biz_doc_verif_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.document_check (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    verification_id     BIGINT       NOT NULL,
    application_file_id BIGINT       NULL,
    customer_file_id    BIGINT       NULL,
    result              VARCHAR(30)  NOT NULL,                -- OK, REJECTED
    remarks             VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_biz_doc_check_verif (verification_id),
    CONSTRAINT fk_biz_doc_check_verif FOREIGN KEY (verification_id) REFERENCES sn_business.document_verification (id),
    CONSTRAINT fk_biz_doc_check_app_file FOREIGN KEY (application_file_id) REFERENCES sn_business.application_file (id),
    CONSTRAINT fk_biz_doc_check_cust_file FOREIGN KEY (customer_file_id) REFERENCES sn_business.customer_file (id),
    CONSTRAINT ck_biz_doc_check_target CHECK ((application_file_id IS NULL) <> (customer_file_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(30)  NOT NULL,                     -- APPLICANT, GUARANTOR_1, GUARANTOR_2
    attempt_no     INT          NOT NULL,
    call_date      DATE         NOT NULL,
    result         VARCHAR(30)  NOT NULL,                     -- VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_biz_tele_verif_app (application_id),
    CONSTRAINT fk_biz_tele_verif_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.shop_verification (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    visit_date         DATE         NOT NULL,
    address_verified   TINYINT(1)   NOT NULL DEFAULT 0,
    activity_verified  TINYINT(1)   NOT NULL DEFAULT 0,
    existence_verified TINYINT(1)   NOT NULL DEFAULT 0,
    result             VARCHAR(30)  NOT NULL,                 -- APPROVED, REJECTED
    remarks            VARCHAR(500) NOT NULL,
    latitude           DECIMAL(9,6) NULL,
    longitude          DECIMAL(9,6) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_shop_verif_app (application_id),
    CONSTRAINT fk_biz_shop_verif_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    charge_id                 BIGINT        NULL,
    receipt_id                BIGINT        NULL,
    status                    VARCHAR(30)   NOT NULL,         -- DUE, PAID, WAIVED
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_fee_app (application_id),
    CONSTRAINT fk_biz_fee_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_fee_charge FOREIGN KEY (charge_id) REFERENCES sn_business.loan_charge (id),
    CONSTRAINT fk_biz_fee_receipt FOREIGN KEY (receipt_id) REFERENCES sn_business.loan_receipt (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.disbursement (
    id                       BIGINT        NOT NULL AUTO_INCREMENT,
    application_id           BIGINT        NOT NULL,
    loan_id                  BIGINT        NULL,
    disbursed_amount         DECIMAL(15,2) NOT NULL DEFAULT 0,
    disbursed_on             DATE          NOT NULL,
    mode                     VARCHAR(30)   NOT NULL,
    reference                VARCHAR(80)   NULL,
    proof_file_id            BIGINT        NULL,
    collection_agent_user_id BIGINT        NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_disb_app (application_id),
    UNIQUE KEY uk_biz_disb_loan (loan_id),
    CONSTRAINT fk_biz_disb_app FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_disb_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_biz_disb_proof FOREIGN KEY (proof_file_id) REFERENCES sn_business.application_file (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.agent_loan_assignment (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id       BIGINT       NOT NULL,
    agent_user_id BIGINT       NOT NULL,
    kind          VARCHAR(30)  NOT NULL,                      -- PERMANENT, TEMPORARY
    start_date    DATE         NOT NULL,
    end_date      DATE         NULL,
    reason        VARCHAR(500) NULL,
    assigned_by   BIGINT       NOT NULL,
    ended_by      BIGINT       NULL,
    end_reason    VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_biz_ala_loan (loan_id),
    KEY ix_biz_ala_agent_dates (agent_user_id, start_date, end_date),
    CONSTRAINT fk_biz_ala_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: members, centres, pipeline, foreclosure (13)
CREATE TABLE sn_group.member (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    member_number  VARCHAR(30)   NOT NULL,
    aadhaar_number CHAR(12)      NOT NULL,
    pan_number     CHAR(10)      NULL,
    first_name     VARCHAR(60)   NOT NULL,
    last_name      VARCHAR(60)   NULL,
    gender         VARCHAR(20)   NULL,
    date_of_birth  DATE          NULL,
    phone          VARCHAR(10)   NOT NULL,
    address        VARCHAR(500)  NULL,
    pincode        CHAR(6)       NULL,
    monthly_income DECIMAL(15,2) NULL,
    occupation     VARCHAR(40)   NULL,
    branch_id      BIGINT        NOT NULL,                    -- sn_core.branch
    status         VARCHAR(30)   NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE, INACTIVE, BLACKLISTED
    migrated_from  VARCHAR(50)   NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_member_number (member_number),
    UNIQUE KEY uk_grp_member_aadhaar (aadhaar_number),
    KEY ix_grp_member_phone (phone),
    KEY ix_grp_member_branch (branch_id),
    KEY ix_grp_member_migrated (migrated_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.nominee (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    member_id      BIGINT       NOT NULL,
    name           VARCHAR(120) NOT NULL,
    relation       VARCHAR(40)  NOT NULL,
    date_of_birth  DATE         NULL,
    phone          VARCHAR(10)  NULL,
    aadhaar_number CHAR(12)     NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_nominee_member (member_id),
    CONSTRAINT fk_grp_nominee_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.member_file (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    member_id    BIGINT       NOT NULL,
    nominee_id   BIGINT       NULL,
    file_type    VARCHAR(40)  NOT NULL,
    storage_key  VARCHAR(255) NOT NULL,
    file_name    VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes   INT          NOT NULL,
    uploaded_at  DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_member_file_member (member_id),
    CONSTRAINT fk_grp_member_file_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT fk_grp_member_file_nominee FOREIGN KEY (nominee_id) REFERENCES sn_group.nominee (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    centre_number VARCHAR(30)  NOT NULL,
    name          VARCHAR(120) NOT NULL,
    branch_id     BIGINT       NOT NULL,                      -- sn_core.branch
    meeting_day   VARCHAR(20)  NOT NULL,                      -- MON..SUN, DAILY
    meeting_time  TIME         NULL,
    meeting_place VARCHAR(255) NULL,
    max_members   INT          NOT NULL,
    min_members   INT          NOT NULL,
    status        VARCHAR(30)  NOT NULL DEFAULT 'ACTIVE',     -- ACTIVE, INACTIVE, CLOSED
    migrated_from VARCHAR(50)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_centre_number (centre_number),
    KEY ix_grp_centre_branch (branch_id),
    KEY ix_grp_centre_migrated (migrated_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_agent (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id     BIGINT       NOT NULL,
    agent_user_id BIGINT       NOT NULL,
    start_date    DATE         NOT NULL,
    end_date      DATE         NULL,
    reason        VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_centre_agent_centre (centre_id),
    KEY ix_grp_centre_agent_user (agent_user_id),
    CONSTRAINT fk_grp_centre_agent_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_member (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id    BIGINT       NOT NULL,
    member_id    BIGINT       NOT NULL,
    is_leader    TINYINT(1)   NOT NULL DEFAULT 0,
    joined_on    DATE         NOT NULL,
    left_on      DATE         NULL,
    leave_reason VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_cm_centre (centre_id),
    KEY ix_grp_cm_member (member_id),
    CONSTRAINT fk_grp_cm_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT fk_grp_cm_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_size_request (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id        BIGINT       NOT NULL,
    requested_size   INT          NOT NULL,
    reason           VARCHAR(500) NULL,
    status           VARCHAR(30)  NOT NULL,                   -- PENDING, APPROVED, REJECTED
    decided_by       BIGINT       NULL,
    decided_at       DATETIME(3)  NULL,
    decision_remarks VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_csr_centre (centre_id),
    CONSTRAINT fk_grp_csr_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.member_loan_application (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    application_number  VARCHAR(30)   NOT NULL,
    member_id           BIGINT        NOT NULL,
    centre_id           BIGINT        NOT NULL,
    branch_id           BIGINT        NOT NULL,               -- sn_core.branch
    product_id          BIGINT        NOT NULL,               -- sn_core.loan_product
    requested_amount    DECIMAL(15,2) NOT NULL DEFAULT 0,
    sanctioned_amount   DECIMAL(15,2) NULL,
    interest_rate       DECIMAL(9,4)  NOT NULL,
    rate_basis          VARCHAR(30)   NOT NULL,
    rate_overridden_by  BIGINT        NULL,
    tenure_months       INT           NOT NULL,
    repayment_frequency VARCHAR(30)   NOT NULL,
    loan_purpose        VARCHAR(255)  NULL,
    current_stage       VARCHAR(30)   NOT NULL,
    stage_status        VARCHAR(30)   NOT NULL,
    status              VARCHAR(30)   NOT NULL,
    rejection_reason    VARCHAR(500)  NULL,
    applied_on          DATE          NOT NULL,
    migrated_from       VARCHAR(50)   NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_app_number (application_number),
    KEY ix_grp_app_member (member_id),
    KEY ix_grp_app_centre (centre_id),
    KEY ix_grp_app_branch (branch_id),
    KEY ix_grp_app_stage (current_stage),
    KEY ix_grp_app_status (status),
    KEY ix_grp_app_migrated (migrated_from),
    CONSTRAINT fk_grp_app_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT fk_grp_app_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_document (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    file_type           VARCHAR(40)  NOT NULL,
    storage_key         VARCHAR(255) NOT NULL,
    file_name           VARCHAR(255) NOT NULL,
    content_type        VARCHAR(100) NOT NULL,
    size_bytes          INT          NOT NULL,
    verification_status VARCHAR(30)  NOT NULL DEFAULT 'PENDING', -- PENDING, OK, REJECTED
    verified_by         BIGINT       NULL,
    verified_at         DATETIME(3)  NULL,
    remarks             VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_loan_doc_app (application_id),
    CONSTRAINT fk_grp_loan_doc_app FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(30)  NOT NULL,                     -- MEMBER
    attempt_no     INT          NOT NULL,
    call_date      DATE         NOT NULL,
    result         VARCHAR(30)  NOT NULL,
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_grp_tele_verif_app (application_id),
    CONSTRAINT fk_grp_tele_verif_app FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    other_fee_amount          DECIMAL(15,2) NULL,
    charge_id                 BIGINT        NULL,
    receipt_id                BIGINT        NULL,
    status                    VARCHAR(30)   NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_fee_app (application_id),
    CONSTRAINT fk_grp_fee_app FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_fee_charge FOREIGN KEY (charge_id) REFERENCES sn_group.loan_charge (id),
    CONSTRAINT fk_grp_fee_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.disbursement (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    application_id   BIGINT        NOT NULL,
    loan_id          BIGINT        NULL,
    disbursed_amount DECIMAL(15,2) NOT NULL DEFAULT 0,
    disbursed_on     DATE          NOT NULL,
    mode             VARCHAR(30)   NOT NULL,
    reference        VARCHAR(80)   NULL,
    proof_file_id    BIGINT        NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_disb_app (application_id),
    UNIQUE KEY uk_grp_disb_loan (loan_id),
    CONSTRAINT fk_grp_disb_app FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_disb_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_grp_disb_proof FOREIGN KEY (proof_file_id) REFERENCES sn_group.loan_document (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.foreclosure (
    id                     BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id                BIGINT        NOT NULL,
    requested_on           DATE          NOT NULL,
    outstanding_at_request DECIMAL(15,2) NOT NULL DEFAULT 0,
    penalty_at_request     DECIMAL(15,2) NOT NULL DEFAULT 0,
    rebate_amount          DECIMAL(15,2) NOT NULL DEFAULT 0,
    waiver_amount          DECIMAL(15,2) NOT NULL DEFAULT 0,
    settlement_amount      DECIMAL(15,2) NOT NULL DEFAULT 0,
    approved_by            BIGINT        NULL,
    approved_at            DATETIME(3)   NULL,
    status                 VARCHAR(30)   NOT NULL,            -- REQUESTED, APPROVED, SETTLED, REJECTED
    receipt_id             BIGINT        NULL,
    rebate_charge_id       BIGINT        NULL,
    remarks                VARCHAR(500)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_foreclosure_loan (loan_id),
    CONSTRAINT fk_grp_foreclosure_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_grp_foreclosure_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_grp_foreclosure_rebate FOREIGN KEY (rebate_charge_id) REFERENCES sn_group.loan_charge (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

