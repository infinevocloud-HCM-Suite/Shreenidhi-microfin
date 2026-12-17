-- backend/src/main/resources/db/migration/V19__T-38_receipt_reversal_request.sql
-- T-38: receipt reversal requests (maker-checker), reversal / bounce settings, permissions and menu item.
-- Money rows (reversing receipt, allocations, journal, BOUNCE charge) use existing insert-only tables.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

CREATE TABLE sn_business.receipt_reversal_request (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id             BIGINT       NOT NULL,
    receipt_id          BIGINT       NOT NULL,
    kind                VARCHAR(20)  NOT NULL,                 -- CORRECTION, CHEQUE_BOUNCE
    status              VARCHAR(20)  NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED, CANCELLED
    reason              VARCHAR(500) NOT NULL,
    requested_by        BIGINT       NOT NULL,
    requested_at        DATETIME(3)  NOT NULL,
    decided_by          BIGINT       NULL,
    decided_at          DATETIME(3)  NULL,
    decision_note       VARCHAR(500) NULL,
    reversal_receipt_id BIGINT       NULL,
    bounce_charge_id    BIGINT       NULL,
    pending_receipt_id  BIGINT       GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN receipt_id END) STORED,
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rrr_pending (pending_receipt_id),
    KEY ix_rrr_status_requested (status, requested_at),
    KEY ix_rrr_receipt (receipt_id),
    KEY ix_rrr_loan (loan_id),
    CONSTRAINT fk_rrr_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_rrr_receipt FOREIGN KEY (receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_rrr_reversal_receipt FOREIGN KEY (reversal_receipt_id) REFERENCES sn_business.loan_receipt (id),
    CONSTRAINT fk_rrr_bounce_charge FOREIGN KEY (bounce_charge_id) REFERENCES sn_business.loan_charge (id),
    CONSTRAINT ck_rrr_kind CHECK (kind IN ('CORRECTION','CHEQUE_BOUNCE')),
    CONSTRAINT ck_rrr_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.receipt_reversal_request (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id             BIGINT       NOT NULL,
    receipt_id          BIGINT       NOT NULL,
    kind                VARCHAR(20)  NOT NULL,
    status              VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    reason              VARCHAR(500) NOT NULL,
    requested_by        BIGINT       NOT NULL,
    requested_at        DATETIME(3)  NOT NULL,
    decided_by          BIGINT       NULL,
    decided_at          DATETIME(3)  NULL,
    decision_note       VARCHAR(500) NULL,
    reversal_receipt_id BIGINT       NULL,
    bounce_charge_id    BIGINT       NULL,
    pending_receipt_id  BIGINT       GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN receipt_id END) STORED,
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rrr_pending (pending_receipt_id),
    KEY ix_rrr_status_requested (status, requested_at),
    KEY ix_rrr_receipt (receipt_id),
    KEY ix_rrr_loan (loan_id),
    CONSTRAINT fk_rrr_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_rrr_receipt FOREIGN KEY (receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_rrr_reversal_receipt FOREIGN KEY (reversal_receipt_id) REFERENCES sn_group.loan_receipt (id),
    CONSTRAINT fk_rrr_bounce_charge FOREIGN KEY (bounce_charge_id) REFERENCES sn_group.loan_charge (id),
    CONSTRAINT ck_rrr_kind CHECK (kind IN ('CORRECTION','CHEQUE_BOUNCE')),
    CONSTRAINT ck_rrr_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT v.k, v.val, v.t, 0, v.d, @now, 1
  FROM (SELECT 'receipt.reversal_window_days' AS k, '0' AS val, 'INT' AS t,
               'Days after the receipt date within which a receipt correction may be requested; 0 = no limit (C8)' AS d
        UNION ALL SELECT 'receipt.bounce_window_days', '0', 'INT',
               'Days after the receipt date within which a cheque bounce may be reported; 0 = no limit'
        UNION ALL SELECT 'receipt.bounce_charge', '0.00', 'DECIMAL',
               'Charge added to the loan when a cheque bounces; 0 = no charge') v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting s WHERE s.setting_key = v.k);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'collection.reversal.view', 'SCREEN', NULL, 'Receipt reversals: view requests', 'BOTH', 560, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'collection.reversal.view');

SET @rev_view = (SELECT id FROM sn_core.permission WHERE code = 'collection.reversal.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', @rev_view, v.label, 'BOTH', v.sort_order, 1, @now, 1
  FROM (SELECT 'collection.reversal.request' AS code, 'Ask to reverse a receipt or report a cheque bounce' AS label, 561 AS sort_order
        UNION ALL SELECT 'collection.reversal.approve', 'Approve or reject a receipt reversal', 562) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('collection.reversal.view', 'collection.reversal.request', 'collection.reversal.approve')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'receipt-reversals', 'ITEM', g.id, 'menu.receipt-reversals', 'Receipt reversals', '/app/collection/reversals', 'report', p.id, 'BOTH', 404, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.reversal.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'receipt-reversals');
