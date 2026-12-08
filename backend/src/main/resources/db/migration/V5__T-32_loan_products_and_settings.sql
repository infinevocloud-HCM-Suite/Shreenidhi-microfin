-- backend/src/main/resources/db/migration/V5__T-32_loan_products_and_settings.sql
-- Loan products, penalty rules, document checklist, app settings, holidays, financial years, lookup lists.
-- Seeds: one default product per loan type with the legacy seed values, ranges, penalty rules, document
-- checklist, lists, financial years, settings keys and the settings permissions. created_by = 1 (system user, T-07).

CREATE TABLE sn_core.loan_product (
    id                          BIGINT        NOT NULL AUTO_INCREMENT,
    loan_type                   VARCHAR(30)   NOT NULL,                 -- BUSINESS, GROUP
    code                        VARCHAR(30)   NOT NULL,
    name                        VARCHAR(100)  NOT NULL,
    description                 VARCHAR(500)  NULL,
    interest_rate               DECIMAL(9,4)  NOT NULL,
    rate_basis                  VARCHAR(30)   NOT NULL,                 -- MONTHLY, ANNUAL
    interest_method             VARCHAR(30)   NOT NULL DEFAULT 'FLAT',  -- FLAT
    allowed_frequencies         VARCHAR(60)   NOT NULL,                 -- comma list of DAILY, WEEKLY, FORTNIGHTLY, MONTHLY
    min_amount                  DECIMAL(15,2) NOT NULL,
    max_amount                  DECIMAL(15,2) NOT NULL,
    processing_fee_percent      DECIMAL(9,4)  NOT NULL,
    fee_gst_percent             DECIMAL(9,4)  NULL,
    grace_days                  INT           NOT NULL DEFAULT 0,
    overdue_after_days          INT           NOT NULL DEFAULT 1,
    npa_after_days              INT           NOT NULL DEFAULT 90,
    backdate_limit_days         INT           NOT NULL DEFAULT 0,
    max_active_loans_per_person INT           NOT NULL DEFAULT 1,
    skip_sundays                TINYINT(1)    NOT NULL DEFAULT 0,
    skip_holidays               TINYINT(1)    NOT NULL DEFAULT 0,
    allow_rate_override         TINYINT(1)    NOT NULL DEFAULT 1,
    effective_from              DATE          NOT NULL,
    is_default                  TINYINT(1)    NOT NULL DEFAULT 0,
    default_marker              VARCHAR(30)   GENERATED ALWAYS AS (IF(is_default = 1, loan_type, NULL)) STORED,
    active                      TINYINT(1)    NOT NULL DEFAULT 1,
    version                     BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_loan_product_code (code),
    UNIQUE KEY uk_loan_product_one_default (default_marker),          -- NULLs repeat: one default per loan type
    KEY ix_loan_product_type_active (loan_type, active),
    CONSTRAINT ck_loan_product_amounts CHECK (min_amount > 0 AND max_amount >= min_amount),
    CONSTRAINT ck_loan_product_rate CHECK (interest_rate > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.loan_product_range (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    product_id     BIGINT        NOT NULL,
    min_amount     DECIMAL(15,2) NOT NULL,
    max_amount     DECIMAL(15,2) NOT NULL,
    tenures_months VARCHAR(100)  NOT NULL,                              -- ascending comma list, e.g. 12,15,18
    sort_order     INT           NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_range_min (product_id, min_amount),
    CONSTRAINT fk_product_range_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id),
    CONSTRAINT ck_product_range_amounts CHECK (max_amount >= min_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.penalty_rule (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    product_id         BIGINT        NOT NULL,
    rule_type          VARCHAR(30)   NOT NULL,                          -- MONTHLY_FLAT, PER_MISSED_INSTALMENT, PER_DAY_SLAB, NONE
    amount             DECIMAL(15,2) NOT NULL DEFAULT 0,                -- MONTHLY_FLAT / PER_MISSED_INSTALMENT
    grace_days         INT           NOT NULL DEFAULT 0,
    cap_amount         DECIMAL(15,2) NULL,
    cap_percent_of_emi DECIMAL(9,4)  NULL,
    stop_at_end_date   TINYINT(1)    NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_penalty_rule_product (product_id),
    CONSTRAINT fk_penalty_rule_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.penalty_slab (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    penalty_rule_id BIGINT        NOT NULL,
    from_day        INT           NOT NULL,
    to_day          INT           NULL,                                 -- NULL = open-ended (last slab only)
    amount_per_day  DECIMAL(15,2) NULL,
    flat_amount     DECIMAL(15,2) NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_penalty_slab_from (penalty_rule_id, from_day),
    CONSTRAINT fk_penalty_slab_rule FOREIGN KEY (penalty_rule_id) REFERENCES sn_core.penalty_rule (id),
    CONSTRAINT ck_penalty_slab_one_amount CHECK ((amount_per_day IS NULL) <> (flat_amount IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.product_document (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    product_id    BIGINT      NOT NULL,
    stage_code    VARCHAR(30) NOT NULL,                                 -- sn_core.stage.code of the product's loan type
    document_type VARCHAR(40) NOT NULL,                                 -- lookup_value.code of type FILE_TYPE
    applies_to    VARCHAR(30) NOT NULL,                                 -- APPLICANT, GUARANTOR, NOMINEE, SHOP
    mandatory     TINYINT(1)  NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_document (product_id, stage_code, document_type, applies_to),
    CONSTRAINT fk_product_document_product FOREIGN KEY (product_id) REFERENCES sn_core.loan_product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.app_setting (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    setting_key   VARCHAR(80)  NOT NULL,
    setting_value VARCHAR(500) NULL,
    value_type    VARCHAR(30)  NOT NULL,                                -- INT, DECIMAL, TEXT, BOOL, DATE
    nullable      TINYINT(1)   NOT NULL DEFAULT 0,
    description   VARCHAR(300) NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_setting_key (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.holiday (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    holiday_date DATE         NOT NULL,
    name         VARCHAR(100) NOT NULL,
    state_id     BIGINT       NULL,                                     -- NULL = all states
    state_key    BIGINT       GENERATED ALWAYS AS (IFNULL(state_id, 0)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_holiday_date_state (holiday_date, state_key),         -- a NULL state would not be unique otherwise
    KEY ix_holiday_state (state_id),
    CONSTRAINT fk_holiday_state FOREIGN KEY (state_id) REFERENCES sn_core.state (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.financial_year (
    id             BIGINT     NOT NULL AUTO_INCREMENT,
    code           CHAR(5)    NOT NULL,                                 -- 26-27
    start_date     DATE       NOT NULL,
    end_date       DATE       NOT NULL,
    current_year   TINYINT(1) NOT NULL DEFAULT 0,
    current_marker TINYINT(1) GENERATED ALWAYS AS (IF(current_year = 1, 1, NULL)) STORED,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_financial_year_code (code),
    UNIQUE KEY uk_financial_year_start (start_date),
    UNIQUE KEY uk_financial_year_current (current_marker),
    CONSTRAINT ck_financial_year_dates CHECK (end_date > start_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.lookup_type (
    id       BIGINT      NOT NULL AUTO_INCREMENT,
    code     VARCHAR(40) NOT NULL,
    name     VARCHAR(80) NOT NULL,
    editable TINYINT(1)  NOT NULL DEFAULT 1,                            -- 0: values fixed by a Java enum
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lookup_type_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.lookup_value (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    lookup_type_id BIGINT       NOT NULL,
    code           VARCHAR(40)  NOT NULL,
    label          VARCHAR(120) NOT NULL,                               -- English; other languages via i18n key lookup.<TYPE>.<CODE>
    sort_order     INT          NOT NULL DEFAULT 0,
    active         TINYINT(1)   NOT NULL DEFAULT 1,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lookup_value (lookup_type_id, code),
    CONSTRAINT fk_lookup_value_type FOREIGN KEY (lookup_type_id) REFERENCES sn_core.lookup_type (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ------------------------------------------------------------------ seeds
SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.loan_product (loan_type, code, name, interest_rate, rate_basis, interest_method,
    allowed_frequencies, min_amount, max_amount, processing_fee_percent, fee_gst_percent, grace_days,
    overdue_after_days, npa_after_days, backdate_limit_days, max_active_loans_per_person, skip_sundays,
    skip_holidays, allow_rate_override, effective_from, is_default, created_at, created_by) VALUES
 ('BUSINESS', 'BL-STD', 'Business loan (standard)', 1.5000, 'MONTHLY', 'FLAT', 'DAILY',
   1.00, 300000.00, 5.0000, NULL, 0, 1, 90, 0, 1, 0, 0, 1, '2026-04-01', 1, @now, 1),
 ('GROUP',    'GL-STD', 'Group loan (standard)',    1.5000, 'MONTHLY', 'FLAT', 'DAILY,WEEKLY,MONTHLY',
   1.00, 300000.00, 3.0000, NULL, 0, 1, 90, 0, 1, 0, 0, 1, '2026-04-01', 1, @now, 1);

INSERT INTO sn_core.loan_product_range (product_id, min_amount, max_amount, tenures_months, sort_order, created_at, created_by)
SELECT p.id, r.min_amount, r.max_amount, r.tenures, r.sort_order, @now, 1
FROM sn_core.loan_product p
JOIN (SELECT           1.00 AS min_amount, 100000.00 AS max_amount, '12' AS tenures, 1 AS sort_order
      UNION ALL SELECT 100001.00, 150000.00, '12,15', 2
      UNION ALL SELECT 150001.00, 200000.00, '12,15,18', 3
      UNION ALL SELECT 200001.00, 250000.00, '12,15,18,21', 4
      UNION ALL SELECT 250001.00, 300000.00, '12,15,18,21,24', 5) r
WHERE p.code IN ('BL-STD', 'GL-STD');

INSERT INTO sn_core.penalty_rule (product_id, rule_type, amount, grace_days, stop_at_end_date, created_at, created_by)
SELECT id, 'MONTHLY_FLAT', 500.00, 0, 0, @now, 1 FROM sn_core.loan_product WHERE code = 'BL-STD';
INSERT INTO sn_core.penalty_rule (product_id, rule_type, amount, grace_days, stop_at_end_date, created_at, created_by)
SELECT id, 'PER_DAY_SLAB', 0.00, 0, 0, @now, 1 FROM sn_core.loan_product WHERE code = 'GL-STD';
INSERT INTO sn_core.penalty_slab (penalty_rule_id, from_day, to_day, amount_per_day, flat_amount, created_at, created_by)
SELECT r.id, s.from_day, s.to_day, s.per_day, s.flat, @now, 1
FROM sn_core.penalty_rule r
JOIN sn_core.loan_product p ON p.id = r.product_id AND p.code = 'GL-STD'
JOIN (SELECT 1 AS from_day, 7 AS to_day, 5.00 AS per_day, NULL AS flat
      UNION ALL SELECT 8, 30, 10.00, NULL
      UNION ALL SELECT 31, NULL, NULL, 300.00) s;

INSERT INTO sn_core.lookup_type (code, name, editable, created_at, created_by) VALUES
 ('BUSINESS_TYPE',      'Business type',      1, @now, 1),
 ('ADDRESS_PROOF_TYPE', 'Address proof type', 1, @now, 1),
 ('RELATION',           'Relation',           1, @now, 1),
 ('OCCUPATION',         'Occupation',         1, @now, 1),
 ('PAYMENT_MODE',       'Payment mode',       0, @now, 1),
 ('FILE_TYPE',          'Document type',      0, @now, 1);

INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, created_at, created_by)
SELECT t.id, v.code, v.label, v.sort_order, @now, 1
FROM sn_core.lookup_type t JOIN (
          SELECT 'BUSINESS_TYPE' AS type_code, 'RETAIL' AS code, 'Retail' AS label, 1 AS sort_order
UNION ALL SELECT 'BUSINESS_TYPE', 'WHOLESALE', 'Wholesale', 2
UNION ALL SELECT 'BUSINESS_TYPE', 'MANUFACTURING', 'Manufacturing', 3
UNION ALL SELECT 'BUSINESS_TYPE', 'SERVICE', 'Service', 4
UNION ALL SELECT 'BUSINESS_TYPE', 'STREET_VENDOR', 'Street Vendor', 5
UNION ALL SELECT 'BUSINESS_TYPE', 'HOME_BUSINESS', 'Home Business', 6
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'GST', 'GST Certificate', 1
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'ELECTRICITY', 'Electricity Bill', 2
UNION ALL SELECT 'ADDRESS_PROOF_TYPE', 'RENT', 'Rent Agreement', 3
UNION ALL SELECT 'RELATION', 'FATHER', 'Father', 1
UNION ALL SELECT 'RELATION', 'MOTHER', 'Mother', 2
UNION ALL SELECT 'RELATION', 'BROTHER', 'Brother', 3
UNION ALL SELECT 'RELATION', 'SISTER', 'Sister', 4
UNION ALL SELECT 'RELATION', 'SPOUSE', 'Spouse', 5
UNION ALL SELECT 'RELATION', 'FRIEND', 'Friend', 6
UNION ALL SELECT 'RELATION', 'OTHER', 'Other', 7
UNION ALL SELECT 'PAYMENT_MODE', 'CASH', 'Cash', 1
UNION ALL SELECT 'PAYMENT_MODE', 'UPI', 'UPI', 2
UNION ALL SELECT 'PAYMENT_MODE', 'BANK_TRANSFER', 'Bank transfer', 3
UNION ALL SELECT 'PAYMENT_MODE', 'CHEQUE', 'Cheque', 4
UNION ALL SELECT 'FILE_TYPE', 'PHOTO', 'Photo', 1
UNION ALL SELECT 'FILE_TYPE', 'AADHAAR', 'Aadhaar', 2
UNION ALL SELECT 'FILE_TYPE', 'PAN', 'PAN', 3
UNION ALL SELECT 'FILE_TYPE', 'ADDRESS_PROOF', 'Address proof', 4
UNION ALL SELECT 'FILE_TYPE', 'SIGNATURE', 'Signature', 5
UNION ALL SELECT 'FILE_TYPE', 'BANK_STATEMENT', 'Bank statement (6 months)', 6
UNION ALL SELECT 'FILE_TYPE', 'CHEQUE', 'Signed cheque', 7
UNION ALL SELECT 'FILE_TYPE', 'SHOP_FRONT', 'Shop front photo', 8
UNION ALL SELECT 'FILE_TYPE', 'SHOP_INSIDE', 'Shop inside photo', 9
UNION ALL SELECT 'FILE_TYPE', 'OTHER', 'Other', 10
) v ON v.type_code = t.code;
-- OCCUPATION is created empty: legacy has no list (Open question 4).

INSERT INTO sn_core.product_document (product_id, stage_code, document_type, applies_to, mandatory, created_at, created_by)
SELECT p.id, d.stage_code, d.doc, d.applies_to, 1, @now, 1
FROM sn_core.loan_product p JOIN (
          SELECT 'BL-STD' AS code, 'APPLY' AS stage_code, 'PHOTO' AS doc, 'APPLICANT' AS applies_to
UNION ALL SELECT 'BL-STD', 'APPLY', 'AADHAAR', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'PAN', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'ADDRESS_PROOF', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'BANK_STATEMENT', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'CHEQUE', 'APPLICANT'
UNION ALL SELECT 'BL-STD', 'APPLY', 'AADHAAR', 'GUARANTOR'
UNION ALL SELECT 'BL-STD', 'SHOP_VERIFICATION', 'SHOP_FRONT', 'SHOP'
UNION ALL SELECT 'GL-STD', 'APPLY', 'AADHAAR', 'APPLICANT'
UNION ALL SELECT 'GL-STD', 'APPLY', 'AADHAAR', 'NOMINEE'
) d ON d.code = p.code;

INSERT INTO sn_core.financial_year (code, start_date, end_date, current_year, created_at, created_by) VALUES
 ('25-26', '2025-04-01', '2026-03-31', 0, @now, 1),
 ('26-27', '2026-04-01', '2027-03-31', 1, @now, 1);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('cash.limit_per_agent', '0.00', 'DECIMAL', 0, 'Cash an agent may hold before handover; 0 = no limit (D-11)', @now, 1),
 ('golive.business_date', NULL,   'DATE',    1, 'Business go-live date (legacy loan_settings.go_live_date)', @now, 1),
 ('golive.group_date',    NULL,   'DATE',    1, 'Group go-live date (legacy Agent Efficiency go-live date)', @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('settings.view',          'SCREEN', NULL, 'Loan Settings: view',                          'BOTH', 900, 0, @now, 1),
 ('settings.product.edit',  'API',    NULL, 'Loan Settings: add and edit products',         'BOTH', 901, 0, @now, 1),
 ('settings.app.edit',      'API',    NULL, 'Loan Settings: edit global settings',          'BOTH', 902, 0, @now, 1),
 ('settings.calendar.edit', 'API',    NULL, 'Loan Settings: holidays and financial years',  'BOTH', 903, 0, @now, 1),
 ('settings.lookup.edit',   'API',    NULL, 'Loan Settings: edit lists',                    'BOTH', 904, 0, @now, 1),
 ('settings.history.view',  'API',    NULL, 'Loan Settings: change history',                'BOTH', 905, 0, @now, 1),
 ('product.read',           'API',    NULL, 'Read offered products (application forms)',    'BOTH', 906, 0, @now, 1),
 ('lookup.read',            'API',    NULL, 'Read lists (all forms)',                       'BOTH', 907, 0, @now, 1);
UPDATE sn_core.permission c
JOIN (SELECT id FROM sn_core.permission WHERE code = 'settings.view') p
   SET c.parent_id = p.id
 WHERE c.code LIKE 'settings.%' AND c.code <> 'settings.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN (
       'settings.view', 'settings.product.edit', 'settings.app.edit', 'settings.calendar.edit',
       'settings.lookup.edit', 'settings.history.view', 'product.read', 'lookup.read'
   )
   AND NOT EXISTS (
       SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id
   );
