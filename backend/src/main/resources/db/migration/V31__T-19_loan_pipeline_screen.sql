-- backend/src/main/resources/db/migration/V31__T-19_loan_pipeline_screen.sql
-- T-19: Loan Pipeline menu item under top-level navigation (BUSINESS until T-43 adds group applications).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type,
    sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'loan-pipeline', 'ITEM', NULL, 'menu.loan-pipeline', 'Loan Pipeline',
       '/app/pipeline', 'document', p.id, 'BUSINESS', 320, 1, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'pipeline.application.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'loan-pipeline');
