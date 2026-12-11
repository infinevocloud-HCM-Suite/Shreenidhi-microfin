-- T-09: EMI quote screen permission and the rate-override permission used by the quote (T-34 / T-41 reuse it).
-- V10..V12 are reserved by the approved T-06, T-23, T-25 specs. created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('loan.quote',         'SCREEN', NULL, 'EMI Calculator: quote instalments before applying',      'BOTH', 300, 0, @now, 1),
 ('loan.rate.override', 'API',    NULL, 'Quote or apply with a rate other than the product rate', 'BOTH', 301, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('loan.quote', 'loan.rate.override')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'emi-calculator', 'ITEM', NULL, 'menu.emi-calculator', 'EMI Calculator', '/app/tools/emi-calculator', 'calculate', p.id, 'BOTH', 300, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'loan.quote'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'emi-calculator');
