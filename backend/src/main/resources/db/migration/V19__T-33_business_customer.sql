-- T-33: business customer master, customer files, borrower FK, permissions, menu.
-- V17 is T-25 (account branches & file view); V18 is T-33 (renumbered from spec draft V19 because T-11 is not merged yet).
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== customer
CREATE TABLE sn_business.customer (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    customer_number     VARCHAR(30)   NOT NULL,                 -- <branch>/<FY>/<seq>, NumberKind.CUSTOMER
    aadhaar_number      CHAR(12)      NULL,                     -- normalised; NULL only on migrated rows
    pan_number          CHAR(10)      NULL,                     -- upper-case, unique; required by the app for new rows
    name                VARCHAR(150)  NOT NULL,
    gender              VARCHAR(10)   NULL,                     -- MALE, FEMALE, OTHER
    date_of_birth       DATE          NULL,                     -- NULL only on migrated rows
    marital_status      VARCHAR(10)   NULL,                     -- SINGLE, MARRIED, DIVORCED, WIDOWED
    phone               CHAR(10)      NULL,                     -- normalised; NULL only on migrated rows
    phone_key           CHAR(10)      GENERATED ALWAYS AS (IF(needs_review = 0, phone, NULL)) STORED,
    email               VARCHAR(254)  NULL,
    address             VARCHAR(500)  NULL,
    district            VARCHAR(100)  NULL,
    state_id            BIGINT        NULL,                     -- sn_core.state (no cross-schema FK)
    pincode             CHAR(6)       NULL,
    business_name       VARCHAR(150)  NULL,
    business_type       VARCHAR(40)   NULL,                     -- lookup_value.code of BUSINESS_TYPE (no FK)
    branch_id           BIGINT        NOT NULL,                 -- sn_core.branch (no cross-schema FK); home branch
    status              VARCHAR(12)   NOT NULL DEFAULT 'ACTIVE',
    status_reason       VARCHAR(200)  NULL,
    status_changed_at   DATETIME(3)   NULL,
    status_changed_by   BIGINT        NULL,
    needs_review        TINYINT(1)    NOT NULL DEFAULT 0,       -- migrated rows with missing or invalid identity
    migrated_from       VARCHAR(50)   NULL,                     -- legacy customer.id (T-46)
    version             BIGINT        NOT NULL DEFAULT 0,
    created_at          DATETIME(3)   NOT NULL,
    created_by          BIGINT        NOT NULL,
    updated_at          DATETIME(3)   NULL,
    updated_by          BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_number (customer_number),
    UNIQUE KEY uk_customer_aadhaar (aadhaar_number),
    UNIQUE KEY uk_customer_phone_key (phone_key),
    UNIQUE KEY uk_customer_migrated_from (migrated_from),
    UNIQUE KEY uk_customer_pan (pan_number),
    KEY ix_customer_phone (phone),
    KEY ix_customer_branch_status (branch_id, status),
    KEY ix_customer_name (name),
    KEY ix_customer_created_by (created_by),
    CONSTRAINT ck_customer_status         CHECK (status IN ('ACTIVE', 'INACTIVE', 'BLACKLISTED')),
    CONSTRAINT ck_customer_gender         CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_customer_marital_status CHECK (marital_status IS NULL OR marital_status IN ('SINGLE', 'MARRIED', 'DIVORCED', 'WIDOWED')),
    CONSTRAINT ck_customer_needs_review   CHECK (needs_review IN (0, 1)),
    CONSTRAINT ck_customer_identity       CHECK (migrated_from IS NOT NULL
                                                 OR (aadhaar_number IS NOT NULL AND phone IS NOT NULL AND date_of_birth IS NOT NULL)),
    CONSTRAINT ck_customer_status_reason  CHECK (status = 'ACTIVE' OR status_reason IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== customer_file
CREATE TABLE sn_business.customer_file (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id         BIGINT        NOT NULL,
    file_type           VARCHAR(40)   NOT NULL,                 -- lookup_value.code of FILE_TYPE (customer subset)
    storage_key         VARCHAR(255)  NOT NULL,                 -- FileStore key (CUSTOMER_DOCUMENT folder)
    file_name           VARCHAR(255)  NOT NULL,                 -- original name as uploaded
    content_type        VARCHAR(50)   NOT NULL,                 -- image/jpeg, image/png, application/pdf
    size_bytes          BIGINT        NOT NULL,                 -- stored size
    original_size_bytes BIGINT        NOT NULL,                 -- size before server compression
    sha256              CHAR(64)      NOT NULL,
    uploaded_at         DATETIME(3)   NOT NULL,
    active              TINYINT(1)    NOT NULL DEFAULT 1,
    removed_at          DATETIME(3)   NULL,
    removed_by          BIGINT        NULL,
    remove_reason       VARCHAR(200)  NULL,
    migrated_from       VARCHAR(50)   NULL,                     -- legacy loan_files.id (T-29)
    created_at          DATETIME(3)   NOT NULL,
    created_by          BIGINT        NOT NULL,
    updated_at          DATETIME(3)   NULL,
    updated_by          BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_file_storage_key (storage_key),
    UNIQUE KEY uk_customer_file_migrated_from (migrated_from),
    KEY ix_customer_file_customer (customer_id, active, file_type),
    CONSTRAINT fk_customer_file_customer FOREIGN KEY (customer_id) REFERENCES sn_business.customer (id),
    CONSTRAINT ck_customer_file_active   CHECK (active IN (0, 1)),
    CONSTRAINT ck_customer_file_removed  CHECK ((active = 1 AND removed_at IS NULL)
                                                OR (active = 0 AND removed_at IS NOT NULL AND remove_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== loan_account -> customer
ALTER TABLE sn_business.loan_account
    ADD CONSTRAINT fk_loan_account_borrower FOREIGN KEY (borrower_id) REFERENCES sn_business.customer (id);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('customer.view',   'SCREEN', NULL, 'Customers: list, profile and files',                 'BUSINESS', 300, 1, @now, 1),
 ('customer.lookup', 'API',    NULL, 'Customers: look up by Aadhaar or phone (all branches)', 'BUSINESS', 307, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'BUSINESS', v.sort_order, v.scope_applies, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'customer.create' AS code, 'Customers: add a customer' AS label, 301 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'customer.edit',          'Customers: edit contact, address, business; upload and remove files', 302, 1
        UNION ALL SELECT 'customer.edit_identity', 'Customers: change name, date of birth, Aadhaar, phone, PAN',         303, 1
        UNION ALL SELECT 'customer.status',        'Customers: set active, inactive or blacklisted',                     304, 1
        UNION ALL SELECT 'customer.view_full_id',  'Customers: see full Aadhaar and PAN',                                305, 0
       ) v
 WHERE p.code = 'customer.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('customer.view', 'customer.create', 'customer.edit', 'customer.edit_identity',
                  'customer.status', 'customer.view_full_id', 'customer.lookup')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu (top level, after home)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'customers', 'ITEM', NULL, 'menu.customers', 'Customers', '/app/business/customers',
       'people', p.id, 'BUSINESS', 300, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'customer.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'customers');
