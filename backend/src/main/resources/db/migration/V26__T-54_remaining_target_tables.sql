-- backend/src/main/resources/db/migration/V26__T-54_remaining_target_tables.sql
-- Spec drafted this as V27; T-21 took V23, T-34 took V24 and T-20 took V25 on develop, so this is V26.
-- T-54: the 20 target tables not created by earlier tickets (2 sn_core, 6 sn_business, 12 sn_group).
-- Tables only: no permission, menu or setting rows. Needs V24 (T-34: loan_application, guarantor,
-- application_file). No cross-schema foreign keys (database.md).

-- ===================================================================== sn_core: reports (T-26)
CREATE TABLE sn_core.report_schedule (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    report_code   VARCHAR(40)   NOT NULL,                     -- report registered in code (T-26)
    loan_type     VARCHAR(30)   NOT NULL,                     -- BUSINESS, GROUP
    branch_id     BIGINT        NULL,                         -- NULL = all branches
    branch_key    BIGINT        GENERATED ALWAYS AS (IFNULL(branch_id, 0)) STORED,
    recipients    VARCHAR(1000) NOT NULL,                     -- comma-separated e-mail addresses
    frequency     VARCHAR(30)   NOT NULL,                     -- DAILY, WEEKLY, MONTHLY
    run_time      TIME          NOT NULL,                     -- IST
    day_of_week   VARCHAR(3)    NULL,                         -- MON..SUN, WEEKLY only
    day_of_month  TINYINT       NULL,                         -- 1..31 (31 = last day), MONTHLY only
    filters_json  JSON          NULL,
    last_run_at   DATETIME(3)   NULL,
    next_run_at   DATETIME(3)   NOT NULL,
    retry_count   INT           NOT NULL DEFAULT 0,
    active        TINYINT(1)    NOT NULL DEFAULT 1,
    version       BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_schedule (report_code, loan_type, branch_key),
    KEY ix_report_schedule_next (active, next_run_at),
    KEY ix_report_schedule_branch (branch_id),
    CONSTRAINT fk_report_schedule_branch FOREIGN KEY (branch_id) REFERENCES sn_core.branch (id),
    CONSTRAINT ck_report_schedule_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_report_schedule_frequency CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    CONSTRAINT ck_report_schedule_dow CHECK (day_of_week IS NULL
        OR day_of_week IN ('MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN')),
    CONSTRAINT ck_report_schedule_dom CHECK (day_of_month IS NULL OR day_of_month BETWEEN 1 AND 31),
    CONSTRAINT ck_report_schedule_day CHECK ((frequency = 'DAILY')
        OR (frequency = 'WEEKLY' AND day_of_week IS NOT NULL)
        OR (frequency = 'MONTHLY' AND day_of_month IS NOT NULL)),
    CONSTRAINT ck_report_schedule_active CHECK (active IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.report_download_log (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    report_code  VARCHAR(40) NOT NULL,
    loan_type    VARCHAR(30) NOT NULL,                        -- BUSINESS, GROUP
    format       VARCHAR(20) NOT NULL,                        -- SCREEN, XLSX, PDF, EMAIL
    filters_json JSON        NULL,
    row_count    INT         NOT NULL DEFAULT 0,
    at           DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_report_download_user_at (user_id, at),
    KEY ix_report_download_report_at (report_code, at),
    CONSTRAINT ck_report_download_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_report_download_format CHECK (format IN ('SCREEN', 'XLSX', 'PDF', 'EMAIL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: T-52 tables (unchanged design)
CREATE TABLE sn_business.document_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    round_no       INT          NOT NULL,
    result         VARCHAR(20)  NOT NULL,                         -- APPROVED, CORRECTION, REJECTED
    remarks        VARCHAR(500) NULL,
    verified_by    BIGINT       NOT NULL,
    verified_on    DATE         NOT NULL,
    verified_at    DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_verif_round (application_id, round_no),
    CONSTRAINT fk_doc_verif_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT ck_doc_verif_result CHECK (result IN ('APPROVED', 'CORRECTION', 'REJECTED')),
    CONSTRAINT ck_doc_verif_remark CHECK (result = 'APPROVED' OR remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.document_check (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    verification_id BIGINT       NOT NULL,
    file_source     VARCHAR(20)  NOT NULL,                        -- APPLICATION_FILE, CUSTOMER_FILE
    file_id         BIGINT       NOT NULL,                        -- application_file.id or customer_file.id
    result          VARCHAR(20)  NOT NULL,                        -- OK, REJECTED
    remarks         VARCHAR(300) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_check_file (verification_id, file_source, file_id),
    KEY ix_doc_check_file (file_source, file_id),
    CONSTRAINT fk_doc_check_verif  FOREIGN KEY (verification_id) REFERENCES sn_business.document_verification (id),
    CONSTRAINT ck_doc_check_source CHECK (file_source IN ('APPLICATION_FILE', 'CUSTOMER_FILE')),
    CONSTRAINT ck_doc_check_result CHECK (result IN ('OK', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL,                         -- APPLICANT, GUARANTOR_1, GUARANTOR_2
    guarantor_id   BIGINT       NULL,
    phone_called   CHAR(10)     NOT NULL,
    attempt_no     INT          NOT NULL,
    subject_key    BIGINT       GENERATED ALWAYS AS (IFNULL(guarantor_id, 0)) STORED,
    call_date      DATE         NOT NULL,
    called_at      DATETIME(3)  NOT NULL,
    called_by      BIGINT       NOT NULL,
    result         VARCHAR(20)  NOT NULL,                         -- VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tele_verif_attempt (application_id, person, subject_key, attempt_no),
    KEY ix_tele_verif_subject_phone (application_id, person, subject_key, phone_called),
    KEY ix_tele_verif_guarantor (guarantor_id),
    CONSTRAINT fk_tele_verif_app       FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_tele_verif_guarantor FOREIGN KEY (guarantor_id)   REFERENCES sn_business.guarantor (id),
    CONSTRAINT ck_tele_verif_person    CHECK (person IN ('APPLICANT', 'GUARANTOR_1', 'GUARANTOR_2')),
    CONSTRAINT ck_tele_verif_guarantor CHECK ((person = 'APPLICANT' AND guarantor_id IS NULL)
                                           OR (person IN ('GUARANTOR_1', 'GUARANTOR_2') AND guarantor_id IS NOT NULL)),
    CONSTRAINT ck_tele_verif_result    CHECK (result IN ('VERIFIED', 'NOT_VERIFIED', 'UNREACHABLE', 'REFUSED', 'CALL_BACK')),
    CONSTRAINT ck_tele_verif_attempt   CHECK (attempt_no >= 1),
    CONSTRAINT ck_tele_verif_next_call CHECK (result NOT IN ('UNREACHABLE', 'CALL_BACK') OR next_call_on IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: fee, shop visit, disbursement (T-35)
CREATE TABLE sn_business.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,             -- sn_core.users.id when not the product percent
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_percent               DECIMAL(9,4)  NULL,             -- loan_product.fee_gst_percent at the time
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    status                    VARCHAR(20)   NOT NULL DEFAULT 'DUE',   -- DUE, PAID, WAIVED
    amount_paid               DECIMAL(15,2) NOT NULL DEFAULT 0,
    paid_on                   DATE          NULL,
    payment_mode              VARCHAR(30)   NULL,             -- lookup_value.code of PAYMENT_MODE (no FK)
    payment_reference         VARCHAR(80)   NULL,
    collected_by              BIGINT        NULL,             -- sn_core.users.id
    remarks                   VARCHAR(500)  NULL,
    charge_id                 BIGINT        NULL,             -- set when posted to the ledger
    receipt_id                BIGINT        NULL,
    migrated_from             VARCHAR(50)   NULL,             -- legacy processing_fee_records.id
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_fee_app (application_id),
    UNIQUE KEY uk_biz_fee_migrated_from (migrated_from),
    KEY ix_biz_fee_status (status, paid_on),
    KEY ix_biz_fee_charge (charge_id),
    KEY ix_biz_fee_receipt (receipt_id),
    CONSTRAINT fk_biz_fee_app     FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_fee_charge  FOREIGN KEY (charge_id)      REFERENCES sn_business.loan_charge (id),
    CONSTRAINT fk_biz_fee_receipt FOREIGN KEY (receipt_id)     REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT ck_biz_fee_status  CHECK (status IN ('DUE', 'PAID', 'WAIVED')),
    CONSTRAINT ck_biz_fee_percent CHECK (fee_percent >= 0 AND fee_percent <= 100),
    CONSTRAINT ck_biz_fee_amounts CHECK (fee_amount >= 0 AND gst_amount >= 0 AND amount_paid >= 0),
    CONSTRAINT ck_biz_fee_paid    CHECK (status <> 'PAID' OR (paid_on IS NOT NULL AND payment_mode IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.shop_verification (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    application_id     BIGINT       NOT NULL,
    round_no           INT          NOT NULL,
    visit_date         DATE         NOT NULL,
    visited_by         BIGINT       NOT NULL,
    visited_at         DATETIME(3)  NOT NULL,
    address_verified   TINYINT(1)   NOT NULL DEFAULT 0,
    activity_verified  TINYINT(1)   NOT NULL DEFAULT 0,
    existence_verified TINYINT(1)   NOT NULL DEFAULT 0,
    result             VARCHAR(20)  NOT NULL,                 -- APPROVED, REJECTED
    reject_cause       VARCHAR(20)  NULL,                     -- NOT_VERIFIED, SHOP_NOT_FOUND, BUSINESS_CLOSED
    remarks            VARCHAR(500) NOT NULL,
    latitude           DECIMAL(9,6) NULL,
    longitude          DECIMAL(9,6) NULL,
    migrated_from      VARCHAR(50)  NULL,                     -- legacy shop_verification_records.id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_shop_verif_round (application_id, round_no),
    UNIQUE KEY uk_biz_shop_verif_migrated_from (migrated_from),
    KEY ix_biz_shop_verif_date (visit_date),
    CONSTRAINT fk_biz_shop_verif_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT ck_biz_shop_verif_result CHECK (result IN ('APPROVED', 'REJECTED')),
    CONSTRAINT ck_biz_shop_verif_cause  CHECK ((result = 'APPROVED' AND reject_cause IS NULL)
        OR (result = 'REJECTED' AND reject_cause IS NOT NULL
            AND reject_cause IN ('NOT_VERIFIED', 'SHOP_NOT_FOUND', 'BUSINESS_CLOSED'))),
    CONSTRAINT ck_biz_shop_verif_flags  CHECK (address_verified IN (0, 1) AND activity_verified IN (0, 1)
        AND existence_verified IN (0, 1)),
    CONSTRAINT ck_biz_shop_verif_round  CHECK (round_no >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.disbursement (
    id                       BIGINT        NOT NULL AUTO_INCREMENT,
    application_id           BIGINT        NOT NULL,
    loan_id                  BIGINT        NULL,              -- the loan account this disbursement created
    disbursed_amount         DECIMAL(15,2) NOT NULL,
    disbursed_on             DATE          NOT NULL,
    mode                     VARCHAR(30)   NOT NULL,          -- lookup_value.code of PAYMENT_MODE (no FK)
    reference                VARCHAR(80)   NULL,
    remarks                  VARCHAR(500)  NULL,
    proof_file_id            BIGINT        NULL,              -- application_file.id
    collection_agent_user_id BIGINT        NULL,              -- NULL only on migrated rows
    disbursed_by             BIGINT        NOT NULL,
    migrated_from            VARCHAR(50)   NULL,              -- legacy disbursement_records.id
    version                  BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_disb_app (application_id),
    UNIQUE KEY uk_biz_disb_loan (loan_id),
    UNIQUE KEY uk_biz_disb_migrated_from (migrated_from),
    KEY ix_biz_disb_date (disbursed_on),
    KEY ix_biz_disb_agent (collection_agent_user_id),
    KEY ix_biz_disb_proof (proof_file_id),
    CONSTRAINT fk_biz_disb_app    FOREIGN KEY (application_id) REFERENCES sn_business.loan_application (id),
    CONSTRAINT fk_biz_disb_loan   FOREIGN KEY (loan_id)        REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_biz_disb_proof  FOREIGN KEY (proof_file_id)  REFERENCES sn_business.application_file (id),
    CONSTRAINT ck_biz_disb_amount CHECK (disbursed_amount > 0),
    CONSTRAINT ck_biz_disb_agent  CHECK (migrated_from IS NOT NULL OR collection_agent_user_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: members (T-41)
CREATE TABLE sn_group.member (
    id                      BIGINT        NOT NULL AUTO_INCREMENT,
    member_number           VARCHAR(30)   NOT NULL,           -- <branch>/<FY>/<seq>, NumberKind.MEMBER
    aadhaar_number          CHAR(12)      NULL,               -- NULL only on migrated rows
    pan_number              CHAR(10)      NULL,
    first_name              VARCHAR(80)   NOT NULL,
    middle_name             VARCHAR(80)   NULL,
    last_name               VARCHAR(80)   NULL,
    father_name             VARCHAR(150)  NULL,
    mother_name             VARCHAR(150)  NULL,
    spouse_name             VARCHAR(150)  NULL,
    date_of_birth           DATE          NULL,               -- NULL only on migrated rows
    gender                  VARCHAR(10)   NULL,               -- MALE, FEMALE, OTHER
    marital_status          VARCHAR(10)   NULL,               -- SINGLE, MARRIED, DIVORCED, WIDOWED
    religion                VARCHAR(40)   NULL,
    category                VARCHAR(40)   NULL,
    sub_caste               VARCHAR(80)   NULL,
    phone                   CHAR(10)      NULL,               -- NULL only on migrated rows
    house_type              VARCHAR(40)   NULL,
    present_address_line1   VARCHAR(250)  NULL,
    present_address_line2   VARCHAR(250)  NULL,
    present_pincode         CHAR(6)       NULL,
    permanent_address_line1 VARCHAR(250)  NULL,
    permanent_address_line2 VARCHAR(250)  NULL,
    permanent_pincode       CHAR(6)       NULL,
    years_at_address        INT           NULL,
    monthly_income          DECIMAL(15,2) NULL,
    occupation              VARCHAR(40)   NULL,               -- lookup_value.code of OCCUPATION (no FK)
    occupation_details      VARCHAR(255)  NULL,
    branch_id               BIGINT        NOT NULL,           -- sn_core.branch (no cross-schema FK)
    status                  VARCHAR(12)   NOT NULL DEFAULT 'ACTIVE',
    status_reason           VARCHAR(200)  NULL,
    status_changed_at       DATETIME(3)   NULL,
    status_changed_by       BIGINT        NULL,
    needs_review            TINYINT(1)    NOT NULL DEFAULT 0, -- migrated rows with missing or invalid identity
    migrated_from           VARCHAR(50)   NULL,               -- legacy members.id
    version                 BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_number (member_number),
    UNIQUE KEY uk_member_aadhaar (aadhaar_number),
    UNIQUE KEY uk_member_migrated_from (migrated_from),
    KEY ix_member_phone (phone),
    KEY ix_member_pan (pan_number),
    KEY ix_member_branch_status (branch_id, status),
    KEY ix_member_name (first_name, last_name),
    KEY ix_member_created_by (created_by),
    CONSTRAINT ck_member_status         CHECK (status IN ('ACTIVE', 'INACTIVE', 'BLACKLISTED')),
    CONSTRAINT ck_member_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_member_marital_status CHECK (marital_status IS NULL
        OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    CONSTRAINT ck_member_needs_review   CHECK (needs_review IN (0, 1)),
    CONSTRAINT ck_member_income         CHECK (monthly_income IS NULL OR monthly_income >= 0),
    CONSTRAINT ck_member_identity       CHECK (migrated_from IS NOT NULL
        OR (aadhaar_number IS NOT NULL AND phone IS NOT NULL AND date_of_birth IS NOT NULL)),
    CONSTRAINT ck_member_status_reason  CHECK (status = 'ACTIVE' OR status_reason IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.nominee (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    member_id          BIGINT       NOT NULL,
    name               VARCHAR(150) NOT NULL,
    relation           VARCHAR(40)  NOT NULL,                 -- lookup_value.code of RELATION (no FK)
    relation_other     VARCHAR(100) NULL,
    father_name        VARCHAR(150) NULL,
    mother_name        VARCHAR(150) NULL,
    spouse_name        VARCHAR(150) NULL,
    date_of_birth      DATE         NULL,
    gender             VARCHAR(10)  NULL,
    marital_status     VARCHAR(10)  NULL,
    occupation_details VARCHAR(255) NULL,
    phone              CHAR(10)     NULL,
    aadhaar_number     CHAR(12)     NULL,
    pan_number         CHAR(10)     NULL,
    address_line1      VARCHAR(250) NULL,
    address_line2      VARCHAR(250) NULL,
    pincode            CHAR(6)      NULL,
    migrated_from      VARCHAR(50)  NULL,                     -- legacy nominees.id
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_nominee_member (member_id),
    UNIQUE KEY uk_nominee_migrated_from (migrated_from),
    KEY ix_nominee_aadhaar (aadhaar_number),
    CONSTRAINT fk_nominee_member         FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT ck_nominee_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_nominee_marital_status CHECK (marital_status IS NULL
        OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.member_file (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    member_id           BIGINT       NOT NULL,
    nominee_id          BIGINT       NULL,
    applies_to          VARCHAR(20)  NOT NULL,                -- MEMBER, NOMINEE
    file_type           VARCHAR(40)  NOT NULL,                -- lookup_value.code of FILE_TYPE (no FK)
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
    migrated_from       VARCHAR(50)  NULL,                    -- 'M-' + member_files.id or 'N-' + nominee_files.id (T-29)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_file_storage_key (storage_key),
    UNIQUE KEY uk_member_file_migrated_from (migrated_from),
    KEY ix_member_file_member (member_id, active, applies_to, file_type),
    KEY ix_member_file_nominee (nominee_id),
    CONSTRAINT fk_member_file_member  FOREIGN KEY (member_id)  REFERENCES sn_group.member (id),
    CONSTRAINT fk_member_file_nominee FOREIGN KEY (nominee_id) REFERENCES sn_group.nominee (id),
    CONSTRAINT ck_member_file_applies CHECK (applies_to IN ('MEMBER', 'NOMINEE')),
    CONSTRAINT ck_member_file_nominee CHECK ((applies_to = 'MEMBER' AND nominee_id IS NULL)
        OR (applies_to = 'NOMINEE' AND nominee_id IS NOT NULL)),
    CONSTRAINT ck_member_file_active  CHECK (active IN (0, 1)),
    CONSTRAINT ck_member_file_removed CHECK ((active = 1 AND removed_at IS NULL)
        OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: centres (T-42)
CREATE TABLE sn_group.centre (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    centre_number VARCHAR(30)  NOT NULL,                      -- <branch>/<FY>/<seq>, NumberKind.CENTRE
    name          VARCHAR(150) NOT NULL,
    branch_id     BIGINT       NOT NULL,                      -- sn_core.branch (no cross-schema FK)
    meeting_day   VARCHAR(5)   NOT NULL,                      -- MON..SUN, DAILY
    meeting_time  TIME         NULL,
    meeting_place VARCHAR(255) NULL,
    max_members   INT          NOT NULL DEFAULT 10,
    min_members   INT          NOT NULL DEFAULT 1,
    status        VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE',     -- ACTIVE, INACTIVE, CLOSED
    migrated_from VARCHAR(50)  NULL,                          -- legacy center.id
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_number (centre_number),
    UNIQUE KEY uk_centre_migrated_from (migrated_from),
    KEY ix_centre_branch_status (branch_id, status),
    KEY ix_centre_name (name),
    CONSTRAINT ck_centre_meeting_day CHECK (meeting_day IN ('MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN', 'DAILY')),
    CONSTRAINT ck_centre_status      CHECK (status IN ('ACTIVE', 'INACTIVE', 'CLOSED')),
    CONSTRAINT ck_centre_size        CHECK (min_members >= 1 AND max_members >= min_members)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_agent (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id      BIGINT       NOT NULL,
    agent_user_id  BIGINT       NOT NULL,                     -- sn_core.users (no cross-schema FK)
    start_date     DATE         NOT NULL,
    end_date       DATE         NULL,                         -- NULL = current agent
    reason         VARCHAR(200) NULL,
    open_centre_id BIGINT       GENERATED ALWAYS AS (IF(end_date IS NULL, centre_id, NULL)) STORED,
    migrated_from  VARCHAR(50)  NULL,                         -- legacy center.id (one row per centre)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_agent_open (open_centre_id),
    UNIQUE KEY uk_centre_agent_migrated_from (migrated_from),
    KEY ix_centre_agent_centre (centre_id, start_date),
    KEY ix_centre_agent_agent (agent_user_id, start_date, end_date),
    CONSTRAINT fk_centre_agent_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_centre_agent_dates  CHECK (end_date IS NULL OR end_date >= start_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_member (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    centre_id        BIGINT       NOT NULL,
    member_id        BIGINT       NOT NULL,
    is_leader        TINYINT(1)   NOT NULL DEFAULT 0,
    joined_on        DATE         NOT NULL,
    left_on          DATE         NULL,                       -- NULL = active membership
    leave_reason     VARCHAR(200) NULL,
    active_member_id BIGINT       GENERATED ALWAYS AS (IF(left_on IS NULL, member_id, NULL)) STORED,
    migrated_from    VARCHAR(50)  NULL,                       -- legacy center_member_mapping.id
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_member_active (active_member_id),
    UNIQUE KEY uk_centre_member_migrated_from (migrated_from),
    KEY ix_centre_member_centre (centre_id, left_on),
    KEY ix_centre_member_member (member_id),
    CONSTRAINT fk_centre_member_centre FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT fk_centre_member_member FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT ck_centre_member_leader CHECK (is_leader IN (0, 1)),
    CONSTRAINT ck_centre_member_dates  CHECK (left_on IS NULL OR left_on >= joined_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.centre_size_request (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    centre_id         BIGINT        NOT NULL,
    current_size      INT           NOT NULL,                 -- centre.max_members when requested
    requested_size    INT           NOT NULL,
    reason            VARCHAR(2000) NULL,
    status            VARCHAR(12)   NOT NULL DEFAULT 'PENDING',   -- PENDING, APPROVED, REJECTED
    requested_by      BIGINT        NOT NULL,
    requested_at      DATETIME(3)   NOT NULL,
    decided_by        BIGINT        NULL,
    decided_at        DATETIME(3)   NULL,
    decision_remarks  VARCHAR(500)  NULL,
    pending_centre_id BIGINT        GENERATED ALWAYS AS (IF(status = 'PENDING', centre_id, NULL)) STORED,
    migrated_from     VARCHAR(50)   NULL,                     -- legacy center_size_request.id
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centre_size_req_pending (pending_centre_id),
    UNIQUE KEY uk_centre_size_req_migrated_from (migrated_from),
    KEY ix_centre_size_req_centre (centre_id),
    KEY ix_centre_size_req_status (status, requested_at),
    CONSTRAINT fk_centre_size_req_centre  FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_centre_size_req_status  CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_centre_size_req_size    CHECK (requested_size > current_size),
    CONSTRAINT ck_centre_size_req_decided CHECK ((status = 'PENDING' AND decided_at IS NULL)
        OR (status <> 'PENDING' AND decided_at IS NOT NULL AND decided_by IS NOT NULL)),
    CONSTRAINT ck_centre_size_req_reject  CHECK (status <> 'REJECTED' OR decision_remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: application pipeline (T-43, T-44)
CREATE TABLE sn_group.member_loan_application (
    id                    BIGINT        NOT NULL AUTO_INCREMENT,
    application_number    VARCHAR(30)   NOT NULL,
    member_id             BIGINT        NOT NULL,
    centre_id             BIGINT        NOT NULL,
    branch_id             BIGINT        NOT NULL,             -- sn_core.branch (no cross-schema FK)
    product_id            BIGINT        NOT NULL,             -- sn_core.loan_product (no cross-schema FK)
    requested_amount      DECIMAL(15,2) NOT NULL,
    sanctioned_amount     DECIMAL(15,2) NULL,
    interest_rate         DECIMAL(9,4)  NOT NULL,
    rate_basis            VARCHAR(30)   NOT NULL,             -- MONTHLY, ANNUAL
    interest_method       VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    repayment_frequency   VARCHAR(30)   NOT NULL,             -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    rate_overridden_by    BIGINT        NULL,
    tenure_months         INT           NOT NULL,
    loan_purpose          VARCHAR(200)  NULL,
    current_stage         VARCHAR(30)   NULL,                 -- written only by the stage engine (T-47)
    stage_status          VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    status                VARCHAR(20)   NOT NULL DEFAULT 'IN_PROGRESS',
    rejection_reason      VARCHAR(500)  NULL,
    applied_on            DATE          NOT NULL,
    migrated_from         VARCHAR(50)   NULL,                 -- legacy member_loans.id
    in_progress_member_id BIGINT        GENERATED ALWAYS AS (
        CASE WHEN status IN ('IN_PROGRESS', 'APPROVED') THEN member_id ELSE NULL END
    ) STORED,
    version               BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_app_number (application_number),
    UNIQUE KEY uk_grp_app_migrated_from (migrated_from),
    UNIQUE KEY uk_grp_app_in_progress_member (in_progress_member_id),
    KEY ix_grp_app_member (member_id),
    KEY ix_grp_app_centre (centre_id),
    KEY ix_grp_app_branch_stage (branch_id, current_stage, status),
    KEY ix_grp_app_status (status),
    KEY ix_grp_app_created_by (created_by),
    CONSTRAINT fk_grp_app_member     FOREIGN KEY (member_id) REFERENCES sn_group.member (id),
    CONSTRAINT fk_grp_app_centre     FOREIGN KEY (centre_id) REFERENCES sn_group.centre (id),
    CONSTRAINT ck_grp_app_rate_basis CHECK (rate_basis IN ('MONTHLY', 'ANNUAL')),
    CONSTRAINT ck_grp_app_method     CHECK (interest_method IN ('FLAT')),
    CONSTRAINT ck_grp_app_frequency  CHECK (repayment_frequency IN ('DAILY', 'WEEKLY', 'FORTNIGHTLY', 'MONTHLY')),
    CONSTRAINT ck_grp_app_stage_stat CHECK (stage_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_grp_app_status     CHECK (status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED')),
    CONSTRAINT ck_grp_app_amounts    CHECK (requested_amount > 0 AND (sanctioned_amount IS NULL OR sanctioned_amount > 0)),
    CONSTRAINT ck_grp_app_tenure     CHECK (tenure_months >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_document (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    application_id      BIGINT       NOT NULL,
    member_file_id      BIGINT       NOT NULL,
    verification_status VARCHAR(20)  NOT NULL DEFAULT 'PENDING',  -- PENDING, OK, REJECTED
    verified_by         BIGINT       NULL,
    verified_at         DATETIME(3)  NULL,
    remarks             VARCHAR(300) NULL,
    migrated_from       VARCHAR(50)  NULL,                    -- legacy loan_documents.id
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_document_file (application_id, member_file_id),
    UNIQUE KEY uk_loan_document_migrated_from (migrated_from),
    KEY ix_loan_document_file (member_file_id),
    KEY ix_loan_document_status (application_id, verification_status),
    CONSTRAINT fk_loan_document_app      FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_loan_document_file     FOREIGN KEY (member_file_id) REFERENCES sn_group.member_file (id),
    CONSTRAINT ck_loan_document_status   CHECK (verification_status IN ('PENDING', 'OK', 'REJECTED')),
    CONSTRAINT ck_loan_document_verified CHECK (verification_status = 'PENDING'
        OR (verified_by IS NOT NULL AND verified_at IS NOT NULL)),
    CONSTRAINT ck_loan_document_remark   CHECK (verification_status <> 'REJECTED' OR remarks IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.tele_verification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    person         VARCHAR(20)  NOT NULL DEFAULT 'MEMBER',    -- MEMBER
    phone_called   CHAR(10)     NULL,                         -- NULL only on migrated rows
    attempt_no     INT          NOT NULL,
    call_date      DATE         NOT NULL,
    called_at      DATETIME(3)  NOT NULL,
    called_by      BIGINT       NOT NULL,
    result         VARCHAR(20)  NOT NULL,                     -- VERIFIED, NOT_VERIFIED, UNREACHABLE, REFUSED, CALL_BACK
    next_call_on   DATE         NULL,
    remarks        VARCHAR(500) NULL,
    migrated_from  VARCHAR(50)  NULL,                         -- legacy loan_televerification.id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_tele_attempt (application_id, person, attempt_no),
    UNIQUE KEY uk_grp_tele_migrated_from (migrated_from),
    CONSTRAINT fk_grp_tele_app     FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT ck_grp_tele_person  CHECK (person IN ('MEMBER')),
    CONSTRAINT ck_grp_tele_result  CHECK (result IN ('VERIFIED', 'NOT_VERIFIED', 'UNREACHABLE', 'REFUSED', 'CALL_BACK')),
    CONSTRAINT ck_grp_tele_attempt CHECK (attempt_no >= 1),
    CONSTRAINT ck_grp_tele_phone   CHECK (migrated_from IS NOT NULL OR phone_called IS NOT NULL),
    CONSTRAINT ck_grp_tele_next    CHECK (migrated_from IS NOT NULL
        OR result NOT IN ('UNREACHABLE', 'CALL_BACK') OR next_call_on IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.processing_fee (
    id                        BIGINT        NOT NULL AUTO_INCREMENT,
    application_id            BIGINT        NOT NULL,
    fee_percent               DECIMAL(9,4)  NOT NULL,
    fee_percent_overridden_by BIGINT        NULL,
    fee_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    gst_percent               DECIMAL(9,4)  NULL,
    gst_amount                DECIMAL(15,2) NOT NULL DEFAULT 0,
    other_fee_amount          DECIMAL(15,2) NOT NULL DEFAULT 0,
    status                    VARCHAR(20)   NOT NULL DEFAULT 'DUE',   -- DUE, PAID, WAIVED
    amount_paid               DECIMAL(15,2) NOT NULL DEFAULT 0,
    paid_on                   DATE          NULL,
    payment_mode              VARCHAR(30)   NULL,
    payment_reference         VARCHAR(80)   NULL,
    collected_by              BIGINT        NULL,
    remarks                   VARCHAR(500)  NULL,
    charge_id                 BIGINT        NULL,
    receipt_id                BIGINT        NULL,
    migrated_from             VARCHAR(50)   NULL,             -- legacy loan_processing_fee.id
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_fee_app (application_id),
    UNIQUE KEY uk_grp_fee_migrated_from (migrated_from),
    KEY ix_grp_fee_status (status, paid_on),
    KEY ix_grp_fee_charge (charge_id),
    KEY ix_grp_fee_receipt (receipt_id),
    CONSTRAINT fk_grp_fee_app     FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_fee_charge  FOREIGN KEY (charge_id)      REFERENCES sn_group.loan_charge (id),
    CONSTRAINT fk_grp_fee_receipt FOREIGN KEY (receipt_id)     REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT ck_grp_fee_status  CHECK (status IN ('DUE', 'PAID', 'WAIVED')),
    CONSTRAINT ck_grp_fee_percent CHECK (fee_percent >= 0 AND fee_percent <= 100),
    CONSTRAINT ck_grp_fee_amounts CHECK (fee_amount >= 0 AND gst_amount >= 0 AND other_fee_amount >= 0
        AND amount_paid >= 0),
    CONSTRAINT ck_grp_fee_paid    CHECK (status <> 'PAID' OR (paid_on IS NOT NULL
        AND (migrated_from IS NOT NULL OR payment_mode IS NOT NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.disbursement (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    application_id   BIGINT        NOT NULL,
    loan_id          BIGINT        NULL,
    disbursed_amount DECIMAL(15,2) NOT NULL,
    disbursed_on     DATE          NOT NULL,
    mode             VARCHAR(30)   NOT NULL,                  -- lookup_value.code of PAYMENT_MODE (no FK)
    reference        VARCHAR(80)   NULL,
    remarks          VARCHAR(500)  NULL,
    disbursed_by     BIGINT        NOT NULL,
    migrated_from    VARCHAR(50)   NULL,                      -- legacy loan_disbursement.id
    version          BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_grp_disb_app (application_id),
    UNIQUE KEY uk_grp_disb_loan (loan_id),
    UNIQUE KEY uk_grp_disb_migrated_from (migrated_from),
    KEY ix_grp_disb_date (disbursed_on),
    CONSTRAINT fk_grp_disb_app    FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id),
    CONSTRAINT fk_grp_disb_loan   FOREIGN KEY (loan_id)        REFERENCES sn_group.loan_account (id),
    CONSTRAINT ck_grp_disb_amount CHECK (disbursed_amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_business: application_file, third category
-- Disbursement proof files (owner 2026-12-23, question 5). T-34 allows GUARANTOR and SHOP only.
ALTER TABLE sn_business.application_file
    DROP CHECK ck_app_file_applies,
    DROP CHECK ck_app_file_guarantor;
ALTER TABLE sn_business.application_file
    ADD CONSTRAINT ck_app_file_applies   CHECK (applies_to IN ('GUARANTOR', 'SHOP', 'DISBURSEMENT')),
    ADD CONSTRAINT ck_app_file_guarantor CHECK ((applies_to = 'GUARANTOR' AND guarantor_id IS NOT NULL)
                                             OR (applies_to IN ('SHOP', 'DISBURSEMENT') AND guarantor_id IS NULL));

-- ===================================================================== sn_group: loan_account -> member, application
-- The two links V2 left open (V2__T-07_core_and_ledger_tables.sql:424-430). Same step as V19 (customer) and
-- V24 (loan_application) did for sn_business.loan_account.
ALTER TABLE sn_group.loan_account
    ADD CONSTRAINT fk_loan_account_borrower    FOREIGN KEY (borrower_id)    REFERENCES sn_group.member (id),
    ADD CONSTRAINT fk_loan_account_application FOREIGN KEY (application_id) REFERENCES sn_group.member_loan_application (id);
