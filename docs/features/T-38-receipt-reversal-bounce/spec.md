# T-38 — Receipt reversal with approval and time window; cheque bounce

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | B. Money (B7) |
| Loan type | Both (code in `ledger`; one reversal path for `sn_business` and `sn_group`) |
| Branch | `feature/T-38-receipt-reversal-bounce` (from `develop`) |
| PR | — |
| Depends on | T-08 (MERGED #50); **T-11 (IN-BUILD: must be MERGED before `/deliver`**, this spec changes its `LoanStatusService` / `LoanStatusListener` and takes Flyway V19 after its V18); T-10 (MERGED), T-32 (MERGED #29), T-36 (MERGED); decisions A1, A2, A4 (DECIDED); questions C2, C8 (answered by the owner 2026-12-17, section 15) |
| Approved by / date | Owner, 2026-12-17 (approved while T-11 is IN-BUILD, on the owner's word, as T-08 was against T-09; `/deliver` only after T-11 merges) |

## 1. Requirement

A receipt that was recorded wrongly (wrong loan, wrong amount, double entry) or a cheque that the bank returned must
be taken back out of the books. Legacy business lets any ADMIN / APPROVAL_MANAGER / AGENT flip a day's collection
from PAID to OVER_DUE (`/collections/status`): the instalment totals are edited in place, the money row gets a
negative copy with a fixed EMI amount (not the amount actually paid), the acting user comes from the request body,
nobody approves it and there is no time limit. Group has no reversal at all, and nobody can record a cheque bounce.

T-38 adds the **only way back for money in**: a **reversal request** on a receipt (by a maker), **approved by a
second person** (checker) within a **time window**, which posts a **reversing receipt**: a new insert-only
`loan_receipt` row with the negative amount, negative mirror allocations, the mirror journal entry (`REVERSAL`), and
the instalment caches and loan status put back. A **cheque bounce** is the same request with kind `CHEQUE_BOUNCE`:
allowed only on CHEQUE receipts, with its own window, and on approval it also adds a `BOUNCE` charge (amount from a
setting; 0 = no charge). The original receipt shows **REVERSED** (on screen and on a reprint, stamped "Cancelled"),
and the reversing receipt says which receipt it reverses.

Users: branch staff and agents (ask for a reversal or report a bounce), branch managers / back office (approve or
reject), auditors (see who asked, who approved, why, and the money trail).

Not in this ticket: undoing a penalty waiver (T-10 N6) or a write-off (T-11); re-allocating later receipts after an
older one is reversed (section 14, assumption 4); cheque clearance as a separate state (cheques stay POSTED on entry,
T-08 open question 3); the cash handover effect (T-37); SMS to the customer (T-48); bank-statement matching and the
`SUSPENSE` account (later).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.money.Money`); no interest is calculated here (every figure is the
negation of a stored allocation). Balances change only through the ledger: the reversal is posted by
`ReversalPostingService` in `ledger.posting` next to `PostingService`, using `JournalService` (CLAUDE.md rule 7).

**Request (maker)**
1. Action `collection.reversal.request` (scoped). The receipt must exist in the caller's workspace schema and its
   loan must be in the caller's scope for that action (`ALL` / `BRANCH` / `OWN`, as T-08 rule 9; out of scope = 404).
2. **Kind**: `CORRECTION` (any mode) or `CHEQUE_BOUNCE` (only when the receipt's `mode = CHEQUE`, else 409
   `NOT_A_CHEQUE`).
3. **Reason**: trimmed, 10–500 characters (`REVERSAL_REASON_REQUIRED`, 400). Stored on the request; copied to the
   reversing receipt's `reversal_reason` and to the audit rows.
4. **Reversible receipt**: not itself a reversal (`reverses_receipt_id` is null, else 409 `RECEIPT_IS_REVERSAL`); not
   already reversed (no other receipt names it, else 409 `RECEIPT_ALREADY_REVERSED`); no other `PENDING` request on
   it (409 `REVERSAL_ALREADY_PENDING`; unique key `uk_rrr_pending` is the second guard).
5. **Time window** (question C8): window = `receipt.reversal_window_days` for `CORRECTION` and
   `receipt.bounce_window_days` for `CHEQUE_BOUNCE` (`sn_core.app_setting`, INT ≥ 0, edited on the T-32 Loan
   Settings screen). Both are seeded **0 = no limit** (owner, 2026-12-17, question 2): approval is the control. When a
   window is > 0, `today − receipt.receipt_date > window` → 409 `REVERSAL_WINDOW_PASSED` (detail carries the window
   and the receipt date). The window is checked **at request time only**; a request raised in time can be approved
   later.
6. **Loan state**: `ACTIVE`, `OVERDUE`, `NPA` or `CLOSED`. `WRITTEN_OFF` / `FORECLOSED` → 409 `LOAN_NOT_REVERSIBLE`
   (their closing entries were computed from the balance this receipt left; undo those first, out of scope).
7. **Charges since waived**: if any allocation of the receipt went to a charge that has since been waived or
   reversed (another `loan_charge` row names it in `reverses_charge_id`) → 409 `RECEIPT_CHARGE_WAIVED`. (Reversing
   it would re-open a penalty that the waiver already took off the books; T-10 waiver amounts were the balance at
   the time.)
8. The request row is written with `status = PENDING`, `requested_by = CurrentUser.userId()`, `requested_at = now`.
   No money moves. Audit row `INSERT` on `receipt_reversal_request`.

**Decision (checker)**
9. Action `collection.reversal.approve` (scoped, same scope check on the request's loan). The checker is normally
   not the maker. **Self-approval** (owner, 2026-12-17, question 1) is allowed only when the acting user holds
   **both** `collection.reversal.request` and `collection.reversal.approve` with scope **ALL**; otherwise
   `decided_by = requested_by` → 403 `REVERSAL_SELF_APPROVAL`. A self-approval is recorded: the request's
   `decision_note` is prefixed `"SELF-APPROVED: "` and the `REVERSE` audit row's reason starts with `"SELF-APPROVED"`
   (self-approval = `decided_by = requested_by`, derivable for reports). The same rule applies to reject. Only
   `PENDING` requests can be decided (else 409 `REVERSAL_NOT_PENDING`).
10. **Reject**: note required (10–500, `DECISION_NOTE_REQUIRED`, 400) → `status = REJECTED`, `decided_by`,
    `decided_at`, `decision_note`. No money moves. Audit `UPDATE`.
11. **Approve**: note optional (≤ 500). Rules 4 (already reversed), 6 and 7 are checked **again** under the loan
    lock (the loan may have been written off meanwhile); rule 5 is not. Then the reversal is posted (rules 13–20)
    and the request becomes `APPROVED` with `reversal_receipt_id` (and `bounce_charge_id`) set, in one transaction.
12. **Cancel**: the maker (only the user in `requested_by`, with `collection.reversal.request`) may cancel their own
    `PENDING` request → `CANCELLED` (else 403 / 409 `REVERSAL_NOT_PENDING`). Audit `UPDATE`.

**Reversing receipt (posted on approval)**
13. One new `loan_receipt` row: `amount = −original.amount`; `mode` = original mode; `reference = NULL` (the
    `uk_loan_receipt_mode_reference` key stays held by the original); `emi_only` = original; `receipt_date = today`
    (IST; the reversal is booked in the current period, never back-dated into the original's); `receipt_number =
    NumberGenerator.next(RECEIPT, loanType, loan.branchId, today)` (same sequence as receipts); `request_id =
    "REV-" + <request id, zero-padded to 10>`; `collected_by` = original's `collected_by` (the agent whose cash is
    reduced); `recorded_by` = the approver; `status = POSTED`; `reverses_receipt_id` = original id;
    `reversal_reason` = `"<KIND>: <request reason>"` (≤ 500); snapshots `outstanding_after`, `instalment_due_after`,
    `charges_due_after` = dues after the reversal as of today (T-08 rule 19).
14. **Mirror allocations**: one `loan_allocation` per allocation of the original, same `installment_id` /
    `charge_id` / `kind`, `amount = −original allocation amount`. Σ mirror allocations = reversing receipt amount,
    else `IllegalStateException` (rollback). Charge balances (`amount − Σ allocations`, T-08 rule 11) and therefore
    `DuesCalculator` pick the money back up with no code change.
15. **Instalment cache** for every instalment touched: `paid_amount += mirror amount` (never below 0, else
    `IllegalStateException`); then `paid_on = NULL` unless still fully paid; status = `PAID` if `paid_amount =
    amount_due` (unchanged), else `OVERDUE` if `due_date < today` (T-11 rule 4), else `PARTLY_PAID` if `paid_amount >
    0`, else `PENDING`.
16. **Journal** (A1): one `journal_entry` with `entry_type = REVERSAL`, `entry_date = today`, `source_table =
    loan_receipt`, `source_id` = reversing receipt id, `reversal_of_entry_id` = the original's `RECEIPT` entry id,
    `request_id` = the reversing receipt's; lines = the original entry's lines in order with `direction` swapped and
    the same `account`, `amount`, `agent_user_id`, memo prefixed `"Reversal: "`. Balanced by construction; the
    T-08 balance check still runs. A CASH receipt's reversal credits `CASH_IN_HAND` for the same agent (T-37 reads
    the net).
17. **`loan_account.cached_outstanding`** = `maxCollectible` after the reversal (today).
18. **Bounce charge** (kind `CHEQUE_BOUNCE` only): when `receipt.bounce_charge` (DECIMAL setting, default `0.00`) is
    > 0, insert one `loan_charge`: `charge_type = BOUNCE`, `amount` = the setting, `charged_on = today`,
    `installment_id = NULL`, `period_key = "RCPT-" + original receipt id` (one bounce charge per receipt),
    `reason = "Cheque <reference> bounced: <request reason>"` (≤ 500), `approved_by` = approver; journal
    `entry_type = CHARGE`, `source_table = loan_charge`: Dr `PENALTY_RECEIVABLE`, Cr `PENALTY_INCOME` (T-08 posting
    table; T-08 allocates BOUNCE as kind PENALTY and T-11 writes it off against the penalty accounts). The charge is
    collected first by the next receipt (T-08 rule 14). Setting 0 → no charge row, `bounce_charge_id` stays null.
19. **Loan status** (T-11 extended): after the money rows, `ReceiptReversed` is published inside the transaction;
    `LoanStatusListener.onReceiptReversed` calls the new `LoanStatusService.applyAfterReversal`: DPD and outstanding
    as of today; a `CLOSED` loan is **reopened** to `evaluate(ACTIVE, dpd, outstanding, terms)` (so `ACTIVE`,
    `OVERDUE` or `NPA`), `closed_on = NULL`, history reason `"Reopened: receipt <original no> reversed by <reversal
    no>"`; an open loan takes the evaluator's target even when **worse** (unlike T-11 rule 9), reason `"Receipt
    <original no> reversed; DPD <n>"`. No history row when the status does not change.
20. **Audit / events** (A4): `ReceiptReversed(loanType, loanId, requestId, kind, originalReceiptId,
    originalReceiptNumber, reversalReceiptId, reversalReceiptNumber, amount, bounceChargeId ∅, bounceCharge ∅,
    requestedBy, approvedBy, reason)`. `ReversalAuditListener` writes one `audit_log` row: `table = loan_receipt`,
    `row_id` = original receipt id, `action = REVERSE`, `after` = the event, `reason` = the request reason. Request
    state changes write `INSERT` / `UPDATE` rows on `receipt_reversal_request` (before / after = the row).

**Concurrency**
21. Approve locks `loan_account` (`lockById`, PESSIMISTIC_WRITE) first, then the request row (`lockById`), then
    `NumberGenerator` (branch → number_sequence): lock order loan → request → branch → number_sequence, consistent
    with T-08 rule 27. A receipt and a reversal on the same loan run one after the other. Two approvers on the same
    request: the second finds it `APPROVED` → 409 `REVERSAL_NOT_PENDING`.

**Display**
22. A receipt is shown as `REVERSED` when another receipt names it (T-08 derivation, unchanged); the response adds
    who reversed it and why. The printed copy of a reversed receipt carries a diagonal **CANCELLED** stamp and the
    reversing receipt's number (question C8: "is the customer's receipt marked cancelled?" → yes). A reversing
    receipt prints as "Reversal of <original no>" with the negative amount.

**Re-using a reversed receipt's reference** (owner, 2026-12-17, question 3; changes T-08 `PostingService`)
23. When a new non-cash receipt's `(mode, reference)` is already held, and **every** receipt holding that reference
    or a suffixed form of it (`<ref>` or `<ref>/<n>`, same mode) has been reversed, the server stores the new
    receipt's reference as `<ref>/<n>` with the smallest free `n ≥ 2` (e.g. a bounced cheque `123456` presented
    again → `123456/2`; a UPI receipt reversed as a correction and re-entered on the right loan → `UPI99/2`). If any
    holder is not reversed → 409 `REFERENCE_ALREADY_USED` as today. If `<ref>/<n>` would exceed 50 characters → 400
    `VALIDATION_FAILED` ("reference too long to re-use"). The response and the printed receipt show the stored
    reference. An idempotent replay (T-08 rule 4) treats a stored `<ref>/<n>` as the same reference as `<ref>`.
    The reversing receipt itself always has `reference = NULL` (rule 13).

## 3. Legacy behaviour (reference)

Paths under `src/main/java/sreenidhi/microfinanceSystem/`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Reversal = status flip of one day's `payment_collection` from PAID to OVER_DUE; OVER_DUE→PAID flips back and *adds* money | `be-main/serviceimpl/collection/PaymentCollectionServiceImpl.java:1519-1612` | Changed: request → approve → reversing receipt; no "flip back" (a new receipt is recorded instead) |
| 2 | Amount reversed = the schedule's fixed daily / monthly EMI, not what was actually paid | `be-main/.../PaymentCollectionServiceImpl.java:1534-1536, 1568-1580` | No: mirror of the actual allocations (rule 14) |
| 3 | `loan_schedule.total_paid_amount` / `total_outstanding_amount` edited in place | `be-main/.../PaymentCollectionServiceImpl.java:1571-1576` | No: insert-only rows; instalment cache + `cached_outstanding` recomputed (rules 15, 17) |
| 4 | A `loan_transaction` row of type `PAYMENT_REVERSAL` with a negative amount is written | `be-main/.../PaymentCollectionServiceImpl.java:1578-1585, 1598-1606`; `enumuration/TransactionType.java:5-6` | Kept in spirit: reversing receipt with negative amount and `reverses_receipt_id` (rule 13) |
| 5 | Endpoint open to ADMIN, APPROVAL_MANAGER and AGENT; no approval, no time limit | `be-main/controller/collection/PaymentCollectionController.java:231-232` | Changed: maker action + checker action + window (rules 1, 5, 9) |
| 6 | Acting user taken from the request body (`updatedBy`) | `be-main/dto/collection/PaymentCollectionStatusUpdateDTO.java:8-9`; `PaymentCollectionServiceImpl.java:1539-1541` | No: `CurrentUser` (CLAUDE.md rule 4) |
| 7 | Penalty part of a reversed payment is not touched by the flip | `be-main/.../PaymentCollectionServiceImpl.java:1566-1588` | Changed: penalty allocations are mirrored too (rule 14) |
| 8 | Agent figures (dashboard "collected today", efficiency) subtract `PAYMENT_REVERSAL` rows from the agent the money was credited to | `be-main/serviceimpl/dashboard/AgentDashboardServiceImpl.java:47, 226-229`; `serviceimpl/efficiency/EfficiencyCalculator.java:377-382` | Kept: reversing receipt keeps the original `collected_by`; journal credits that agent's cash (rule 16) |
| 9 | Penalty catch-up nets PAYMENT_ADDED minus PAYMENT_REVERSAL | `be-main/repository/collection/LoanTransactionRepository.java:168-186` | Kept: allocations sum with sign (rule 14) |
| 10 | Group: no reversal and no cheque mode | `be-gl/.../LoanCollectionServiceImpl.java:44` (no reversal code in `be-gl/serviceimpl/groupLoans`) | Changed: same reversal for group; CHEQUE allowed since T-08 |
| 11 | No cheque bounce handling anywhere (business or group) | `be-main/enumuration/PaymentMethod.java:3-8` (CHEQUE only as a mode) | New: `CHEQUE_BOUNCE` kind + `BOUNCE` charge (rule 18) |
| 12 | Front end has no reversal screen (no caller of `/collections/status` in `fe-main/src`) | `fe-main/src` (search) | New screens (section 9) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Status flip edits totals in place | Reversing receipt + mirror allocations + REVERSAL journal entry; originals never edited | A2; H6; architecture "Corrections" |
| 2 | Any of three roles reverses alone | Maker (`collection.reversal.request`) + checker (`collection.reversal.approve`); same user only when holding both with scope ALL, recorded as SELF-APPROVED | C8; H6 "with approval"; owner 2026-12-17 Q1 |
| 3 | No time limit | No limit by default (settings seeded 0); a day limit per kind can be set in Loan Settings | C8; owner 2026-12-17 Q2 |
| 4 | Reverses a fixed EMI amount | Reverses exactly what the receipt allocated, penalty included | Money must tie to the receipt |
| 5 | Closed loan stays closed | Reversal reopens a `CLOSED` loan and can worsen status | T-11 decision 6: status follows the money |
| 6 | No cheque bounce | `CHEQUE_BOUNCE` request + optional `BOUNCE` charge from a setting | C2 |
| 7 | Customer receipt unchanged | Original shows REVERSED and prints "CANCELLED" | C8 |
| 8 | `updatedBy` from the body | `CurrentUser` | CLAUDE.md rule 4 |
| 9 | A used UPI / bank / cheque reference can never be used again (`be-main/.../PaymentCollectionServiceImpl.java:284-291`) | Re-usable once every receipt holding it is reversed; stored as `<ref>/<n>` (rule 23) | Owner 2026-12-17 Q3 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.receipt_reversal_request`, `sn_group.receipt_reversal_request` | New (mutable) | `id` PK · `loan_id` FK→loan_account I · `receipt_id` FK→loan_receipt I · `kind` (CORRECTION, CHEQUE_BOUNCE) · `status` (PENDING, APPROVED, REJECTED, CANCELLED) · `reason` · `requested_by` · `requested_at` · `decided_by` ∅ · `decided_at` ∅ · `decision_note` ∅ · `reversal_receipt_id` FK→loan_receipt ∅ · `bounce_charge_id` FK→loan_charge ∅ · `pending_receipt_id` (generated: `receipt_id` while PENDING, else NULL; **U**, not mapped in JPA) · `version` · audit columns · I(status, requested_at) |
| `sn_{business,group}.loan_receipt` | written | reversing rows (negative `amount`, `reverses_receipt_id`, `reversal_reason`); DDL unchanged (T-07 created both columns) |
| `sn_{business,group}.loan_allocation` | written | negative mirror rows; DDL unchanged (no sign CHECK exists) |
| `sn_{business,group}.loan_charge` | written | `BOUNCE` rows; DDL unchanged |
| `sn_{business,group}.journal_entry` / `journal_line` | written | `REVERSAL` and `CHARGE` entries; DDL unchanged |
| `sn_{business,group}.loan_installment`, `loan_account`, `loan_status_history` | written | caches, status, `closed_on = NULL` on reopen |
| `sn_core.app_setting` | rows | `receipt.reversal_window_days` (INT 0 = no limit), `receipt.bounce_window_days` (INT 0 = no limit), `receipt.bounce_charge` (DECIMAL 0.00) |
| `sn_core.permission`, `role_permission`, `menu_item` | rows | three permissions, ADMIN grants, one menu item |

`AppGrantsFlywayCallback`: add `receipt_reversal_request` to `MUTABLE_TABLES` for `sn_business` and `sn_group`
(the callback fails closed on an unlisted table). `DatabasePrivilegesIntegrationTest` asserts `sn_app` can
`UPDATE` it and still cannot `UPDATE` / `DELETE` `loan_receipt`.

```sql
-- backend/src/main/resources/db/migration/V20__T-38_receipt_reversal_request.sql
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
```

Action seeds: the three permissions above, ADMIN only with scope ALL (other roles are granted on the Roles screen,
T-24). `ReversalPermissions` constants carry the matching `@PermissionDef` so `PermissionCatalogueConsistencyTest`
passes. ADMIN holds both actions with scope ALL, so a single admin can self-approve (rule 9).

Data from legacy (for T-13 / T-14): legacy `loan_transaction` rows with `transaction_type = PAYMENT_REVERSAL` point
at a day row (`payment_collection_id`), not at one payment, and carry a fixed EMI amount. T-38 offers
`ReversalPostingService.replay(loanType, originalReceiptId, reversalDate, reason, migratedFrom)` (no window, no
maker-checker, `recorded_by = 1`, `request_id = "MIG-REV-<legacy id>"`, a request row written as `APPROVED` by the
system user); matching a legacy reversal to the replayed receipt it undoes is T-13's job (owner, 2026-12-17, question 5).
Reconciliation: per loan, Σ receipts incl. reversals = legacy `loan_schedule.total_paid_amount`. Group legacy has no
reversals.

## 6. Domain / DTOs

Package `com.shreenidhi.microfin.ledger.reversal` unless stated.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ReversalRequestBase` (`@MappedSuperclass`) + `BusinessReversalRequest`, `GroupReversalRequest` | `ledger.domain` / `.business` / `.group` | New | columns of section 5 except `pending_receipt_id`; `@Version version`; enums `ReversalKind {CORRECTION, CHEQUE_BOUNCE}`, `ReversalStatus {PENDING, APPROVED, REJECTED, CANCELLED}` |
| `ReversalRequestRepository<T>` + two concrete repos | `ledger.domain` | New | `lockById(id)` (PESSIMISTIC_WRITE); `Optional<T> findFirstByReceiptIdAndStatus(receiptId, PENDING)`; `Page<T> search(status ∅, branchIds ∅, requestedBy ∅, Pageable)` (JPQL join loan_account for branch) |
| `LedgerRepositorySet` / `LedgerRepositories` | `ledger` | Changed | add `reversalRequests()` |
| `LoanReceiptRepository` | `ledger.domain` | Changed | add `Optional<T> findByReversesReceiptId(Long)`; `findLatestPostedReceiptDate` excludes reversing rows (`reversesReceiptId is null`) and reversed originals (`not exists` a row naming it) — T-11 `closed_on` must not land on a reversed receipt |
| `LoanAllocationRepository` | `ledger.domain` | Changed | (existing `findByReceiptId` used for the mirror) |
| `JournalService` | `ledger.journal` | Changed | add `JournalEntryBase postReversal(LoanType, Long originalEntryId, LoanReceiptBase reversalReceipt)` (reads original lines, swaps direction) and `postBounceCharge(LoanType, LoanChargeBase)` |
| `PostingRules` | `ledger.journal` | Changed | `reversalLines(List<JournalLineBase> original)`; `bounceChargeLines(BigDecimal)` |
| `ReversalPostingService` | `ledger.posting` | New | `ReversalResult post(LoanType, LoanAccountBase lockedLoan, LoanReceiptBase original, ReversalRequestBase request, Long approverId)` (`MANDATORY` tx; rules 13–18, 20); `replay(...)` for migration. Lives beside `PostingService` so `loan_installment.paid_amount` / `cached_outstanding` stay written only from `ledger.posting` (T-08 ArchUnit rule) |
| `ReversalResult` (record) | `ledger.posting` | New | `reversalReceiptId, reversalReceiptNumber, journalEntryId, bounceChargeId ∅, bounceChargeJournalEntryId ∅, outstandingAfter` |
| `ReversalService` | `ledger.reversal` | New | `request(receiptId, RequestCommand, CurrentUser)`, `approve(requestId, note, CurrentUser)`, `reject(requestId, note, CurrentUser)`, `cancel(requestId, CurrentUser)` |
| `ReversalQueryService` | `ledger.reversal` | New | `Page<ReversalRow> list(ReversalStatus ∅, Pageable, CurrentUser)`; `ReversalDetail get(id, CurrentUser)`; `ReversalOptions optionsFor(LoanType, receipt, loan, CurrentUser)` (used by `PostingSupport.buildReceiptResponse`) |
| `ReversalSettings` | `ledger.reversal` | New | reads `AppSettings.getLong("receipt.reversal_window_days")`, `getLong("receipt.bounce_window_days")`, `getDecimal("receipt.bounce_charge")` |
| `ReceiptReversed` (record) | `ledger.posting` | New | event fields of rule 20 |
| `ReversalAuditListener` | `ledger.reversal` | New | `@EventListener` → `AuditLogService.record` (rule 20); request INSERT / UPDATE rows written by `ReversalService` directly |
| `ReversalException` | `ledger.reversal` | New | extends `RuleViolationException`: `REVERSAL_REASON_REQUIRED`, `DECISION_NOTE_REQUIRED` (400); 409s via `ConflictException`: `NOT_A_CHEQUE`, `RECEIPT_IS_REVERSAL`, `RECEIPT_ALREADY_REVERSED`, `REVERSAL_ALREADY_PENDING`, `REVERSAL_WINDOW_PASSED`, `LOAN_NOT_REVERSIBLE`, `RECEIPT_CHARGE_WAIVED`, `REVERSAL_NOT_PENDING`; 403 `REVERSAL_SELF_APPROVAL` via `ForbiddenException` |
| `ReversalPermissions` | `ledger.reversal` | New | `@PermissionDef` constants for the three codes |
| `LoanStatusService` | `ledger.status` | Changed | add `applyAfterReversal(loanType, loanId, userId, String reopenReason, String reason)` (rule 19); `changeStatus` sets `closedOn = null` when leaving `CLOSED` |
| `LoanStatusListener` | `ledger.status` | Changed | add `onReceiptReversed(ReceiptReversed)` |
| `api.ReversalRequestDto` (record) | `ledger.reversal.api` | New | `@NotNull kind, @NotBlank @Size(max=500) reason` |
| `api.DecisionDto` (record) | `ledger.reversal.api` | New | `@Size(max=500) note` |
| `api.ReversalRow` (record) | `ledger.reversal.api` | New | `id, kind, status, loanId, loanNumber, branchName, receiptId, receiptNumber, receiptDate, amount, mode, reference ∅, reason, requestedBy, requestedByName, requestedAt, decidedBy ∅, decidedByName ∅, decidedAt ∅, decisionNote ∅, reversalReceiptId ∅, reversalReceiptNumber ∅, bounceCharge ∅, canDecide (bool: caller holds approve in scope and is not the maker, or self-approval is allowed by rule 9), selfApproved (bool), canCancel (bool)` |
| `api.ReversalDetail` (record) | `ledger.reversal.api` | New | `ReversalRow` fields + `allocations[kind, instalmentSeq ∅, dueDate ∅, chargeType ∅, amount]` of the original (what will be undone) + `bounceChargeIfApproved ∅` |
| `ReceiptResponse` | `ledger.posting.api` | Changed | add `reversesReceiptId ∅, reversesReceiptNumber ∅, reversalReason ∅, reversedByReceiptId ∅, reversedByReceiptNumber ∅, reversedByReceiptDate ∅, reversedByReason ∅, reversedByUserId ∅, reversedByUserName ∅` (the reversing receipt's date, reason and approver, for rule 22), `reversal {canRequest, canReportBounce, pendingRequestId ∅, blockedReason ∅ (one of the rule 4–7 codes), windowEndsOn ∅ (correction window), bounceWindowEndsOn ∅ (bounce window)}` |
| `ReceiptSummary` | `ledger.posting.api` | Changed | add `reversal` (bool: is a reversing row), `status` derived REVERSED as in `ReceiptResponse` |
| `ReceiptQueryService` | `ledger.posting` | Changed | add `ReceiptResponse receiptByNumber(LoanType, receiptNumber, CurrentUser)` (named so because `byNumber(LoanType, loanNumber, CurrentUser)` already exists) |
| `PostingService` | `ledger.posting` | Changed | reference re-use (rule 23): before insert, `ReferenceResolver.resolve(repos, mode, ref)` returns `ref` or `ref/<n>`; `handleReplay` compares the request's reference with the stored one minus a `/<n>` suffix |
| `ReferenceResolver` | `ledger.posting` | New | loads receipts with the same mode and `reference = :ref or reference like concat(:ref, '/%')`, and which of them are reversed; all reversed → next free suffix; else `REFERENCE_ALREADY_USED` |
| `LoanReceiptRepository` | `ledger.domain` | Changed | add `List<T> findByModeAndReferenceOrSuffix(mode, ref)` (JPQL) |

`ledger` still imports nothing from `business` / `group`; user and branch names come from `StaffReadService` /
`BranchReadService` as in T-08.

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| POST | `/api/receipts/{receiptId}/reversal-requests` | `collection.reversal.request` (scoped) | `ReversalRequestDto` | 201 `ReversalRow` (`Location: /api/receipt-reversals/{id}`) | 400 `VALIDATION_FAILED`, `REVERSAL_REASON_REQUIRED`; 403; 404 receipt unknown / out of scope; 409 `NOT_A_CHEQUE`, `RECEIPT_IS_REVERSAL`, `RECEIPT_ALREADY_REVERSED`, `REVERSAL_ALREADY_PENDING`, `REVERSAL_WINDOW_PASSED` (only when a window > 0 is set), `LOAN_NOT_REVERSIBLE`, `RECEIPT_CHARGE_WAIVED` |
| GET | `/api/receipt-reversals?status=&page=&size=` | `collection.reversal.view` (scoped: ALL any; BRANCH loans of `branchIds`; OWN `requested_by` = caller) | query; `status` default `PENDING` | 200 `Page<ReversalRow>` oldest pending first (`requested_at`, `id`); other statuses newest first | 400 bad status |
| GET | `/api/receipt-reversals/{id}` | `collection.reversal.view` (scoped) | — | 200 `ReversalDetail` | 404 |
| POST | `/api/receipt-reversals/{id}/approve` | `collection.reversal.approve` (scoped) | `DecisionDto` | 200 `ReversalRow` (status APPROVED, reversal receipt filled) | 403 incl. `REVERSAL_SELF_APPROVAL` (maker without both actions at scope ALL); 404; 409 `REVERSAL_NOT_PENDING`, `RECEIPT_ALREADY_REVERSED`, `LOAN_NOT_REVERSIBLE`, `RECEIPT_CHARGE_WAIVED` |
| POST | `/api/receipt-reversals/{id}/reject` | `collection.reversal.approve` (scoped) | `DecisionDto` (note required) | 200 `ReversalRow` | 400 `DECISION_NOTE_REQUIRED`; 403 incl. `REVERSAL_SELF_APPROVAL`; 404; 409 `REVERSAL_NOT_PENDING` |
| POST | `/api/receipt-reversals/{id}/cancel` | `collection.reversal.request` (scoped) | — | 200 `ReversalRow` | 403 not the maker; 404; 409 `REVERSAL_NOT_PENDING` |
| GET | `/api/receipts/by-number?receiptNumber=` | `collection.view` (scoped) | query (numbers contain `/`, so a query parameter, as T-08 `by-number`) | 200 `ReceiptResponse` | 404 |
| GET | `/api/receipts/{id}` (T-08) | `collection.view` | — | 200 `ReceiptResponse` with the new reversal fields | as T-08 |
| POST | `/api/loans/{loanId}/receipts` (T-08) | `collection.record` | unchanged | stored `reference` may come back as `<ref>/<n>` (rule 23) | `REFERENCE_ALREADY_USED` only while a holder is not reversed |

Acting user (maker, checker, `recorded_by`), workspace (`loanType` → schema) and scope come from `CurrentUser`;
nothing in a body names a user. Errors use the T-00 problem format.

## 8. Service logic

**`ReversalService.request(receiptId, cmd, user)`**, `@Transactional`
1. `loanType = user.loanType()`; `repos = forType(loanType)`. `receipt = repos.receipts().findById` → 404.
2. `loan = repos.accounts().lockById(receipt.loanId)` (serialises with receipts and approvals on the loan).
   Scope `PostingSupport.resolveScope(user, REVERSAL_REQUEST)` + `assertLoanInScope(..., today)` → 404.
3. Validate reason (rule 3), kind (rule 2), rules 4–7 in that order (`ReversalGuards.check(receipt, loan, kind,
   today, settings, repos)`; the same pure-ish method backs `ReversalOptions.blockedReason`).
4. Insert the request (rule 8); catch `uk_rrr_pending` → 409 `REVERSAL_ALREADY_PENDING`. Audit `INSERT`.
5. Return `ReversalRow`.

**`ReversalService.approve(id, note, user)`**, `@Transactional`
1. `req = repos.reversalRequests().findById(id)` → 404; `loan = repos.accounts().lockById(req.loanId)`; then
   `req = repos.reversalRequests().lockById(id)`.
2. Scope (`REVERSAL_APPROVE`) → 404; `req.status != PENDING` → 409; `req.requestedBy == user.userId()` and not
   (`scopeOf(REQUEST) == ALL` and `scopeOf(APPROVE) == ALL`) → 403 `REVERSAL_SELF_APPROVAL`; a self-approval
   prefixes the note `"SELF-APPROVED: "` (rule 9). `reject` applies the same check.
3. `original = repos.receipts().findById(req.receiptId)`; re-check rules 4 (already reversed), 6, 7.
4. `result = reversalPostingService.post(loanType, loan, original, req, user.userId())`.
5. `req.status = APPROVED`, `decidedBy`, `decidedAt = now`, `decisionNote`, `reversalReceiptId`, `bounceChargeId`.
   Audit `UPDATE` (before / after).
6. Return `ReversalRow`.

**`ReversalPostingService.post(...)`**, `@Transactional(MANDATORY)`
1. `allocations = repos.allocations().findByReceiptId(original.id)`; `originalEntry =
   repos.journalEntries().findBySourceTableAndSourceIdAndEntryType("loan_receipt", original.id, RECEIPT)` (absent →
   `IllegalStateException`).
2. `today = AppTime.today(clock)`; `number = numberGenerator.next(RECEIPT, loanType, loan.branchId, today)`.
3. Load the touched instalments by id; apply rule 15 to them **in memory**; check Σ mirror = −amount (rule 14).
4. If `CHEQUE_BOUNCE` and `bounce_charge > 0`: insert the `BOUNCE` `loan_charge` now (rule 18) and
   `journalService.postBounceCharge(...)`, so the dues below include it.
5. `duesAfter = DuesCalculator.compute(instalmentsAfter, chargesAfter, today)` from the in-memory rows, where
   `chargesAfter` = `PostingSupport.loadOpenCharges` with the mirror amounts taken off the touched charges' `paid`
   (pure, like T-08's `projectAfter`). Reason: the receipt snapshots are NOT NULL and written once at insert.
6. Insert the reversing `loan_receipt` with the `duesAfter` snapshots (rule 13), then the mirror
   `loan_allocation` rows (rule 14), then save the instalments (rule 15).
7. `journalService.postReversal(loanType, originalEntry.id, reversalReceipt)` (rule 16).
8. Assert `duesAfter.maxCollectible == PostingSupport.computeCurrentDues(repos, loanId, today).maxCollectible`
   (flushed rows), else `IllegalStateException`.
9. `loan.cachedOutstanding = duesAfter.maxCollectible`; save.
10. Publish `ReceiptReversed` (rule 20) → `ReversalAuditListener`, `LoanStatusListener.onReceiptReversed` (rule 19),
    both synchronous in this transaction; a failure rolls the whole approval back.

**Posting table additions** (contract already in T-08 section 8)

| Entry type | Posted by | Debit | Credit |
|---|---|---|---|
| REVERSAL | T-38 `JournalService.postReversal` | each original CREDIT line's account and amount | each original DEBIT line's account and amount (incl. `CASH_IN_HAND` with the same `agent_user_id`) |
| CHARGE (bounce) | T-38 `JournalService.postBounceCharge` | `PENALTY_RECEIVABLE` = bounce charge | `PENALTY_INCOME` = bounce charge |

**`LoanStatusService.applyAfterReversal(loanType, loanId, userId, reopenReason, reason)`** (caller holds the lock)
1. `loan` (same transaction); `FORECLOSED` / `WRITTEN_OFF` → `IllegalStateException` (guarded earlier by rule 6).
2. `dues = computeCurrentDues(today)`; `dpd`; `terms`.
3. `current = loan.status == CLOSED ? ACTIVE : loan.status`; `target = evaluate(current, dpd, outstanding, terms)`.
   (Outstanding is > 0 after a reversal, so target is never CLOSED.)
4. `target == loan.status` → nothing; else `changeStatus(..., closedOn = null, userId, loan.status == CLOSED ?
   reopenReason : reason + "; DPD " + dpd, dpd)`.

**Worked example (synthetic; T-08 section 8 receipt, test U3).** T-08's 1 000.00 CASH receipt of 2026-02-20 on the
365-row business loan (penalty 50.00; row 31 PRINCIPAL 223.29; rows 32, 33 INTEREST 49.32 + PRINCIPAL 273.97; row 34
INTEREST 49.32 + PRINCIPAL 30.81). Maker requests a CORRECTION on 2026-02-21 ("Posted to the wrong loan"), checker
approves on 2026-02-22 (today; window 0 = no limit).
- Reversing receipt `B001/25-26/00002`, amount −1 000.00, `receipt_date` 2026-02-22, `collected_by` = original agent.
- 8 mirror allocations: −50.00 PENALTY; −223.29 PRINCIPAL row 31; −49.32 / −273.97 rows 32 and 33; −49.32 / −30.81
  row 34. Σ = −1 000.00.
- Row 31 paid 323.29 → 100.00, due 02-15 < today → `OVERDUE`, `paid_on` NULL. Rows 32–34 paid → 0.00, due before
  today → `OVERDUE`. Penalty charge balance back to 50.00.
- Journal `REVERSAL` (entry_date 2026-02-22, `reversal_of_entry_id` = the receipt's entry): Cr CASH_IN_HAND(agent)
  1 000.00; Dr LOAN_RECEIVABLE 950.00; Dr PENALTY_RECEIVABLE 50.00; Cr UNEARNED_INTEREST 147.96; Dr INTEREST_INCOME
  147.96. Debits 1 147.96 = credits 1 147.96. Trial balance after = trial balance before the receipt (plus nothing).
- Loan DPD as of 02-22 = 7 (row 31 due 02-15); product overdue after 1 → `OVERDUE` (was `ACTIVE`), history reason
  "Receipt B001/25-26/00001 reversed; DPD 7".
- Same receipt as a CHEQUE with `receipt.bounce_charge = 250.00` and kind CHEQUE_BOUNCE: additionally a `BOUNCE`
  charge 250.00 (`period_key RCPT-<id>`), CHARGE entry Dr PENALTY_RECEIVABLE / Cr PENALTY_INCOME 250.00;
  `charges_due_after` = 300.00.

## 9. Screens

| Item | Detail |
|---|---|
| Screens | `frontend/src/features/ledger/reversals/ReversalsPage.tsx` (`/app/collection/reversals`): receipt-number search box (opens `/app/receipts/:id` via `GET /api/receipts/by-number`), status tabs Pending · Approved · Rejected · Cancelled with counts, table (receipt no, loan no, branch, amount, mode, kind chip, reason, requested by / when, decided by / when); row actions **Approve** / **Reject** (only when `canDecide`; reject asks for a note; on the user's own request the confirm dialog says "You are approving your own request; this is recorded"), **Cancel** (only when `canCancel`); row click → detail drawer `ReversalDetailDrawer.tsx` showing the allocations that will be undone and, for a bounce, the charge that will be added. |
| | `ReceiptPage.tsx` / `ReceiptCard.tsx` (T-08, changed): REVERSED chip and "Reversed by <no> on <date>: <reason>" line; reversing receipts show "Reversal of <no>" and the negative amount; print stylesheet adds a diagonal **CANCELLED** stamp on a reversed receipt. Buttons **Request reversal** (`reversal.canRequest`) and **Report cheque bounce** (`reversal.canReportBounce`) open `ReversalRequestDialog.tsx` (kind preset, reason 10–500, shows the window end date when a window is set); when blocked, the buttons are hidden and `blockedReason` is shown as a hint; when a request is pending, a "Reversal pending approval" banner links to the reversals page. |
| Shared pieces | `reversalsApi.ts`, `useReversals.ts`, `ReversalKindChip.tsx`, `ReversalStatusChip.tsx`; i18n keys in namespace `ledger` (`reversal.*`) in every language folder; menu label `menu.receipt-reversals`. |
| Route + required action | `/app/collection/reversals`, `RequireAction('collection.reversal.view')`, `fallbackLanding: true` in `app/appRoutes.ts` |
| Menu entry | `sn_core.menu_item` `receipt-reversals` under `collection` (V20), not on the phone bar |
| Replaces legacy screens | None (legacy has no reversal screen; `/collections/status` had no caller in `fe-main`) |

## 10. Edge cases

- Reversing an older receipt when later receipts exist: only the older receipt's allocations are undone; later
  receipts keep their allocations, so the schedule can show a "hole" (an earlier row unpaid, later rows paid). DPD
  counts from the hole. The next receipt fills the oldest unpaid row first (T-08 rule 14).
- Receipt that closed the loan (T-11 auto-close): approval reopens it (`CLOSED` → evaluator result, `closed_on`
  NULL). If T-36's nightly sweep already ended the agent assignment, it stays ended (KNOWN_GAPS entry at
  docs-sync; re-assign by hand on the Agent allocation screen).
- Loan written off between request and approval: approval → 409 `LOAN_NOT_REVERSIBLE`; the request stays PENDING
  until rejected or cancelled.
- Penalty waived between request and approval: approval → 409 `RECEIPT_CHARGE_WAIVED`.
- A reversal row itself cannot be reversed (`RECEIPT_IS_REVERSAL`): to "undo a reversal", record a new receipt.
- Bounced cheque presented again: record a new CHEQUE receipt with the same number; the server stores it as
  `123456/2` (rule 23). Bounced twice and presented a third time → `123456/3`.
- Two users enter the same re-used reference at once: both resolve `/2`; the loser hits
  `uk_loan_receipt_mode_reference` → 409 `REFERENCE_ALREADY_USED` (correct: `/2` is now held by a live receipt).
- Receipt date in the previous financial year, reversal today: the reversing receipt takes today's FY number and
  journal date; the earlier period's trial balance is unchanged (no back-dating of corrections).
- Penalty job (T-10) after a reversal: rows now unpaid and past grace are charged on the next run as for any unpaid
  row (no special case).
- Migrated receipt (`migrated_from` set): reversible under the same rules (no window by default).
- Two pending requests on one receipt (double tap, two users): `uk_rrr_pending` → the second gets 409.
- Self-approver loses scope ALL on either action: their own pending request now needs another approver.
- Maker loses the action before the checker decides: the request stays valid; cancel needs the action.
- Bounce charge setting changed between request and approval: the value **at approval** is charged (the detail
  drawer shows the current value).
- `receipt.bounce_charge` = 0: bounce reverses the receipt only; `bounce_charge_id` NULL.
- Group loan: same flow in `sn_group`; group CHEQUE receipts exist since T-08.
- Receipt with `handover_id` set (after T-37): allowed; T-37 decides how a reversal after handover is settled
  (KNOWN_GAPS note). _(T-37: `handover_id` is never set; the reversal credits the agent's cash in hand, see T-37 spec rule 1 and I22)_

## 11. Tests

**Backend unit** (`backend/src/test/java/com/shreenidhi/microfin/ledger/reversal/`, `.../ledger/posting/`,
`.../ledger/journal/`)
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ReversalGuardsTest.window` | window 0 → receipt 400 days old ok; correction window 7: 7 days ok, 8 days → `REVERSAL_WINDOW_PASSED`; bounce window 30: 30 ok / 31 refused |
| U2 | `ReversalGuardsTest.state` | reversal row → `RECEIPT_IS_REVERSAL`; reversed → `RECEIPT_ALREADY_REVERSED`; UPI + bounce → `NOT_A_CHEQUE`; WRITTEN_OFF / FORECLOSED → `LOAN_NOT_REVERSIBLE`; CLOSED → ok; allocation to a waived charge → `RECEIPT_CHARGE_WAIVED` |
| U3 | `ReversalPostingServiceTest.workedExample` | section 8 example → receipt −1 000.00, 8 mirror allocations, rows 31–34 OVERDUE with paid 100 / 0 / 0 / 0, `paid_on` NULL, snapshots, event fields |
| U4 | `ReversalPostingServiceTest.instalmentStatus` | partly paid before receipt, due in future → `PARTLY_PAID`; paid 0 and future → `PENDING`; row fully paid by an earlier receipt and topped by none → untouched |
| U5 | `ReversalPostingServiceTest.bounceCharge` | setting 250 → BOUNCE row, period `RCPT-<id>`, CHARGE entry; setting 0 → no row |
| U6 | `PostingRulesTest.reversalLines` | U13 receipt lines of T-08 → mirror with swapped directions, same agent on CASH line, Σ Dr = Σ Cr |
| U7 | `ReversalServiceTest.makerChecker` | approve own request with approve BRANCH → `REVERSAL_SELF_APPROVAL`; with request ALL + approve ALL → approved, note `SELF-APPROVED: …`, audit reason starts `SELF-APPROVED`; approve non-pending → `REVERSAL_NOT_PENDING`; reject without note → `DECISION_NOTE_REQUIRED`; cancel by another user → Forbidden |
| U8 | `ReversalServiceTest.reason` | reason 9 chars → `REVERSAL_REASON_REQUIRED`; 501 → 400 |
| U9 | `LoanStatusServiceTest.applyAfterReversal` | CLOSED + DPD 0 → ACTIVE, `closed_on` NULL, reopen reason; ACTIVE + DPD 7 (overdue after 1) → OVERDUE; NPA stays NPA; ACTIVE DPD 0 → no history row |
| U11 | `ReferenceResolverTest` | ref free → `ref`; held by a reversed receipt → `ref/2`; `ref` and `ref/2` both reversed → `ref/3`; held by a live receipt → `REFERENCE_ALREADY_USED`; 49-char ref → `VALIDATION_FAILED`; replay with `ref` matches stored `ref/2` |
| U10 | `ArchitectureTest` (extend) | `..ledger.reversal..` depends on no `..business..` / `..group..`; `setPaidAmount` / `setCachedOutstanding` still only from `..ledger.posting..`; `ReversalRequestBase.setStatus` only from `..ledger.reversal..` |

**Backend integration (Testcontainers)** `ledger/reversal/ReversalControllerIT`, `ReversalConcurrencyIT`; fixture
as T-08 I1 (business 365-row loan, group 52-row loan, disbursement posted), fixed clock moved per test.
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `POST /api/receipts/{id}/reversal-requests` CORRECTION | maker with `collection.reversal.request` BRANCH | 201 PENDING; audit `INSERT`; no money rows |
| I2 | `POST /api/receipt-reversals/{id}/approve` | checker with `collection.reversal.approve` | 200 APPROVED; reversing receipt + 8 allocations; REVERSAL entry with `reversal_of_entry_id`; instalments as U3; `cached_outstanding` restored; audit `REVERSE` on the original; `GET /api/receipts/{original}` → status REVERSED, `reversedByReceiptNumber` |
| I3 | trial balance after I2 | `ledger.trial_balance.view` | identical to the trial balance before the receipt; `CASH_IN_HAND` for the agent nets to 0 |
| I4 | approve by the maker | holds both actions, approve scope BRANCH | 403 `REVERSAL_SELF_APPROVAL`; same with both at ALL (ADMIN) → 200, `selfApproved = true` |
| I5 | request with each action missing | user without `collection.reversal.request` / approve / view | 403 on request, approve, reject, list |
| I6 | request on a loan of another branch | maker BRANCH | 404 |
| I7 | request 400 days after the receipt | maker | 201 (window 0); after the settings window is set to 7, a request 8 days after → 409 `REVERSAL_WINDOW_PASSED` |
| I8 | second request while one is pending | another maker | 409 `REVERSAL_ALREADY_PENDING` |
| I9 | CHEQUE receipt, bounce, `receipt.bounce_charge` = 250 | maker + checker | BOUNCE charge 250.00 open; dues `chargesDue` = 300.00 (50 penalty + 250); next receipt of 300 allocates both as PENALTY |
| I10 | receipt that closed the loan (T-11 listener), then reversed | maker + checker | loan back to ACTIVE/OVERDUE, `closed_on` NULL, history row "Reopened: …" |
| I11 | write off the loan (T-11) after the request, then approve | checker | 409 `LOAN_NOT_REVERSIBLE`; request still PENDING |
| I12 | reject with note; cancel by maker | checker / maker | statuses REJECTED / CANCELLED; no money rows; audit `UPDATE` |
| I13 | `ReversalConcurrencyIT`: 2 checkers approve the same request; 1 receipt posted and 1 reversal approved on the same loan in parallel | — | exactly one reversing receipt; the other approver 409; no deadlock; dues consistent |
| I14 | `GET /api/receipt-reversals?status=PENDING` | view BRANCH / OWN | only own-branch rows / only own requests; `canDecide` false on own requests |
| I15 | `GET /api/receipts/by-number?receiptNumber=B001/25-26/00001` | `collection.view` | 200; unknown → 404 |
| I16 | group loan: CHEQUE receipt, bounce approved | group maker + checker | rows in `sn_group`; business tables unchanged |
| I17 | V20 seeds + grants | — | 3 permissions (kind, parent, scope_applies), ADMIN holds all three, menu item, 3 settings; `sn_app` can UPDATE `receipt_reversal_request`, still cannot UPDATE/DELETE `loan_receipt` |
| I18 | `findLatestPostedReceiptDate` after a reversal | — | ignores the reversal row and the reversed original |
| I19 | CHEQUE `123456` bounced (approved), then `POST /api/loans/{id}/receipts` CHEQUE `123456` | `collection.record` | 201, stored reference `123456/2`; same `requestId` again → 200 replay; another receipt `123456` while `/2` is live → 409 `REFERENCE_ALREADY_USED` |

**Playwright (`frontend/e2e/T-38-receipt-reversal.spec.ts`)** (API mocked with `page.route`, session seeded in
`sn.session` as T-08 / T-11 do)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | holds `collection.view`, `collection.reversal.request` | open `/app/receipts/7` (CASH, in window) | "Request reversal" visible, "Report cheque bounce" hidden |
| P2 | same, CHEQUE receipt | open receipt | both buttons visible |
| P3 | same | Request reversal → reason 5 chars → submit | client message, no POST; 12 chars → one POST with `kind=CORRECTION`; "Reversal pending approval" banner |
| P4 | same, `blockedReason = REVERSAL_WINDOW_PASSED` | open receipt | buttons hidden; hint with window end |
| P11 | `collection.record` | record CHEQUE `123456`, server answers 201 with reference `123456/2` | receipt card shows `123456/2` |
| P5 | holds `collection.reversal.view` + approve | open `/app/collection/reversals` | pending table, counts on tabs; Approve on a row → POST approve → row leaves Pending, toast with reversal receipt number |
| P6 | same | Reject without note | client message; with note → POST reject |
| P7 | approver viewing own request (`canDecide=false`, `canCancel=true`) | open page | no Approve/Reject, Cancel visible; with `canDecide=true` on own request, Approve shows the self-approval warning before POST |
| P8 | `collection.view` | open a reversed receipt and click Print | REVERSED chip; "Reversed by …" line; print view has CANCELLED stamp |
| P9 | without `collection.reversal.view` | open `/app/collection/reversals` | redirected to `/unauthorized`; menu item absent |
| P10 | reversals page receipt search | type `B001/25-26/00001` → Open | `GET /api/receipts/by-number?receiptNumber=B001%2F25-26%2F00001`; navigates to the receipt page |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Owner, two local users: post a synthetic cheque receipt, report bounce, approve as the second user, print both receipts | Original prints CANCELLED; reversing receipt prints "Reversal of …"; trial balance balanced; dues show the bounce charge |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo):
```sql
DROP TABLE IF EXISTS sn_business.receipt_reversal_request, sn_group.receipt_reversal_request;
DELETE FROM sn_core.app_setting WHERE setting_key IN ('receipt.reversal_window_days','receipt.bounce_window_days','receipt.bounce_charge');
DELETE rs FROM sn_core.role_phone_bar rs JOIN sn_core.menu_item m ON m.id = rs.menu_item_id WHERE m.item_key = 'receipt-reversals';
DELETE FROM sn_core.menu_item WHERE item_key = 'receipt-reversals';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('collection.reversal.view','collection.reversal.request','collection.reversal.approve');
DELETE FROM sn_core.permission WHERE code IN ('collection.reversal.request','collection.reversal.approve');
DELETE FROM sn_core.permission WHERE code = 'collection.reversal.view';
DELETE FROM sn_core.flyway_schema_history WHERE version = '19';
```
Data impact: reversing receipts, mirror allocations, journal entries and BOUNCE charges are insert-only and stay
(A2); they remain correct without the request table (the original's REVERSED status is derived from
`reverses_receipt_id`). Once a real reversal is approved, do **not** drop the request table (it is the approval
evidence): fix forward.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (`receipt_reversal_request`; reversing `loan_receipt` rows; 3 settings; permissions 560–562; `sn_app` grants)  - [ ] `docs/base/api.md` (7 endpoints, `ReceiptResponse` fields)  - [ ] `docs/base/screens.md` (Receipt reversals; receipt page changes)
- [ ] `docs/architecture.md` (posting table: REVERSAL and bounce CHARGE built; "Corrections" row → Built)  - [ ] `docs/KNOWN_GAPS.md` (20 closed: cheques stay POSTED, bounce = reversal + charge; new: reopened loan's ended agent assignment; reversal after cash handover → T-37; reference re-use `<ref>/<n>` noted against T-08 rule 3)
- [ ] `docs/base/open-questions.md`: C2 (bounce) and C8 closed; H6 built
- [ ] `docs/features/T-11-loan-status-write-off/spec.md`: note that T-38 reopens CLOSED loans after a reversal (rule 3 "final" now has one exception)

## 14. Assumptions

1. **Flyway V19**, after T-11's V18 (T-11 is IN-BUILD; it must merge first because this spec changes its
   `LoanStatusService` / `LoanStatusListener`). If another ticket takes V19 first, renumber at build. _(Built as **V20**: T-33 took V19, merged first in PR #68.)_
2. **Maker-checker** is what "with approval" means (H6, C8): two actions; the same person may do both only with
   scope ALL on both, and it is recorded (owner, 2026-12-17, question 1).
3. **Reversal is booked today** (receipt date and journal date = approval date), never back-dated into the
   original's period; the original's own date and FY stay as printed.
4. **Mirror, not re-allocate.** Only the reversed receipt's allocations are undone; later receipts are not
   re-split. This keeps every printed receipt true to what it said on the day.
5. **Window counted from `receipt_date`** (the date printed on the receipt), checked at request time only; seeded
   0 = no limit (owner, 2026-12-17, question 2).
6. **Bounce charge is one global setting** (`receipt.bounce_charge`, default 0) booked to the penalty accounts, as
   T-08 (allocation kind PENALTY) and T-11 (write-off) already treat `BOUNCE`. No GST on it (T-35 decides GST on
   fees).
7. **Cheques still post on entry** (T-08 open question 3 answer); no `PENDING_CLEARANCE` state.
8. **Reversing a CLOSED loan's receipt reopens it**; `FORECLOSED` and `WRITTEN_OFF` cannot be reversed here.
9. **Settings are edited on the T-32 Loan Settings screen** (generic `app_setting` list; `settings.app.edit`); no
   new settings UI.
10. **ADMIN seeded only**; branch roles are granted on the Roles screen (T-24).
11. **Reversal of a receipt whose charge was waived is refused** rather than re-opening the waived charge.
12. **Reference re-use applies to every non-cash mode**, not only cheques (rule 23): a UPI receipt reversed as a
    correction can be re-entered with the same UPI reference.

## 15. Open questions

All six answered by the owner on 2026-12-17 (recorded for the build):
1. Self-approval: allowed when the user holds both actions with scope ALL; recorded as SELF-APPROVED (rule 9).
2. Windows: no limit by default (both settings seeded 0); a day limit can be set later (rule 5).
3. Re-presented cheque / re-entered reference: the system adds the suffix `<ref>/<n>` when every holder is reversed
   (rule 23).
4. Bounce charge: one global setting (default 0), penalty accounts (rule 18).
5. Legacy `PAYMENT_REVERSAL` rows: decided in T-13; T-38 ships `ReversalPostingService.replay` (section 5).
6. Notifications: not now; status is on the reversals and receipt pages (T-48 later).
