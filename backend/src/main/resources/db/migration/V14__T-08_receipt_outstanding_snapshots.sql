-- backend/src/main/resources/db/migration/V14__T-08_receipt_outstanding_snapshots.sql
-- T-08 review fix: persist post-receipt outstanding/due snapshots on loan_receipt (insert-only, A2)
-- so reprints and idempotent replays preserve historical figures after later payments or charges.
-- NOT NULL: every receipt is inserted by PostingService, which sets all three (owner, 2026-12-14).

ALTER TABLE sn_business.loan_receipt
    ADD COLUMN outstanding_after     DECIMAL(15,2) NOT NULL AFTER migrated_from,
    ADD COLUMN instalment_due_after  DECIMAL(15,2) NOT NULL AFTER outstanding_after,
    ADD COLUMN charges_due_after     DECIMAL(15,2) NOT NULL AFTER instalment_due_after;

ALTER TABLE sn_group.loan_receipt
    ADD COLUMN outstanding_after     DECIMAL(15,2) NOT NULL AFTER migrated_from,
    ADD COLUMN instalment_due_after  DECIMAL(15,2) NOT NULL AFTER outstanding_after,
    ADD COLUMN charges_due_after     DECIMAL(15,2) NOT NULL AFTER instalment_due_after;
