-- backend/src/main/resources/db/migration/V12__T-08_journal_and_collection_permissions.sql
-- T-08: chart of accounts, double-entry journal in both loan schemas (decision A1), loan_charge caches dropped
-- (decision A2, T-07 open question 6), collection permissions and menu items.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== sn_core: chart of accounts
CREATE TABLE sn_core.ledger_account (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    code         VARCHAR(10)  NOT NULL,
    name         VARCHAR(80)  NOT NULL,
    account_type VARCHAR(20)  NOT NULL,                        -- ASSET, LIABILITY, INCOME, EXPENSE
    active       TINYINT(1)   NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ledger_account_code (code),
    CONSTRAINT ck_ledger_account_type CHECK (account_type IN ('ASSET','LIABILITY','INCOME','EXPENSE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO sn_core.ledger_account (code, name, account_type, created_at, created_by) VALUES
 ('1010', 'Cash in hand (agents)',        'ASSET',     @now, 1),
 ('1020', 'Bank',                         'ASSET',     @now, 1),
 ('1100', 'Loan receivable',              'ASSET',     @now, 1),   -- principal + interest due, per schedule
 ('1120', 'Penalty receivable',           'ASSET',     @now, 1),
 ('1130', 'Fee receivable',               'ASSET',     @now, 1),
 ('2100', 'Unearned interest',            'LIABILITY', @now, 1),
 ('2900', 'Suspense',                     'LIABILITY', @now, 1),
 ('4010', 'Interest income',              'INCOME',    @now, 1),
 ('4020', 'Penalty income',               'INCOME',    @now, 1),
 ('4030', 'Fee income',                   'INCOME',    @now, 1),
 ('5010', 'Write-off expense',            'EXPENSE',   @now, 1);

-- ===================================================================== sn_business: journal
CREATE TABLE sn_business.journal_entry (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    entry_date           DATE         NOT NULL,                -- business date (receipt date, disbursement date)
    entry_type           VARCHAR(20)  NOT NULL,                -- RECEIPT, DISBURSEMENT, CHARGE, WAIVER, REBATE, REVERSAL, WRITE_OFF
    loan_id              BIGINT       NOT NULL,
    source_table         VARCHAR(40)  NOT NULL,                -- loan_receipt, loan_account, loan_charge
    source_id            BIGINT       NOT NULL,
    description          VARCHAR(200) NULL,
    request_id           VARCHAR(64)  NULL,
    reversal_of_entry_id BIGINT       NULL,
    posted_at            DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_journal_entry_source (source_table, source_id, entry_type),
    KEY ix_journal_entry_date (entry_date),
    KEY ix_journal_entry_loan (loan_id, entry_date),
    CONSTRAINT fk_journal_entry_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT fk_journal_entry_reversal FOREIGN KEY (reversal_of_entry_id) REFERENCES sn_business.journal_entry (id),
    CONSTRAINT ck_journal_entry_type CHECK (entry_type IN ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_business.journal_line (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    entry_id      BIGINT        NOT NULL,
    line_no       INT           NOT NULL,
    account_id    BIGINT        NOT NULL,                      -- sn_core.ledger_account (no cross-schema FK)
    direction     VARCHAR(6)    NOT NULL,                      -- DEBIT, CREDIT
    amount        DECIMAL(15,2) NOT NULL,
    agent_user_id BIGINT        NULL,                          -- CASH_IN_HAND lines: the agent holding the cash
    memo          VARCHAR(120)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_journal_line_no (entry_id, line_no),
    KEY ix_journal_line_account (account_id),
    KEY ix_journal_line_agent (agent_user_id),
    CONSTRAINT fk_journal_line_entry FOREIGN KEY (entry_id) REFERENCES sn_business.journal_entry (id),
    CONSTRAINT ck_journal_line_direction CHECK (direction IN ('DEBIT','CREDIT')),
    CONSTRAINT ck_journal_line_amount CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A2: paid_amount / status on loan_charge cannot be maintained by sn_app (no UPDATE grant); derived instead.
ALTER TABLE sn_business.loan_charge
    DROP INDEX ix_loan_charge_loan_status,
    DROP COLUMN paid_amount,
    DROP COLUMN status,
    ADD KEY ix_loan_charge_loan (loan_id);

-- ===================================================================== sn_group: journal (same shape)
CREATE TABLE sn_group.journal_entry (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    entry_date           DATE         NOT NULL,
    entry_type           VARCHAR(20)  NOT NULL,
    loan_id              BIGINT       NOT NULL,
    source_table         VARCHAR(40)  NOT NULL,
    source_id            BIGINT       NOT NULL,
    description          VARCHAR(200) NULL,
    request_id           VARCHAR(64)  NULL,
    reversal_of_entry_id BIGINT       NULL,
    posted_at            DATETIME(3)  NOT NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_journal_entry_source (source_table, source_id, entry_type),
    KEY ix_journal_entry_date (entry_date),
    KEY ix_journal_entry_loan (loan_id, entry_date),
    CONSTRAINT fk_journal_entry_loan FOREIGN KEY (loan_id) REFERENCES sn_group.loan_account (id),
    CONSTRAINT fk_journal_entry_reversal FOREIGN KEY (reversal_of_entry_id) REFERENCES sn_group.journal_entry (id),
    CONSTRAINT ck_journal_entry_type CHECK (entry_type IN ('RECEIPT','DISBURSEMENT','CHARGE','WAIVER','REBATE','REVERSAL','WRITE_OFF'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_group.journal_line (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    entry_id      BIGINT        NOT NULL,
    line_no       INT           NOT NULL,
    account_id    BIGINT        NOT NULL,
    direction     VARCHAR(6)    NOT NULL,
    amount        DECIMAL(15,2) NOT NULL,
    agent_user_id BIGINT        NULL,
    memo          VARCHAR(120)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_journal_line_no (entry_id, line_no),
    KEY ix_journal_line_account (account_id),
    KEY ix_journal_line_agent (agent_user_id),
    CONSTRAINT fk_journal_line_entry FOREIGN KEY (entry_id) REFERENCES sn_group.journal_entry (id),
    CONSTRAINT ck_journal_line_direction CHECK (direction IN ('DEBIT','CREDIT')),
    CONSTRAINT ck_journal_line_amount CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE sn_group.loan_charge
    DROP INDEX ix_loan_charge_loan_status,
    DROP COLUMN paid_amount,
    DROP COLUMN status,
    ADD KEY ix_loan_charge_loan (loan_id);

-- ===================================================================== permissions & menu
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('collection.view',   'SCREEN', NULL, 'Collection: view receipts and dues', 'BOTH', 400, 1, @now, 1),
 ('collection.record', 'SCREEN', NULL, 'Collection: record a receipt',       'BOTH', 401, 1, @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, v.kind, p.id, v.label, 'BOTH', v.sort_order, 0, @now, 1
  FROM (SELECT 'collection.emi_only'         AS code, 'BUTTON' AS kind, 'Collection: apply to EMI only (skip penalties)' AS label, 402 AS sort_order
        UNION ALL SELECT 'collection.backdate',         'API',    'Collection: back-date a receipt within the product limit', 403
        UNION ALL SELECT 'collection.record_for_other', 'API',    'Collection: record a receipt collected by another agent', 404) v
  JOIN sn_core.permission p ON p.code = 'collection.record';

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('ledger.trial_balance.view', 'SCREEN', NULL, 'Ledger: trial balance', 'BOTH', 410, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('collection.view', 'collection.record', 'collection.emi_only', 'collection.backdate',
                  'collection.record_for_other', 'ledger.trial_balance.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by) VALUES
 ('collection', 'GROUP', NULL, 'menu.collection', 'Collection', NULL, 'rupee',  NULL, 'BOTH', 400, 0, @now, 1),
 ('ledger',     'GROUP', NULL, 'menu.ledger',     'Ledger',     NULL, 'wallet', NULL, 'BOTH', 410, 0, @now, 1);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'record-receipt', 'ITEM', g.id, 'menu.record-receipt', 'Record receipt', '/app/collection/receipt', 'rupee', p.id, 'BOTH', 401, 1, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.record'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'record-receipt');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'trial-balance', 'ITEM', g.id, 'menu.trial-balance', 'Trial balance', '/app/ledger/trial-balance', 'wallet', p.id, 'BOTH', 411, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'ledger.trial_balance.view'
 WHERE g.item_key = 'ledger'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'trial-balance');
