-- backend/src/main/resources/db/migration/V23__T-21_loan_accounts_statement.sql
-- T-21: Loan Accounts list and statement permissions, ADMIN grants, menu item, and date-range indexes.
-- Note: spec.md drafted this as V24 assuming T-34 (V23) merged first; V23 is the next free version on develop.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'loan.account.view', 'SCREEN', NULL, 'Loan Accounts: list loans and view loan statement', 'BOTH', 530, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'loan.account.view');

SET @loan_account_view = (SELECT id FROM sn_core.permission WHERE code = 'loan.account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'loan.account.export', 'BUTTON', @loan_account_view, 'Loan Accounts: export list and loan statement (Excel / PDF)', 'BOTH', 531, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'loan.account.export');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('loan.account.view', 'loan.account.export')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'loan-accounts', 'ITEM', NULL, 'menu.loan-accounts', 'Loan Accounts', '/app/loans', 'document', p.id, 'BOTH', 350, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'loan.account.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'loan-accounts');

CREATE INDEX ix_loan_account_branch_disbursed ON sn_business.loan_account (branch_id, disbursed_on);
CREATE INDEX ix_loan_account_branch_closed    ON sn_business.loan_account (branch_id, closed_on);

CREATE INDEX ix_loan_account_branch_disbursed ON sn_group.loan_account (branch_id, disbursed_on);
CREATE INDEX ix_loan_account_branch_closed    ON sn_group.loan_account (branch_id, closed_on);
