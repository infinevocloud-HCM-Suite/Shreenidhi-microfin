-- backend/src/main/resources/db/migration/V13__T-08_receipt_outstanding_snapshots.sql
-- T-08 review fix: persist post-receipt outstanding/due snapshots on loan_receipt (insert-only, A2)
-- so reprints and idempotent replays preserve historical figures after later payments or charges.

ALTER TABLE sn_business.loan_receipt
    ADD COLUMN outstanding_after     DECIMAL(15,2) NULL AFTER migrated_from,
    ADD COLUMN instalment_due_after  DECIMAL(15,2) NULL AFTER outstanding_after,
    ADD COLUMN charges_due_after     DECIMAL(15,2) NULL AFTER instalment_due_after;

ALTER TABLE sn_group.loan_receipt
    ADD COLUMN outstanding_after     DECIMAL(15,2) NULL AFTER migrated_from,
    ADD COLUMN instalment_due_after  DECIMAL(15,2) NULL AFTER outstanding_after,
    ADD COLUMN charges_due_after     DECIMAL(15,2) NULL AFTER instalment_due_after;
