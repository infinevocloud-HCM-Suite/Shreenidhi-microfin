-- backend/src/main/resources/db/migration/V21__T-12_foreclosure.sql
-- T-12: foreclosure requests (maker-checker) in both loan schemas, product rebate cap, permissions and menu item.
-- Money rows (settlement receipt, REBATE charge, journal) use the existing insert-only tables.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

ALTER TABLE sn_core.loan_product
    ADD COLUMN foreclosure_rebate_cap_percent DECIMAL(5,2) NOT NULL DEFAULT 100.00 AFTER backdate_limit_days,
    ADD CONSTRAINT ck_loan_product_rebate_cap CHECK (foreclosure_rebate_cap_percent BETWEEN 0 AND 100);

CREATE TABLE sn_business.foreclosure (
    id                     BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id                BIGINT        NOT NULL,
    status                 VARCHAR(20)   NOT NULL DEFAULT 'REQUESTED', -- REQUESTED, APPROVED, SETTLED, REJECTED
    requested_on           DATE          NOT NULL,
    requested_by           BIGINT        NOT NULL,
    requested_at           DATETIME(3)   NOT NULL,
    request_remarks        VARCHAR(500)  NULL,
    quote_date             DATE          NOT NULL,                     -- date the figures below were computed for
    principal_outstanding  DECIMAL(15,2) NOT NULL,
    interest_unpaid        DECIMAL(15,2) NOT NULL,
    unearned_interest      DECIMAL(15,2) NOT NULL,
    rebate_computed        DECIMAL(15,2) NOT NULL,                     -- cap M = unearned x product cap %
    rebate_amount          DECIMAL(15,2) NOT NULL,
    penalty_outstanding    DECIMAL(15,2) NOT NULL,
    fee_outstanding        DECIMAL(15,2) NOT NULL,
    total_outstanding      DECIMAL(15,2) NOT NULL,
    settlement_amount      DECIMAL(15,2) NOT NULL,
    rebate_overridden      TINYINT(1)    NOT NULL DEFAULT 0,
    override_reason        VARCHAR(500)  NULL,
    approved_on            DATE          NULL,
    decided_by             BIGINT        NULL,
    decided_at             DATETIME(3)   NULL,
    decision_note          VARCHAR(500)  NULL,
    receipt_id             BIGINT        NULL,
    rebate_charge_id       BIGINT        NULL,
    settled_by             BIGINT        NULL,
    settled_at             DATETIME(3)   NULL,
    open_loan_id           BIGINT        GENERATED ALWAYS AS (CASE WHEN status IN ('REQUESTED','APPROVED') THEN loan_id END) STORED,
    version                BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fcl_open_loan (open_loan_id),
    UNIQUE KEY uk_fcl_receipt (receipt_id),
    KEY ix_fcl_loan (loan_id),
    KEY ix_fcl_status_requested (status, requested_at),
    CONSTRAINT fk_fcl_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_fcl_receipt FOREIGN KEY (receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_fcl_rebate_charge FOREIGN KEY (rebate_charge_id) REFERENCES sn_business.loan_charge (id),
    CONSTRAINT ck_fcl_status CHECK (status IN ('REQUESTED','APPROVED','SETTLED','REJECTED')),
    CONSTRAINT ck_fcl_amounts CHECK (rebate_amount >= 0 AND rebate_amount <= rebate_computed
                                     AND settlement_amount = total_outstanding - rebate_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.foreclosure (
    id                     BIGINT        NOT NULL AUTO_INCREMENT,
    loan_id                BIGINT        NOT NULL,
    status                 VARCHAR(20)   NOT NULL DEFAULT 'REQUESTED',
    requested_on           DATE          NOT NULL,
    requested_by           BIGINT        NOT NULL,
    requested_at           DATETIME(3)   NOT NULL,
    request_remarks        VARCHAR(500)  NULL,
    quote_date             DATE          NOT NULL,
    principal_outstanding  DECIMAL(15,2) NOT NULL,
    interest_unpaid        DECIMAL(15,2) NOT NULL,
    unearned_interest      DECIMAL(15,2) NOT NULL,
    rebate_computed        DECIMAL(15,2) NOT NULL,
    rebate_amount          DECIMAL(15,2) NOT NULL,
    penalty_outstanding    DECIMAL(15,2) NOT NULL,
    fee_outstanding        DECIMAL(15,2) NOT NULL,
    total_outstanding      DECIMAL(15,2) NOT NULL,
    settlement_amount      DECIMAL(15,2) NOT NULL,
    rebate_overridden      TINYINT(1)    NOT NULL DEFAULT 0,
    override_reason        VARCHAR(500)  NULL,
    approved_on            DATE          NULL,
    decided_by             BIGINT        NULL,
    decided_at             DATETIME(3)   NULL,
    decision_note          VARCHAR(500)  NULL,
    receipt_id             BIGINT        NULL,
    rebate_charge_id       BIGINT        NULL,
    settled_by             BIGINT        NULL,
    settled_at             DATETIME(3)   NULL,
    open_loan_id           BIGINT        GENERATED ALWAYS AS (CASE WHEN status IN ('REQUESTED','APPROVED') THEN loan_id END) STORED,
    version                BIGINT        NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fcl_open_loan (open_loan_id),
    UNIQUE KEY uk_fcl_receipt (receipt_id),
    KEY ix_fcl_loan (loan_id),
    KEY ix_fcl_status_requested (status, requested_at),
    CONSTRAINT fk_fcl_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_fcl_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_fcl_rebate_charge FOREIGN KEY (rebate_charge_id) REFERENCES sn_group.loan_charge (id),
    CONSTRAINT ck_fcl_status CHECK (status IN ('REQUESTED','APPROVED','SETTLED','REJECTED')),
    CONSTRAINT ck_fcl_amounts CHECK (rebate_amount >= 0 AND rebate_amount <= rebate_computed
                                     AND settlement_amount = total_outstanding - rebate_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'foreclosure.view', 'SCREEN', NULL, 'Foreclosures: view requests and figures', 'BOTH', 570, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'foreclosure.view');

SET @fcl_view = (SELECT id FROM sn_core.permission WHERE code = 'foreclosure.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', @fcl_view, v.label, 'BOTH', v.sort_order, 1, @now, 1
  FROM (SELECT 'foreclosure.request' AS code, 'Preview and ask for foreclosure of a loan' AS label, 571 AS sort_order
        UNION ALL SELECT 'foreclosure.approve', 'Approve or reject a foreclosure', 572
        UNION ALL SELECT 'foreclosure.rebate.override', 'Lower the foreclosure rebate (within the product cap, with a reason)', 573
        UNION ALL SELECT 'foreclosure.settle', 'Record the foreclosure settlement receipt', 574) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('foreclosure.view', 'foreclosure.request', 'foreclosure.approve',
                  'foreclosure.rebate.override', 'foreclosure.settle')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'foreclosures', 'ITEM', g.id, 'menu.foreclosures', 'Foreclosures', '/app/collection/foreclosures', 'report', p.id, 'BOTH', 405, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'foreclosure.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'foreclosures');
