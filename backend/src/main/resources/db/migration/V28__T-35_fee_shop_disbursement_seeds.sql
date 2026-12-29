-- T-35: seeds for processing fee waive permission, GST payable ledger account, and disbursement proof file type.
-- Tables (sn_business.processing_fee, shop_verification, disbursement) were created in V26__T-54.
SET @now = NOW(3);

INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, active, created_at, created_by)
SELECT t.id, 'DISBURSEMENT_PROOF', 'Disbursement proof', 11, 1, @now, 1
FROM sn_core.lookup_type t
WHERE t.code = 'FILE_TYPE'
  AND NOT EXISTS (
      SELECT 1 FROM sn_core.lookup_value lv
      WHERE lv.lookup_type_id = t.id AND lv.code = 'DISBURSEMENT_PROOF'
  );

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'pipeline.fee.waive', 'API', NULL, 'Waive processing fee', 'BOTH', 645, 1, @now, 1
WHERE NOT EXISTS (
    SELECT 1 FROM sn_core.permission p WHERE p.code = 'pipeline.fee.waive'
);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'loan.override_terms', 'API', NULL, 'Override fee percent or disbursed amount', 'BOTH', 302, 0, @now, 1
WHERE NOT EXISTS (
    SELECT 1 FROM sn_core.permission p WHERE p.code = 'loan.override_terms'
);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
FROM sn_core.roles r
JOIN sn_core.permission p ON p.code IN ('pipeline.fee.waive', 'loan.override_terms')
WHERE r.code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM sn_core.role_permission rp WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

INSERT INTO sn_core.ledger_account (code, name, account_type, created_at, created_by)
SELECT '2200', 'GST payable', 'LIABILITY', @now, 1
WHERE NOT EXISTS (
    SELECT 1 FROM sn_core.ledger_account la WHERE la.code = '2200'
);
