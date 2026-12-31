-- backend/src/main/resources/db/migration/V40__T-43_group_application_pipeline.sql
-- T-43: widen the Loan Pipeline menu item from BUSINESS to BOTH so GROUP workspace users see it (planned in T-19).
-- Tables sn_group.member_loan_application, loan_document, tele_verification already exist from V26 (T-54).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

UPDATE sn_core.menu_item
   SET loan_type  = 'BOTH',
       updated_at = @now,
       updated_by = 1
 WHERE item_key = 'loan-pipeline'
   AND loan_type <> 'BOTH';
