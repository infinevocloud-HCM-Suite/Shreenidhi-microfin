-- backend/src/main/resources/db/migration/V2__T-07_core_and_ledger_tables.sql
-- T-07: identity, masters, stages, logs, number sequences in sn_core; the ledger in sn_business and sn_group.
-- Every statement names its schema. Who-did-it columns on every table (AuditedEntity); no FK on them.

-- ===================================================================== sn_core: identity
CREATE TABLE sn_core.user_login (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    username            VARCHAR(60)   NOT NULL,
    email               VARCHAR(120)  NULL,
    phone               VARCHAR(10)   NULL,
    password_hash       VARCHAR(100)  NOT NULL,
    must_reset_password TINYINT(1)    NOT NULL DEFAULT 1,
    failed_attempts     INT           NOT NULL DEFAULT 0,
    locked_until        DATETIME(3)   NULL,
    last_login_at       DATETIME(3)   NULL,
    active              TINYINT(1)    NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_login_username (username),
    UNIQUE KEY uk_user_login_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.users (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    login_id          BIGINT       NOT NULL,
    first_name        VARCHAR(60)  NOT NULL,
    last_name         VARCHAR(60)  NULL,
    employee_code     VARCHAR(20)  NULL,
    designation       VARCHAR(60)  NULL,
    default_workspace VARCHAR(30)  NULL,                      -- BUSINESS, GROUP
    active            TINYINT(1)   NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_login (login_id),
    UNIQUE KEY uk_users_employee_code (employee_code),
    CONSTRAINT fk_users_login FOREIGN KEY (login_id) REFERENCES sn_core.user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.roles (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    code        VARCHAR(40)  NOT NULL,
    name        VARCHAR(80)  NOT NULL,
    description VARCHAR(255) NULL,
    loan_type   VARCHAR(30)  NOT NULL,                        -- BUSINESS, GROUP, BOTH
    system_role TINYINT(1)   NOT NULL DEFAULT 0,
    active      TINYINT(1)   NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_roles_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.permission (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    code          VARCHAR(80)  NOT NULL,                      -- e.g. collection.record
    kind          VARCHAR(30)  NOT NULL,                      -- MENU, SCREEN, BUTTON, API
    parent_id     BIGINT       NULL,
    label         VARCHAR(120) NOT NULL,
    loan_type     VARCHAR(30)  NOT NULL,                      -- BUSINESS, GROUP, BOTH
    sort_order    INT          NOT NULL DEFAULT 0,
    scope_applies TINYINT(1)   NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_permission_code (code),
    KEY ix_permission_parent (parent_id),
    CONSTRAINT fk_permission_parent FOREIGN KEY (parent_id) REFERENCES sn_core.permission (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.role_permission (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    role_id       BIGINT      NOT NULL,
    permission_id BIGINT      NOT NULL,
    scope         VARCHAR(30) NOT NULL DEFAULT 'ALL',        -- OWN, BRANCH, ALL
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_permission (role_id, permission_id),
    KEY ix_role_permission_permission (permission_id),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES sn_core.roles (id),
    CONSTRAINT fk_role_permission_permission FOREIGN KEY (permission_id) REFERENCES sn_core.permission (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.user_role (
    id      BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_role (user_id, role_id),
    KEY ix_user_role_role (role_id),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES sn_core.users (id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (role_id) REFERENCES sn_core.roles (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_core: masters
CREATE TABLE sn_core.state (
    id     BIGINT      NOT NULL AUTO_INCREMENT,
    code   VARCHAR(10) NOT NULL,
    name   VARCHAR(80) NOT NULL,
    active TINYINT(1)  NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_state_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.region (
    id       BIGINT      NOT NULL AUTO_INCREMENT,
    state_id BIGINT      NOT NULL,
    code     VARCHAR(10) NOT NULL,
    name     VARCHAR(80) NOT NULL,
    active   TINYINT(1)  NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_region_code (code),
    KEY ix_region_state (state_id),
    CONSTRAINT fk_region_state FOREIGN KEY (state_id) REFERENCES sn_core.state (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.branch (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    region_id      BIGINT       NOT NULL,
    code           VARCHAR(10)  NOT NULL,                     -- used in readable numbers: B001/25-26/00042
    name           VARCHAR(80)  NOT NULL,
    address        VARCHAR(255) NULL,
    phone          VARCHAR(10)  NULL,
    loan_type      VARCHAR(30)  NOT NULL,                     -- BUSINESS, GROUP, BOTH
    receipt_prefix VARCHAR(10)  NULL,
    active         TINYINT(1)   NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_branch_code (code),
    KEY ix_branch_region (region_id),
    CONSTRAINT fk_branch_region FOREIGN KEY (region_id) REFERENCES sn_core.region (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.user_branch (
    id             BIGINT     NOT NULL AUTO_INCREMENT,
    user_id        BIGINT     NOT NULL,
    branch_id      BIGINT     NOT NULL,
    primary_branch TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_branch (user_id, branch_id),
    KEY ix_user_branch_branch (branch_id),
    CONSTRAINT fk_user_branch_user FOREIGN KEY (user_id) REFERENCES sn_core.users (id),
    CONSTRAINT fk_user_branch_branch FOREIGN KEY (branch_id) REFERENCES sn_core.branch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.refresh_token (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    login_id   BIGINT       NOT NULL,
    token_hash VARCHAR(128) NOT NULL,
    device     VARCHAR(120) NULL,
    issued_at  DATETIME(3)  NOT NULL,
    expires_at DATETIME(3)  NOT NULL,
    revoked_at DATETIME(3)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_token_hash (token_hash),
    KEY ix_refresh_token_login (login_id),
    KEY ix_refresh_token_expires (expires_at),
    CONSTRAINT fk_refresh_token_login FOREIGN KEY (login_id) REFERENCES sn_core.user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.login_audit (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    login_id       BIGINT       NULL,                         -- no FK: rows outlive users
    username_tried VARCHAR(60)  NOT NULL,
    event          VARCHAR(30)  NOT NULL,                     -- LOGIN_OK, LOGIN_FAIL, LOGOUT, LOCKED, PASSWORD_RESET
    ip             VARCHAR(45)  NULL,
    at             DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_login_audit_at (at),
    KEY ix_login_audit_login (login_id, at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_core: numbers, stages, logs
CREATE TABLE sn_core.number_sequence (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    kind       VARCHAR(30) NOT NULL,                          -- LOAN, RECEIPT, APPLICATION, CUSTOMER, MEMBER, CENTRE
    loan_type  VARCHAR(30) NOT NULL,                          -- BUSINESS, GROUP
    branch_id  BIGINT      NOT NULL,
    fy_code    CHAR(5)     NOT NULL,                          -- 25-26 (April to March)
    next_value BIGINT      NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_number_sequence (kind, loan_type, branch_id, fy_code),
    CONSTRAINT fk_number_sequence_branch FOREIGN KEY (branch_id) REFERENCES sn_core.branch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.stage (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    loan_type       VARCHAR(30) NOT NULL,                     -- BUSINESS, GROUP
    code            VARCHAR(30) NOT NULL,                     -- APPLY, DOCUMENTS, TELE_VERIFICATION, FEE, SHOP_VERIFICATION, DISBURSEMENT
    name            VARCHAR(80) NOT NULL,
    sort_order      INT         NOT NULL,
    permission_code VARCHAR(80) NULL,                         -- filled by T-47 once the catalogue (T-03) exists
    active          TINYINT(1)  NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stage_type_code (loan_type, code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.audit_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    at          DATETIME(3)  NOT NULL,
    user_id     BIGINT       NOT NULL,                        -- users.id; system user 1 for jobs
    schema_name VARCHAR(20)  NOT NULL,                        -- sn_core, sn_business, sn_group
    table_name  VARCHAR(64)  NOT NULL,
    row_id      BIGINT       NOT NULL,
    action      VARCHAR(30)  NOT NULL,                        -- INSERT, UPDATE, DELETE, POST, REVERSE, STAGE, STATUS, LOGIN, LOGOUT, FILE_VIEW, SETTING, PERMISSION
    before_json JSON         NULL,
    after_json  JSON         NULL,
    reason      VARCHAR(500) NULL,
    request_id  VARCHAR(64)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_audit_log_at (at),
    KEY ix_audit_log_row (schema_name, table_name, row_id),
    KEY ix_audit_log_user (user_id, at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.notification_outbox (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    channel       VARCHAR(30)   NOT NULL,                     -- EMAIL, SMS, WHATSAPP
    to_address    VARCHAR(255)  NOT NULL,
    template_code VARCHAR(60)   NOT NULL,
    payload_json  JSON          NOT NULL,
    status        VARCHAR(30)   NOT NULL DEFAULT 'PENDING',   -- PENDING, SENT, FAILED
    attempts      INT           NOT NULL DEFAULT 0,
    last_error    VARCHAR(1000) NULL,
    send_after    DATETIME(3)   NOT NULL,
    sent_at       DATETIME(3)   NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_outbox_due (status, send_after)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== seeds
INSERT INTO sn_core.user_login (id, username, password_hash, must_reset_password, active, created_at, created_by)
VALUES (1, 'system', '!', 0, 0, NOW(3), 1);
INSERT INTO sn_core.users (id, login_id, first_name, active, created_at, created_by)
VALUES (1, 1, 'System', 0, NOW(3), 1);

INSERT INTO sn_core.stage (loan_type, code, name, sort_order, created_at, created_by) VALUES
 ('BUSINESS','APPLY','Application',10,NOW(3),1),
 ('BUSINESS','DOCUMENTS','Document verification',20,NOW(3),1),
 ('BUSINESS','TELE_VERIFICATION','Tele-verification',30,NOW(3),1),
 ('BUSINESS','FEE','Processing fee',40,NOW(3),1),
 ('BUSINESS','SHOP_VERIFICATION','Shop verification',50,NOW(3),1),
 ('BUSINESS','DISBURSEMENT','Disbursement',60,NOW(3),1),
 ('GROUP','APPLY','Application',10,NOW(3),1),
 ('GROUP','DOCUMENTS','Document verification',20,NOW(3),1),
 ('GROUP','TELE_VERIFICATION','Tele-verification',30,NOW(3),1),
 ('GROUP','FEE','Processing fee',40,NOW(3),1),
 ('GROUP','DISBURSEMENT','Disbursement',60,NOW(3),1);

-- ===================================================================== sn_business: the ledger
CREATE TABLE sn_business.loan_account (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    application_id      BIGINT        NOT NULL,               -- FK added by T-34 (loan_application)
    loan_number         VARCHAR(30)   NOT NULL,               -- B001/25-26/00042, display only
    borrower_id         BIGINT        NOT NULL,               -- customer.id; FK added by T-33
    branch_id           BIGINT        NOT NULL,               -- sn_core.branch (no cross-schema FK)
    product_id          BIGINT        NOT NULL,               -- sn_core.loan_product (T-32)
    principal           DECIMAL(15,2) NOT NULL DEFAULT 0,
    interest_rate       DECIMAL(9,4)  NOT NULL,
    rate_basis          VARCHAR(30)   NOT NULL,               -- MONTHLY, ANNUAL
    interest_method     VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    tenure_months       INT           NOT NULL,
    repayment_frequency VARCHAR(30)   NOT NULL,               -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    total_interest      DECIMAL(15,2) NOT NULL DEFAULT 0,
    total_receivable    DECIMAL(15,2) NOT NULL DEFAULT 0,
    instalment_amount   DECIMAL(15,2) NOT NULL DEFAULT 0,
    instalment_count    INT           NOT NULL,
    disbursed_on        DATE          NOT NULL,
    start_date          DATE          NOT NULL,
    end_date            DATE          NOT NULL,
    penalty_start_date  DATE          NULL,                   -- migrated loans
    status              VARCHAR(30)   NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF
    status_changed_at   DATETIME(3)   NOT NULL,
    closed_on           DATE          NULL,
    parent_loan_id      BIGINT        NULL,
    migrated_from       VARCHAR(50)   NULL,                   -- legacy loan_applications.id
    cached_outstanding  DECIMAL(15,2) NULL,                   -- written only by the posting service; lists only
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_account_application (application_id),
    UNIQUE KEY uk_loan_account_number (loan_number),
    KEY ix_loan_account_borrower (borrower_id),
    KEY ix_loan_account_branch_status (branch_id, status),
    KEY ix_loan_account_status (status),
    KEY ix_loan_account_migrated (migrated_from),
    CONSTRAINT fk_loan_account_parent FOREIGN KEY (parent_loan_id) REFERENCES sn_business.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_installment (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id       BIGINT        NOT NULL,
    seq_no        INT           NOT NULL,
    due_date      DATE          NOT NULL,
    principal_due DECIMAL(15,2) NOT NULL DEFAULT 0,
    interest_due  DECIMAL(15,2) NOT NULL DEFAULT 0,
    amount_due    DECIMAL(15,2) NOT NULL DEFAULT 0,           -- principal + interest; last row carries rounding
    paid_amount   DECIMAL(15,2) NOT NULL DEFAULT 0,           -- cache of allocations; posting service only
    status        VARCHAR(30)   NOT NULL DEFAULT 'PENDING',   -- PENDING, PARTLY_PAID, PAID, OVERDUE
    paid_on       DATE          NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_installment_seq (loan_id, seq_no),
    KEY ix_loan_installment_due (due_date, status),
    KEY ix_loan_installment_loan_status (loan_id, status),
    CONSTRAINT fk_loan_installment_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_charge (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id            BIGINT        NOT NULL,
    charge_type        VARCHAR(30)   NOT NULL,                -- PROCESSING_FEE, OTHER_FEE, PENALTY, WAIVER, REBATE, WRITE_OFF, BOUNCE
    installment_id     BIGINT        NULL,
    period_key         VARCHAR(20)   NULL,                    -- e.g. 2026-01 or a due date; penalty idempotency
    amount             DECIMAL(15,2) NOT NULL DEFAULT 0,      -- negative for WAIVER, REBATE
    paid_amount        DECIMAL(15,2) NOT NULL DEFAULT 0,
    status             VARCHAR(30)   NOT NULL DEFAULT 'OPEN', -- OPEN, PARTLY_PAID, PAID, WAIVED, REVERSED
    reason             VARCHAR(500)  NULL,
    approved_by        BIGINT        NULL,
    charged_on         DATE          NOT NULL,
    reverses_charge_id BIGINT        NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_charge_period (loan_id, charge_type, period_key, installment_id),
    KEY ix_loan_charge_loan_status (loan_id, status),
    KEY ix_loan_charge_installment (installment_id),
    CONSTRAINT fk_loan_charge_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_loan_charge_installment FOREIGN KEY (installment_id) REFERENCES sn_business.loan_installment (id),
    CONSTRAINT fk_loan_charge_reverses FOREIGN KEY (reverses_charge_id) REFERENCES sn_business.loan_charge (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.cash_handover (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    agent_user_id  BIGINT        NOT NULL,                    -- sn_core.users
    branch_id      BIGINT        NOT NULL,                    -- sn_core.branch
    handover_date  DATE          NOT NULL,
    cash_collected DECIMAL(15,2) NOT NULL DEFAULT 0,          -- sum of CASH receipts of the day
    cash_handed    DECIMAL(15,2) NOT NULL DEFAULT 0,
    shortfall      DECIMAL(15,2) NOT NULL DEFAULT 0,
    received_by    BIGINT        NULL,
    received_at    DATETIME(3)   NULL,
    status         VARCHAR(30)   NOT NULL DEFAULT 'OPEN',     -- OPEN, CONFIRMED, SHORT
    remarks        VARCHAR(500)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cash_handover_agent_date (agent_user_id, handover_date),
    KEY ix_cash_handover_branch_date (branch_id, handover_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_receipt (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id             BIGINT        NOT NULL,
    receipt_number      VARCHAR(30)   NOT NULL,               -- B001/25-26/00917, display only
    request_id          VARCHAR(64)   NOT NULL,               -- idempotency key from the screen
    receipt_date        DATE          NOT NULL,
    amount              DECIMAL(15,2) NOT NULL,
    mode                VARCHAR(30)   NOT NULL,               -- CASH, UPI, BANK_TRANSFER, CHEQUE
    reference           VARCHAR(50)   NULL,                   -- required for non-cash (service rule, T-08)
    emi_only            TINYINT(1)    NOT NULL DEFAULT 0,
    collected_by        BIGINT        NOT NULL,               -- agent users.id
    recorded_by         BIGINT        NOT NULL,               -- logged-in users.id
    recorded_at         DATETIME(3)   NOT NULL,
    status              VARCHAR(30)   NOT NULL DEFAULT 'POSTED', -- POSTED, PENDING_CLEARANCE, REVERSED
    reverses_receipt_id BIGINT        NULL,
    reversal_reason     VARCHAR(500)  NULL,
    handover_id         BIGINT        NULL,
    latitude            DECIMAL(9,6)  NULL,
    longitude           DECIMAL(9,6)  NULL,
    migrated_from       VARCHAR(50)   NULL,                   -- legacy loan_transaction.id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_receipt_number (receipt_number),
    UNIQUE KEY uk_loan_receipt_request (request_id),
    UNIQUE KEY uk_loan_receipt_mode_reference (mode, reference),
    KEY ix_loan_receipt_loan_date (loan_id, receipt_date),
    KEY ix_loan_receipt_date (receipt_date),
    KEY ix_loan_receipt_collector_date (collected_by, receipt_date),
    KEY ix_loan_receipt_handover (handover_id),
    CONSTRAINT fk_loan_receipt_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_loan_receipt_reverses FOREIGN KEY (reverses_receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_loan_receipt_handover FOREIGN KEY (handover_id) REFERENCES sn_business.cash_handover (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_allocation (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    receipt_id     BIGINT        NOT NULL,
    installment_id BIGINT        NULL,
    charge_id      BIGINT        NULL,
    amount         DECIMAL(15,2) NOT NULL,
    kind           VARCHAR(30)   NOT NULL,                    -- PENALTY, INTEREST, PRINCIPAL, FEE, ADVANCE
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_loan_allocation_receipt (receipt_id),
    KEY ix_loan_allocation_installment (installment_id),
    KEY ix_loan_allocation_charge (charge_id),
    CONSTRAINT fk_loan_allocation_receipt FOREIGN KEY (receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_loan_allocation_installment FOREIGN KEY (installment_id) REFERENCES sn_business.loan_installment (id),
    CONSTRAINT fk_loan_allocation_charge FOREIGN KEY (charge_id) REFERENCES sn_business.loan_charge (id),
    CONSTRAINT ck_loan_allocation_target CHECK ((installment_id IS NULL) <> (charge_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.loan_status_history (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id     BIGINT       NOT NULL,
    from_status VARCHAR(30)  NULL,
    to_status   VARCHAR(30)  NOT NULL,
    changed_at  DATETIME(3)  NOT NULL,
    changed_by  BIGINT       NOT NULL,
    reason      VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_loan_status_history_loan (loan_id, changed_at),
    CONSTRAINT fk_loan_status_history_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== sn_group: the ledger (same shape)
-- Identical to the seven sn_business tables above with `sn_business.` replaced by `sn_group.`;
-- borrower_id = member.id (FK added by T-41), application_id = member_loan_application.id (FK added by T-42),
-- migrated_from = legacy member_loans.member_loan_id / loan_collection_receipt.receipt_id.
CREATE TABLE sn_group.loan_account (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    application_id      BIGINT        NOT NULL,               -- FK added by T-42 (member_loan_application)
    loan_number         VARCHAR(30)   NOT NULL,               -- G001/25-26/00042, display only
    borrower_id         BIGINT        NOT NULL,               -- member.id; FK added by T-41
    branch_id           BIGINT        NOT NULL,               -- sn_core.branch (no cross-schema FK)
    product_id          BIGINT        NOT NULL,               -- sn_core.loan_product (T-32)
    principal           DECIMAL(15,2) NOT NULL DEFAULT 0,
    interest_rate       DECIMAL(9,4)  NOT NULL,
    rate_basis          VARCHAR(30)   NOT NULL,               -- MONTHLY, ANNUAL
    interest_method     VARCHAR(30)   NOT NULL DEFAULT 'FLAT',
    tenure_months       INT           NOT NULL,
    repayment_frequency VARCHAR(30)   NOT NULL,               -- DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    total_interest      DECIMAL(15,2) NOT NULL DEFAULT 0,
    total_receivable    DECIMAL(15,2) NOT NULL DEFAULT 0,
    instalment_amount   DECIMAL(15,2) NOT NULL DEFAULT 0,
    instalment_count    INT           NOT NULL,
    disbursed_on        DATE          NOT NULL,
    start_date          DATE          NOT NULL,
    end_date            DATE          NOT NULL,
    penalty_start_date  DATE          NULL,                   -- migrated loans
    status              VARCHAR(30)   NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF
    status_changed_at   DATETIME(3)   NOT NULL,
    closed_on           DATE          NULL,
    parent_loan_id      BIGINT        NULL,
    migrated_from       VARCHAR(50)   NULL,                   -- legacy member_loans.member_loan_id
    cached_outstanding  DECIMAL(15,2) NULL,                   -- written only by the posting service; lists only
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_account_application (application_id),
    UNIQUE KEY uk_loan_account_number (loan_number),
    KEY ix_loan_account_borrower (borrower_id),
    KEY ix_loan_account_branch_status (branch_id, status),
    KEY ix_loan_account_status (status),
    KEY ix_loan_account_migrated (migrated_from),
    CONSTRAINT fk_loan_account_parent FOREIGN KEY (parent_loan_id) REFERENCES sn_group.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_installment (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id       BIGINT        NOT NULL,
    seq_no        INT           NOT NULL,
    due_date      DATE          NOT NULL,
    principal_due DECIMAL(15,2) NOT NULL DEFAULT 0,
    interest_due  DECIMAL(15,2) NOT NULL DEFAULT 0,
    amount_due    DECIMAL(15,2) NOT NULL DEFAULT 0,           -- principal + interest; last row carries rounding
    paid_amount   DECIMAL(15,2) NOT NULL DEFAULT 0,           -- cache of allocations; posting service only
    status        VARCHAR(30)   NOT NULL DEFAULT 'PENDING',   -- PENDING, PARTLY_PAID, PAID, OVERDUE
    paid_on       DATE          NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_installment_seq (loan_id, seq_no),
    KEY ix_loan_installment_due (due_date, status),
    KEY ix_loan_installment_loan_status (loan_id, status),
    CONSTRAINT fk_loan_installment_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_charge (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id            BIGINT        NOT NULL,
    charge_type        VARCHAR(30)   NOT NULL,                -- PROCESSING_FEE, OTHER_FEE, PENALTY, WAIVER, REBATE, WRITE_OFF, BOUNCE
    installment_id     BIGINT        NULL,
    period_key         VARCHAR(20)   NULL,                    -- e.g. 2026-01 or a due date; penalty idempotency
    amount             DECIMAL(15,2) NOT NULL DEFAULT 0,      -- negative for WAIVER, REBATE
    paid_amount        DECIMAL(15,2) NOT NULL DEFAULT 0,
    status             VARCHAR(30)   NOT NULL DEFAULT 'OPEN', -- OPEN, PARTLY_PAID, PAID, WAIVED, REVERSED
    reason             VARCHAR(500)  NULL,
    approved_by        BIGINT        NULL,
    charged_on         DATE          NOT NULL,
    reverses_charge_id BIGINT        NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_charge_period (loan_id, charge_type, period_key, installment_id),
    KEY ix_loan_charge_loan_status (loan_id, status),
    KEY ix_loan_charge_installment (installment_id),
    CONSTRAINT fk_loan_charge_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_loan_charge_installment FOREIGN KEY (installment_id) REFERENCES sn_group.loan_installment (id),
    CONSTRAINT fk_loan_charge_reverses FOREIGN KEY (reverses_charge_id) REFERENCES sn_group.loan_charge (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.cash_handover (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    agent_user_id  BIGINT        NOT NULL,                    -- sn_core.users
    branch_id      BIGINT        NOT NULL,                    -- sn_core.branch
    handover_date  DATE          NOT NULL,
    cash_collected DECIMAL(15,2) NOT NULL DEFAULT 0,          -- sum of CASH receipts of the day
    cash_handed    DECIMAL(15,2) NOT NULL DEFAULT 0,
    shortfall      DECIMAL(15,2) NOT NULL DEFAULT 0,
    received_by    BIGINT        NULL,
    received_at    DATETIME(3)   NULL,
    status         VARCHAR(30)   NOT NULL DEFAULT 'OPEN',     -- OPEN, CONFIRMED, SHORT
    remarks        VARCHAR(500)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cash_handover_agent_date (agent_user_id, handover_date),
    KEY ix_cash_handover_branch_date (branch_id, handover_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_receipt (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id             BIGINT        NOT NULL,
    receipt_number      VARCHAR(30)   NOT NULL,               -- G001/25-26/00917, display only
    request_id          VARCHAR(64)   NOT NULL,               -- idempotency key from the screen
    receipt_date        DATE          NOT NULL,
    amount              DECIMAL(15,2) NOT NULL,
    mode                VARCHAR(30)   NOT NULL,               -- CASH, UPI, BANK_TRANSFER, CHEQUE
    reference           VARCHAR(50)   NULL,                   -- required for non-cash (service rule, T-08)
    emi_only            TINYINT(1)    NOT NULL DEFAULT 0,
    collected_by        BIGINT        NOT NULL,               -- agent users.id
    recorded_by         BIGINT        NOT NULL,               -- logged-in users.id
    recorded_at         DATETIME(3)   NOT NULL,
    status              VARCHAR(30)   NOT NULL DEFAULT 'POSTED', -- POSTED, PENDING_CLEARANCE, REVERSED
    reverses_receipt_id BIGINT        NULL,
    reversal_reason     VARCHAR(500)  NULL,
    handover_id         BIGINT        NULL,
    latitude            DECIMAL(9,6)  NULL,
    longitude           DECIMAL(9,6)  NULL,
    migrated_from       VARCHAR(50)   NULL,                   -- legacy loan_collection_receipt.receipt_id
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_receipt_number (receipt_number),
    UNIQUE KEY uk_loan_receipt_request (request_id),
    UNIQUE KEY uk_loan_receipt_mode_reference (mode, reference),
    KEY ix_loan_receipt_loan_date (loan_id, receipt_date),
    KEY ix_loan_receipt_date (receipt_date),
    KEY ix_loan_receipt_collector_date (collected_by, receipt_date),
    KEY ix_loan_receipt_handover (handover_id),
    CONSTRAINT fk_loan_receipt_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_loan_receipt_reverses FOREIGN KEY (reverses_receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_loan_receipt_handover FOREIGN KEY (handover_id) REFERENCES sn_group.cash_handover (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_allocation (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    receipt_id     BIGINT        NOT NULL,
    installment_id BIGINT        NULL,
    charge_id      BIGINT        NULL,
    amount         DECIMAL(15,2) NOT NULL,
    kind           VARCHAR(30)   NOT NULL,                    -- PENALTY, INTEREST, PRINCIPAL, FEE, ADVANCE
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_loan_allocation_receipt (receipt_id),
    KEY ix_loan_allocation_installment (installment_id),
    KEY ix_loan_allocation_charge (charge_id),
    CONSTRAINT fk_loan_allocation_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_loan_allocation_installment FOREIGN KEY (installment_id) REFERENCES sn_group.loan_installment (id),
    CONSTRAINT fk_loan_allocation_charge FOREIGN KEY (charge_id) REFERENCES sn_group.loan_charge (id),
    CONSTRAINT ck_loan_allocation_target CHECK ((installment_id IS NULL) <> (charge_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.loan_status_history (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id     BIGINT       NOT NULL,
    from_status VARCHAR(30)  NULL,
    to_status   VARCHAR(30)  NOT NULL,
    changed_at  DATETIME(3)  NOT NULL,
    changed_by  BIGINT       NOT NULL,
    reason      VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    KEY ix_loan_status_history_loan (loan_id, changed_at),
    CONSTRAINT fk_loan_status_history_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
