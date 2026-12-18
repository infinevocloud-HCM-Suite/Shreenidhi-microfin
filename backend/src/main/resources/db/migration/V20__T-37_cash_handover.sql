-- backend/src/main/resources/db/migration/V20__T-37_cash_handover.sql
-- T-37: cash handover (D-11). Handover snapshot columns, HANDOVER journal entries without a loan,
-- Cash at branch account, permissions and menu. created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== cash_handover (both schemas)
ALTER TABLE sn_business.cash_handover
    ADD COLUMN opening_balance DECIMAL(15,2) NOT NULL DEFAULT 0 AFTER handover_date,
    ADD COLUMN declared_amount DECIMAL(15,2) NULL AFTER cash_handed,
    ADD COLUMN declared_at     DATETIME(3)   NULL AFTER declared_amount,
    ADD CONSTRAINT ck_cash_handover_status  CHECK (status IN ('OPEN','CONFIRMED','SHORT')),
    ADD CONSTRAINT ck_cash_handover_amounts CHECK (cash_handed >= 0 AND shortfall >= 0
                                                   AND (declared_amount IS NULL OR declared_amount >= 0));

ALTER TABLE sn_group.cash_handover
    ADD COLUMN opening_balance DECIMAL(15,2) NOT NULL DEFAULT 0 AFTER handover_date,
    ADD COLUMN declared_amount DECIMAL(15,2) NULL AFTER cash_handed,
    ADD COLUMN declared_at     DATETIME(3)   NULL AFTER declared_amount,
    ADD CONSTRAINT ck_cash_handover_status  CHECK (status IN ('OPEN','CONFIRMED','SHORT')),
    ADD CONSTRAINT ck_cash_handover_amounts CHECK (cash_handed >= 0 AND shortfall >= 0
                                                   AND (declared_amount IS NULL OR declared_amount >= 0));

-- ===================================================================== journal_entry: HANDOVER, no loan
ALTER TABLE sn_business.journal_entry
    MODIFY COLUMN loan_id BIGINT NULL,                       -- NULL only for HANDOVER (JournalService rule)
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER'));

ALTER TABLE sn_group.journal_entry
    MODIFY COLUMN loan_id BIGINT NULL,
    DROP CHECK ck_journal_entry_type,
    ADD CONSTRAINT ck_journal_entry_type CHECK (entry_type IN
        ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF','HANDOVER'));

-- ===================================================================== chart of accounts
INSERT INTO sn_core.ledger_account (code, name, account_type, created_at, created_by)
SELECT '1030', 'Cash at branch', 'ASSET', @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.ledger_account WHERE code = '1030');

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'cash.handover.view', 'SCREEN', NULL, 'Cash handover: cash in hand, handovers and shortfalls', 'BOTH', 570, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'cash.handover.view');

SET @handover_view = (SELECT id FROM sn_core.permission WHERE code = 'cash.handover.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', @handover_view, v.label, 'BOTH', v.sort_order, v.scope_applies, @now, 1
  FROM (SELECT 'cash.handover.submit' AS code, 'Declare my cash handover for today' AS label, 571 AS sort_order, 0 AS scope_applies
        UNION ALL SELECT 'cash.handover.confirm', 'Confirm cash received from an agent (count and record)', 572, 1) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('cash.handover.view', 'cash.handover.submit', 'cash.handover.confirm')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'cash-handover', 'ITEM', g.id, 'menu.cash-handover', 'Cash handover', '/app/collection/cash-handover', 'wallet', p.id, 'BOTH', 405, 1, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'cash.handover.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'cash-handover');
