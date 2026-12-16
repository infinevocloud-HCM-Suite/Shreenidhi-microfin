# T-10 — Penalty job from the product rule; waive with a per-role limit

| Field | Value |
|---|---|
| Status | MERGED (2026-12-15, PR #56) |
| Phase | B. Money (B3) |
| Loan type | Both (code in `ledger.penalty`; one job over `sn_business` and `sn_group`) |
| Branch | `feature/T-10-penalty-job-waive` (from `develop`) |
| PR | [#56](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/56) |
| Depends on | T-08 (APPROVED 2026-12-11, owner's word; must be MERGED before `/deliver`), T-32 (MERGED #29), T-07 (MERGED #24), T-03 (MERGED #26), T-24 (MERGED #37); decisions 1, D-04, A1, A2, A4 (all DECIDED) |
| Developer | Sarthak (review fixes by owner) |
| Approved by / date | Owner, 2026-12-11 |

## 1. Requirement

When a borrower pays late, the company charges a penalty. Today the business app charges one flat amount per
loan per calendar month from the settings row, by a monthly job that re-reads "grace days as in force" from a
history table; the group branch has a different rule hard-coded in Java (₹5 a day for days 1–7, ₹10 a day for
days 8–30, flat ₹300 after that), re-written on the same row every night and charged **again** the night after a
penalty is paid or waived. Neither job can be trusted to run exactly once, both ignore migrated loans' go-live
date, and a waiver is a status flip with no money trail.

T-10 builds **one nightly penalty job** that reads the rule from the loan's **product** (T-32: type, amount,
slabs, grace days, cap, stop-at-end-date), evaluates every open loan in both schemas, and writes **one
`loan_charge` row of type `PENALTY` per instalment per period** with a matching journal entry (T-08 posting
table, row "CHARGE (penalty)"). It runs once per date through `JobRunner` and catches up by itself after a missed
night. The same ticket adds the **waiver**: a staff member holding `penalty.waive` waives the open balance of one
penalty with a reason, within the **amount limit set on their role**; the waiver is a negative `WAIVER` charge
row that names the penalty (never a status change), with its own journal entry and audit row. A **penalty list
per loan** (All / Unpaid / Partly paid / Paid / Waived, counts, unpaid total, waive button) ships as a page and as
a panel that T-20's Collection screen embeds.

Users: the system (nightly job); branch managers and admins (penalty list, waive); agents (penalty list,
read-only); every later money ticket (one `PenaltyService`).

Not in this ticket: OVERDUE / NPA / auto-close status job (T-11), reversing a receipt or a waiver (T-38), the
Collection screen that embeds the panel (T-20), migration of legacy penalty rows (T-13 / T-14), group screens for
members (T-40), SMS on penalty (T-48).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.money.Money`). Day counts are calendar days between two dates
(`ChronoUnit.DAYS`); no interest maths happens here. Balances change only through `loan_charge` + journal rows
written by `PenaltyService` (CLAUDE.md rule 7); `loan_installment` and `loan_account` are **not** written by this
ticket.

**Where the rule comes from**
1. The rule for a loan is `ProductCatalog.penaltyRuleOf(loan.productId)` (T-32), read at run time. `ruleType`
   ∈ `MONTHLY_FLAT`, `PER_MISSED_INSTALMENT`, `PER_DAY_SLAB`, `NONE`. `NONE` → the loan is skipped. The grace
   days used are the **penalty rule's** `graceDays` (not `loan_product.grace_days`; see open question 1).
2. A loan is **in scope** for the job when `status ∈ {ACTIVE, OVERDUE, NPA}` (`CLOSED`, `FORECLOSED`,
   `WRITTEN_OFF` never get a penalty; architecture section 6 "stops when the loan closes"; question N2).
3. **Migrated loans (N4, D-04):** when `loan_account.penalty_start_date` is set, instalments with
   `due_date < penalty_start_date` are never penalised, and `MONTHLY_FLAT` periods whose month end is before
   `penalty_start_date` are never charged. Null = no restriction (loans born in this system).
4. **`stopAtEndDate`:** when true, no charge is made for a run date `D > loan.end_date` (slab, per-instalment)
   and no `MONTHLY_FLAT` period whose first day is after `loan.end_date`. The default products carry 0, so a
   late loan keeps accruing until it is closed or written off, as legacy business does
   (`be-main .../serviceimpl/collection/PenaltyServiceImpl.java:286-289` charges `min(daysElapsed, totalDays)`
   every month regardless of the end date).

**What is "late" (as at a date)**
5. **Instalment balance as at date `X`** = `amount_due − Σ loan_allocation.amount` over allocations whose
   receipt has `receipt_date ≤ X` and `installment_id` = the instalment (`PenaltyRepositories.paidAsAt`). This
   is exact on a catch-up run (legacy rule 17, `PenaltyServiceImpl.java:251-253, 327-332`: payments after the
   penalty date do not rescue the month). When `X` = today the figure equals `amount_due − paid_amount`.
6. **Days past due** of an instalment at run date `D`: `dpd = DAYS(due_date, D) − graceDays`. `dpd ≤ 0` → not
   late. Day 1 of the slab table is the first day after grace. Legacy group: `dpd = today − dueDate`, grace
   commented out (`be-gl .../serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:65-85`); the seeded group rule
   has `grace_days = 0`, so the figures match legacy.

**Rule types (each evaluated by the pure `PenaltyCalculator`)**
7. **`MONTHLY_FLAT`** (legacy business, `PenaltyServiceImpl.java:235-371`). Period = calendar month `YYYY-MM`.
   The **penalty date** of period `P` = `P.atEndOfMonth() + graceDays`. On a run date `D ≥ penaltyDate(P)`,
   with no `PENALTY` charge for `(loan, period_key = P, installment_id NULL)` yet, the loan is charged `amount`
   once when **any** instalment with `due_date ≤ P.atEndOfMonth()` has a balance > 0 **as at `penaltyDate(P)`**
   (rule 5). Loans whose `start_date > P.atEndOfMonth()` are skipped (`PenaltyServiceImpl.java:281-284`).
   `period_key = "2026-01"`, `installment_id = NULL`, `charged_on = penaltyDate(P)`, reason
   `"Monthly penalty Jan 2026"`. Periods are checked from the later of the loan's first due month and
   `penalty_start_date`'s month up to the month whose penalty date is ≤ `D`, oldest first (catch-up,
   `be-main .../service/impl/PenaltyScheduler.java:84-100`).
8. **`PER_MISSED_INSTALMENT`** (new type, T-32 rule 11). One flat `amount` per late instalment, charged once:
   on the first run date where `dpd ≥ 1` and the instalment's balance as at `D` is > 0.
   `period_key = due_date` (ISO), `installment_id` = the instalment, `charged_on = D`, reason
   `"Missed instalment 12 due 2026-03-07"`.
9. **`PER_DAY_SLAB`** (legacy group, `LoanPenaltyServiceImpl.java:159-175`, untested in legacy). The accrued
   penalty of a late instalment is a function of `dpd`:
   `accrued(dpd)` = Σ over slabs `s` with `s.fromDay ≤ dpd`: if `s.amountPerDay` set →
   `amountPerDay × (min(dpd, s.toDay ?? dpd) − s.fromDay + 1)`; if `s.flatAmount` set → **replaces** the sum so
   far: `accrued = max(sum so far, flatAmount)`. With the seeded slabs: day 5 → 25.00, day 10 → 35 + 30 =
   65.00, day 30 → 265.00, day 31 and later → 300.00 (legacy returns 300 flat after day 30, which is more than
   the 265 reached at day 30; the `max` keeps the series non-decreasing).
   Each nightly run writes **one charge per late instalment per run date**: `delta = cappedAccrued(dpd) −
   Σ PENALTY charges already written for that instalment`; `delta ≤ 0` → nothing. `period_key = D` (ISO),
   `installment_id` = the instalment, `charged_on = D`, reason `"Late 10 days: instalment 7 due 2026-03-07"`.
   A missed night is caught up by the next run's delta (the series depends on `dpd`, not on how many runs
   happened). Nothing is written once the instalment's balance as at `D` is 0 (legacy: "EMI fully paid → no
   penalty", `LoanPenaltyServiceImpl.java:60-63`); the penalty already charged stays owed. A paid or waived
   penalty is **not** charged again for the same days (legacy did, N3: `LoanPenaltyServiceImpl.java:119-126`).
10. **Cap (N2).** `capTotal` for a target = the smaller of `capAmount` (when set) and
    `capPercentOfEmi × base ÷ 100` HALF_UP 2 (when set; `base` = the instalment's `amount_due`, or the loan's
    `instalment_amount` for `MONTHLY_FLAT`). The Σ of `PENALTY` charges per target (instalment, or loan-month
    for `MONTHLY_FLAT`) never exceeds `capTotal`: `cappedAccrued = min(accrued, capTotal)`; a `MONTHLY_FLAT` /
    `PER_MISSED_INSTALMENT` amount above the cap is written as the cap. Both cap fields null → no cap.
11. **One charge per instalment per period, idempotent (N3, D-04, DB3).** Before writing, the service checks
    for an existing `PENALTY` row with the same `(loan_id, period_key, installment_id)` while holding the loan
    row lock (rule 17); the unique key `uk_loan_charge_period` (T-07) is the second guard for rows with an
    `installment_id`. (MySQL does not enforce the key across `NULL` `installment_id`, so `MONTHLY_FLAT` relies
    on the locked check; the T-00 `job_run_log` lock stops two jobs for one date.) If a `DataIntegrityViolationException`
    still occurs on insert, the `REQUIRES_NEW` transaction is marked rollback-only, so the loan fails and the next night
    retries it (no partial swallow). This is how KNOWN_GAPS 6 is resolved:
    the job body is idempotent, so a double run writes nothing twice.

**Charge row and journal (A1, A2)**
12. A penalty is one `loan_charge` row: `charge_type = PENALTY`, `amount` > 0 (scale 2), `installment_id`,
    `period_key`, `charged_on`, `reason`, `approved_by = NULL`, `created_by = SystemUser.ID` (the job actor).
    Rows are insert-only (`sn_app` has no `UPDATE`/`DELETE` on `loan_charge`).
13. Every penalty charge writes one journal entry in the same transaction through `JournalService.post`:
    `entry_type = CHARGE`, `entry_date = charged_on`, `source_table = loan_charge`, `source_id = charge.id`,
    lines **debit `PENALTY_RECEIVABLE`** / **credit `PENALTY_INCOME`** = amount (T-08 section 8 row "CHARGE
    (penalty)"). Penalties are income when charged (T-08 assumption 4).
14. The job publishes `PenaltyCharged(loanType, loanId, chargeId, installmentId, periodKey, amount, dpd,
    ruleType)` per charge; `PenaltyAuditListener` writes one `audit_log` row (`table = loan_charge`, `action =
    POST`, `after` = the event) in the same transaction (A4, the T-08 `ReceiptAuditListener` pattern).

**Waiver (N6)**
15. **Who:** the caller holds `penalty.waive` (scoped action: ALL any loan; BRANCH the loan's branch must be in
    `CurrentUser.branchIds()`; OWN `LoanOwnership.holds(...)`, which returns false until T-36; out of scope →
    404 as T-08 rule 9). Legacy: GROUP_ADMIN / GROUP_MANAGER only (`be-gl .../controller/groupLoans/LoanPenaltyController.java:30-31`);
    business ADMIN only (`be-main .../controller/collection/PenaltyController.java:67-68`).
16. **What:** the whole **open balance** of one `PENALTY` charge: `balance = amount − Σ allocations to it −
    Σ |WAIVER rows naming it|`. `balance ≤ 0` → 409 `PENALTY_NOT_OPEN`. No partial waiver (legacy waives the
    remaining balance, `PenaltyServiceImpl.java:471-478`; T-08's `DuesCalculator` treats a charge with a
    reversing row as settled, rule 11 there, so a partial waiver would break the dues figure).
17. **Limit:** `sn_core.roles.penalty_waive_limit` (new, `DECIMAL(15,2) NULL`). The caller's limit = the largest
    limit over the caller's active roles that hold `penalty.waive`; a `NULL` on any of them = unlimited.
    `balance > limit` → 403 `WAIVE_LIMIT_EXCEEDED` (detail carries the limit). ADMIN is seeded with `NULL`.
    Legacy had no limit (N6).
18. **Reason** is required, trimmed, 5–200 characters (`WAIVE_REASON_REQUIRED`, 400). Legacy group took a free
    `reason` query parameter (`LoanPenaltyController.java:34`).
19. **Rows:** one `loan_charge` row `charge_type = WAIVER`, `amount = −balance`, `reverses_charge_id =
    penalty.id`, `installment_id` and `period_key` copied from the penalty, `reason`, `approved_by =
    CurrentUser.userId()`, `charged_on = today`; one journal entry `entry_type = WAIVER`, `source_table =
    loan_charge`, `source_id = waiver.id`, lines **debit `PENALTY_INCOME` / credit `PENALTY_RECEIVABLE`** =
    balance (T-08 row "WAIVER (penalty)"); event `PenaltyWaived(loanType, loanId, chargeId, waiverId, amount,
    reason, approvedBy)` → `audit_log` row (`table = loan_charge`, `row_id = penalty.id`, `action = REVERSE`,
    `reason` = the text). A waiver cannot be undone here; T-38's reversal is the only way back (N6 "undo only by a
    reversing charge").
20. **Loan must be open** (status `ACTIVE`, `OVERDUE`, `NPA`), else 409 `LOAN_NOT_OPEN`; the waiver takes the loan
    row lock so it cannot cross a receipt that pays the same penalty (T-08 rule 27 lock order).

**Penalty list (status is derived, never stored)**
21. For each `PENALTY` charge of a loan: `paid = Σ allocations`, `waived = Σ |WAIVER rows naming it|`,
    `balance = amount − paid − waived`; **status** `WAIVED` when `waived > 0`; else `PAID` when `balance = 0`;
    else `PARTLY_PAID` when `paid > 0`; else `UNPAID`. Legacy labels: Unpaid / Partly paid / Paid / Waived
    (`be-main .../serviceimpl/collection/PenaltyStatusResolver.java:38-55`;
    `be-gl .../serviceimpl/groupLoans/GroupPenaltyStatusResolver.java:35-45`).
22. Filter `status ∈ ALL | UNPAID | PARTLY_PAID | PAID | WAIVED` (default `ALL`; anything else → 400
    `VALIDATION_FAILED`); the response always carries the **counts for every filter**, the **unpaid total** (Σ
    balance of open rows) and `canWaive` (caller holds `penalty.waive` in scope) and `waiveLimit` (null =
    unlimited). Order: open rows first, then by instalment `due_date` (period for monthly), then `id`
    (`LoanPenaltyServiceImpl.java:232-262`, R-18).
23. Reading needs `penalty.view` (scoped like rule 15). The list is read-only for everyone; there is **no**
    "add penalty by hand" and no status edit (legacy `fe-main/src/components/collections/PenaltySection.jsx:96-116`
    had both; see section 4).

**Job**
24. `PenaltyJob` runs at **00:30 IST** every day (`@Scheduled(cron = "0 30 0 * * *", zone = "Asia/Kolkata")`),
    after the day has closed and before T-11's status job (which T-11 schedules later in the night so
    OVERDUE reads the new penalties). It calls `JobRunner.runOnce("penalty-charge", AppTime.today(clock), body)`
    (T-00 rule; ArchUnit). The run date `D` = today. Everything the job needs for one loan is evaluated as at `D`.
25. The body iterates both schemas (`LedgerRepositories.of(BUSINESS)`, `of(GROUP)`), loans in scope (rule 2)
    in pages of 500 by `id`; **each loan in its own `REQUIRES_NEW` transaction** with the loan row locked
    (`lockById`). A failure on one loan is logged (masked, no PII), counted in `JobRunLog.message` as
    `"<n> loans failed: <ids>"` and does not stop the run (legacy: `PenaltyServiceImpl.java:351-354`). The body
    returns the number of charges written (`rows_affected`). The run is `FAILED` only when the job itself cannot
    proceed (for example the product catalogue is unreachable).
26. **Catch-up** is automatic: a run on `D` evaluates every period up to `D` (rule 7) or the delta up to `D`
    (rule 9), so days with no run need no replay. There is **no manual "run now" endpoint** (features.md "Not
    carried over": "the job runs once per date and catches up by itself"). An admin who needs a re-run marks the
    `job_run_log` row stale (T-00) or waits for the next night.

## 3. Legacy behaviour (reference)

Paths under `src/main/java/sreenidhi/microfinanceSystem/`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Business: one flat amount per loan per calendar month, from `loan_settings.penalty_amount` (seed ₹500) | `be-main/serviceimpl/collection/PenaltyServiceImpl.java:248-250, 343-348` | Yes as data: `MONTHLY_FLAT` on the default business product (rule 7) |
| 2 | Penalty date = month end + grace days "in force" for that month (history table) | `be-main/service/impl/PenaltyScheduler.java:84-88`; `PenaltyServiceImpl.java:225-226` | Date rule kept; grace from the product rule, not history (rule 7; T-32 differs-4/5) |
| 3 | A loan is late for the month when EMI paid < expected EMI through month end; expected = daily EMI × days, capped at the loan total | `PenaltyServiceImpl.java:286-335` | Changed: any instalment due ≤ month end with a balance as at the penalty date (rule 7); exact per instalment, no daily-EMI estimate |
| 4 | Catch-up ignores EMI payments recorded after the penalty date | `PenaltyServiceImpl.java:251-253, 327-332` | Yes: balance as at the penalty date (rule 5) |
| 5 | Loans that started after the month end are skipped | `PenaltyServiceImpl.java:281-284` | Yes (rule 7) |
| 6 | Idempotent per loan-month (`penalty.penalty_period`) | `PenaltyServiceImpl.java:337-341` | Yes: `period_key` + locked check (rule 11) |
| 7 | Nightly at 23:30 IST, runs every due month oldest first, skips months with a SUCCESS run log | `PenaltyScheduler.java:60-101` | Yes in spirit: once per date through `JobRunner`, oldest period first (rules 24, 26) |
| 8 | Per-loan errors are logged and the batch continues | `PenaltyServiceImpl.java:351-354` | Yes (rule 25) |
| 9 | Manual run endpoint `POST /api/penalties/run-monthly?period=` (ADMIN) | `be-main/controller/collection/PenaltyController.java:46-64` | No (rule 26; features.md "Not carried over") |
| 10 | Group: slab per late EMI: days 1–7 ₹5/day, 8–30 ₹10/day, > 30 flat ₹300; `dpd = today − dueDate`; grace code commented out | `be-gl/serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:65-85, 159-175` (untested) | Yes as data: `PER_DAY_SLAB` seeded by T-32; `accrued(dpd)` (rule 9) |
| 11 | Group: the open penalty row is **updated** nightly to the new accrued amount | `LoanPenaltyServiceImpl.java:102-117` (untested) | Changed: one insert-only delta row per run date (rule 9; A2) |
| 12 | Group: after PAID or WAIVED a **new** penalty starts for the same EMI | `LoanPenaltyServiceImpl.java:119-126` (untested) | No: Σ charged per instalment is what counts; paid/waived days are not re-charged (rule 9; N3) |
| 13 | Group: fully paid EMI → no penalty | `LoanPenaltyServiceImpl.java:59-63` (untested) | Yes (rule 9) |
| 14 | Group scheduler 23:55, one transaction for every EMI | `be-gl/Scheduler/LoanEmiScheduler/EmiDueAndPenaltyScheduler.java:37-72` (untested) | Changed: one transaction per loan, `JobRunner` lock (rules 24–25) |
| 15 | Group waive: GROUP_ADMIN / GROUP_MANAGER; only open penalties; reason text; sets WAIVED, paid 0, who / when | `be-gl/controller/groupLoans/LoanPenaltyController.java:30-41`; `LoanPenaltyServiceImpl.java:177-200` | Changed: action + role limit; WAIVER row + journal (rules 15–19) |
| 16 | Business: ADMIN flips status ADDED ↔ PAID ↔ WAIVED, moving loan totals; PARTLY_PAID cannot be chosen | `be-main/controller/collection/PenaltyController.java:66-72`; `PenaltyServiceImpl.java:390-560` | No: only waive; paid comes from receipts (T-08); no flips (A2) |
| 17 | Status from amounts: paid 0 → Unpaid; 0 < paid < amount → Partly paid; paid ≥ amount → Paid; Waived set by hand | `be-main/serviceimpl/collection/PenaltyStatusResolver.java:26-36`; `be-gl/.../GroupPenaltyStatusResolver.java:25-33` | Yes, derived from allocations and WAIVER rows (rule 21) |
| 18 | List per loan with filter ALL / UNPAID / PARTLY_PAID / PAID / WAIVED, counts, unpaid total, `canWaive`, open rows first then due date | `be-gl/.../LoanPenaltyServiceImpl.java:206-265`; `be-main/controller/collection/PenaltyController.java:74-93` | Yes (rule 22) |
| 19 | Penalty history rows per status change | `be-main/controller/collection/PenaltyHistoryController.java:45-67` | Replaced by `audit_log` + the insert-only rows themselves |
| 20 | Group list screen: toggle filters with counts, Due Date / EMI / Paid of Total / Status / Waive Off, unpaid total footer | `fe-gl/src/GroupLoanComponents/Admin/Member-Loan-Applications/MemberLoanCollection/GroupPenaltyList.jsx:24-30, 112-181` | Yes, one panel for both loan types (section 9) |
| 21 | Business screen: add penalty by hand with a status, edit status, history dialog (local state only, never wired) | `fe-main/src/components/collections/PenaltySection.jsx:42-88, 96-116` | No |
| 22 | Endpoints guarded by role names | `PenaltyController.java:47, 68, 79`; `LoanPenaltyController.java:22, 31` | Changed: actions (CLAUDE.md rule 5) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Rule in settings (business) or Java (group) | Rule on the product, read through `ProductCatalog.penaltyRuleOf` | Decision 1, D-04; T-32 |
| 2 | Grace days "as in force" from a history table | Grace days of the current product rule | T-32 differs-5; one source of truth |
| 3 | Business lateness = daily-EMI estimate vs total paid | Per instalment balance as at the penalty date | T-09 schedule rows exist; exact |
| 4 | Group updates the open penalty row nightly; re-charges after pay/waive | Insert-only delta rows; Σ per instalment never exceeds `accrued(dpd)` | A2; N3 |
| 5 | No cap, no stop date | `cap_amount` / `cap_percent_of_emi`, `stop_at_end_date` honoured | N2 (default products: no cap, no stop) |
| 6 | Migrated loans penalised from day one | `penalty_start_date` respected | N4; D-04 |
| 7 | Waive = status flip + totals edit; business can flip PAID → ADDED and hard-delete payments | `WAIVER` charge row + journal; no undo except T-38 reversal | A2; N6; H6 |
| 8 | Anyone with the role waives any amount | `penalty.waive` + `roles.penalty_waive_limit` | N6 |
| 9 | Manual monthly run endpoint; two schedulers | One `JobRunner` job, no manual endpoint | T-00; features.md "Not carried over" |
| 10 | Add penalty / edit status by hand on the business screen | Read-only list + waive | Rule 23; A2 |
| 11 | Role names on endpoints | `penalty.view`, `penalty.waive` with data scope | CLAUDE.md rule 5; T-03 |
| 12 | Penalty history table | `audit_log` rows + insert-only charge rows | T-07 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.roles` | Changed | add `penalty_waive_limit DECIMAL(15,2) NULL` (null = unlimited) |
| `sn_core.permission`, `role_permission` | rows | `penalty.view` (SCREEN, scoped), `penalty.waive` (BUTTON, parent `penalty.view`, scoped); ADMIN gets both, scope ALL |
| `sn_business.loan_charge`, `sn_group.loan_charge` | written | `PENALTY` and `WAIVER` rows (DDL from T-07, columns dropped by T-08 V14) |
| `sn_business.journal_entry` / `journal_line` (and `sn_group`) | written | `CHARGE` and `WAIVER` entries through `JournalService` |
| `sn_core.job_run_log` | written | `job_name = penalty-charge`, one row per date |
| `sn_core.audit_log` | written | one row per charge (`POST`) and per waiver (`REVERSE`) |

`AppGrantsFlywayCallback`: no change (`loan_charge`, `journal_*`, `audit_log` already `SELECT, INSERT`; `roles`
already read/write for the role screens).

```sql
-- backend/src/main/resources/db/migration/V15__T-10_penalty_permissions_role_limit.sql
-- T-10: penalty permissions and the per-role waive limit (question N6). V13 (T-09) and V14 (T-08) are reserved by
-- approved specs. created_by = 1 (system user).

ALTER TABLE sn_core.roles
    ADD COLUMN penalty_waive_limit DECIMAL(15,2) NULL AFTER single_branch;   -- NULL = no limit

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('penalty.view', 'SCREEN', NULL, 'Penalties of a loan', 'BOTH', 540, 1, @now, 1);

SET @penalty_view = (SELECT id FROM sn_core.permission WHERE code = 'penalty.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('penalty.waive', 'BUTTON', @penalty_view, 'Waive a penalty (within the role limit)', 'BOTH', 541, 1, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('penalty.view', 'penalty.waive')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'penalties', 'ITEM', g.id, 'menu.penalties', 'Penalties', '/app/penalties', 'report', p.id, 'BOTH', 402, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'penalty.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'penalties');
```

Action seeds: the two rows above; `PenaltyPermissions` carries matching `@PermissionDef` constants so the T-03
catalogue test passes. Sort order 540–541 sits after the T-08 collection codes (section 7 of T-08 uses the 500s).

Data from legacy (for T-13 / T-14): `penalty` (business: `loan_application_id, penalty_amount, penalty_period,
paid_amount, status, reason, create_date`) → `loan_charge` `PENALTY` rows with `period_key = penalty_period`,
`installment_id NULL`, `charged_on = create_date`; `status = PENALTY_WAIVED` → plus a `WAIVER` row of `−(amount −
paid_amount)`; `penalty_payment` → receipts replayed through `PostingService.replay` (T-08). Group `loan_penalty`
(`member_loan_id, emi_id, penalty_amount, paid_amount, penalty_status, waived_*`) → one `PENALTY` row per
`emi_id` with `period_key = calculated_date`, plus a `WAIVER` row when `WAIVED`. Reconciliation: Σ open penalty
balance per loan equals legacy `loan_schedule.penalty_amount` (business) / Σ (`penalty_amount − paid_amount`) over
open rows (group). `penalty_start_date` on every migrated loan = the go-live date (N4).

## 6. Domain / DTOs

All in `ledger.penalty` (new package) unless noted; depends on `ledger.domain`, `ledger.journal` (T-08),
`core.products` (`ProductCatalog`), `core.audit`, `common`. No `business` / `group` imports (ArchUnit).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `PenaltyCalculator` | `ledger.penalty` | New | pure, static: `BigDecimal accrued(PenaltyRuleView rule, long dpd)`; `BigDecimal cappedAccrued(rule, long dpd, BigDecimal base)` (rule 10); `BigDecimal capTotal(rule, BigDecimal base)` (null = none); `long dpd(LocalDate dueDate, LocalDate runDate, int graceDays)`; `LocalDate penaltyDate(YearMonth period, int graceDays)`; `List<YearMonth> duePeriods(LocalDate firstDue, LocalDate penaltyStart ∅, LocalDate endDate, boolean stopAtEnd, int graceDays, LocalDate runDate)` |
| `PenaltyPlan` / `PlannedCharge` (records) | `ledger.penalty` | New | what one loan gets on one run: `List<PlannedCharge>(installmentId ∅, periodKey, amount, chargedOn, reason, dpd)` |
| `PenaltyPlanner` | `ledger.penalty` | New | `PenaltyPlan plan(LoanSnapshot loan, List<InstalmentSnapshot> rows, List<ChargeSnapshot> existing, PenaltyRuleView rule, LocalDate runDate)`; pure (no repositories), one method per rule type |
| `LoanSnapshot`, `InstalmentSnapshot`, `ChargeSnapshot` (records) | `ledger.penalty` | New | the fields the planner reads: loan `id, status, startDate, endDate, penaltyStartDate, instalmentAmount, productId`; instalment `id, seqNo, dueDate, amountDue, Function<LocalDate, BigDecimal> paidAsAt`; charge `id, chargeType, installmentId, periodKey, amount, reversesChargeId` |
| `PenaltyService` | `ledger.penalty` | New | `int chargeLoan(LoanType, Long loanId, LocalDate runDate)` (`REQUIRES_NEW`; locks the loan, plans, writes rows + journal, publishes events; returns charges written); `WaiverResponse waive(LoanType, Long loanId, Long chargeId, WaiveRequestDto, CurrentUser)` (`@Transactional`) |
| `PenaltyQueryService` | `ledger.penalty` | New | `PenaltyListResponse list(LoanType, Long loanId, PenaltyFilter, CurrentUser)`; `BigDecimal waiveLimitOf(CurrentUser)` (max over roles; null = unlimited) |
| `PenaltyJob` | `ledger.penalty` | New | `@Scheduled` → `jobRunner.runOnce("penalty-charge", today, body)`; body pages loans of both schemas and calls `chargeLoan` per loan |
| `PenaltyRepositories` | `ledger.penalty` | New | queries not on the T-07 repositories: `Page<Long> openLoanIds(LoanType, Pageable)` (status in ACTIVE/OVERDUE/NPA); `BigDecimal paidAsAt(LoanType, installmentId, LocalDate)` (join `loan_allocation` → `loan_receipt`, `receipt_date ≤ :asAt`); `Map<Long, BigDecimal> paidByCharge(LoanType, loanId)`; `List<ChargeSnapshot> chargesOf(LoanType, loanId)`; `boolean penaltyExists(LoanType, loanId, periodKey, installmentId ∅)` |
| `PenaltyCharged`, `PenaltyWaived` (records) | `ledger.penalty` | New | event fields of rules 14 and 19 |
| `PenaltyAuditListener` | `ledger.penalty` | New | `@EventListener` → `AuditLogService.record` (rules 14, 19) |
| `PenaltyException` | `ledger.penalty` | New | extends `RuleViolationException`: `PENALTY_NOT_OPEN`, `WAIVE_LIMIT_EXCEEDED`, `WAIVE_REASON_REQUIRED`, `LOAN_NOT_OPEN`, `NOT_A_PENALTY` |
| `PenaltyPermissions` | `ledger.penalty` | New | `@PermissionDef` constants `PENALTY_VIEW = "penalty.view"`, `PENALTY_WAIVE = "penalty.waive"` (both `scopeApplies`) |
| `PenaltyFilter` (enum) | `ledger.penalty.api` | New | `ALL, UNPAID, PARTLY_PAID, PAID, WAIVED` |
| `PenaltyRow` (record) | `ledger.penalty.api` | New | `chargeId, installmentId ∅, instalmentSeq ∅, dueDate ∅, periodKey, chargedOn, dpd ∅, amount, paid, waived, balance, status (PenaltyFilter without ALL), statusLabel, reason, waivable (bool: open and ≤ caller's limit), waiver ∅ {waiverId, amount, reason, approvedBy, approvedByName, waivedOn}` |
| `PenaltyListResponse` (record) | `ledger.penalty.api` | New | `loanId, loanNumber, borrowerName ∅, loanStatus, productName, filter, counts (Map<PenaltyFilter, Long>), unpaidTotal, totalCharged, totalPaid, totalWaived, canWaive, waiveLimit ∅, ruleType, items` |
| `WaiveRequestDto` (record) | `ledger.penalty.api` | New | `reason` (checked in `PenaltyService.waive` after the action check: trimmed, 5–200, else 400 `WAIVE_REASON_REQUIRED`; no `@Valid`, so a caller without `penalty.waive` gets 403 before any body check) |
| `WaiverResponse` (record) | `ledger.penalty.api` | New | `waiverId, chargeId, amount, reason, approvedBy, approvedByName, waivedOn, journalEntryId, unpaidTotalAfter` |
| `PenaltyController` | `ledger.penalty.api` | New | the endpoints of section 7 |
| `Role` (entity), `RoleCreateRequest`, `RoleUpdateRequest`, `RoleDetail`, `RoleSummary` | `core.identity` (T-24) | Changed | `penaltyWaiveLimit` (`BigDecimal` ∅, `@DecimalMin("0.00")`, 2 decimals) read and written by `RoleService` as any other field; `null` = unlimited |
| `JournalService` | `ledger.journal` (T-08) | Used | `post(LoanType, JournalEntryRequest)` for `CHARGE` and `WAIVER` entries; no change to T-08 code |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans/{loanId}/penalties?status=` | `penalty.view` (scoped) | `status` default `ALL` | 200 `PenaltyListResponse` | 400 `VALIDATION_FAILED` (bad status); 403 without the action; 404 loan unknown or out of scope |
| POST | `/api/loans/{loanId}/penalties/{chargeId}/waive` | `penalty.waive` (scoped) | `WaiveRequestDto` | 201 `WaiverResponse` | 400 `VALIDATION_FAILED`, `WAIVE_REASON_REQUIRED`; 403 without the action, `WAIVE_LIMIT_EXCEEDED`; 404 loan or charge unknown / out of scope / `chargeId` not on this loan; 409 `PENALTY_NOT_OPEN`, `NOT_A_PENALTY`, `LOAN_NOT_OPEN` |
| PUT / POST | `/api/roles…` (T-24, unchanged paths) | `role.edit` | `penaltyWaiveLimit` added to the body | as T-24 | 400 when negative or > 2 decimals |

`loanId` is resolved in the caller's workspace loan type (`CurrentUser.loanType()`), as every T-08 endpoint.
Acting user comes from the security context, never from the payload. No endpoint runs the job.

## 8. Service logic

**`PenaltyJob.run`** (rules 24–26)
1. `jobRunner.runOnce("penalty-charge", AppTime.today(clock), () -> body(today))`.
2. `body`: `written = 0; failed = []`; for `loanType in (BUSINESS, GROUP)`: page `openLoanIds(loanType, 500)`;
   for each id: `try { written += penaltyService.chargeLoan(loanType, id, today); } catch (RuntimeException e)
   { failed.add(id); log.warn(masked) }`. If `failed` is not empty, append `"<n> loans failed: <ids>"` to the
   run message through `JobRunner` (small extension: `JobBody` may return a `JobOutcome(rows, message)`; or the
   job logs and the message stays null; the build picks the smaller change and records it in the spec). Return
   `written`.

**`PenaltyService.chargeLoan(loanType, loanId, D)`**, `@Transactional(REQUIRES_NEW)`
1. `loan = repos.accounts().lockById(loanId)`; status not in scope (rule 2) → return 0 (closed between paging
   and locking).
2. `rule = productCatalog.penaltyRuleOf(loan.productId)`; `NONE` → return 0.
3. `rows = repos.installments().findByLoanIdOrderBySeqNo(loanId)` → `InstalmentSnapshot`s whose `paidAsAt` is a
   memoised call to `PenaltyRepositories.paidAsAt` (one query per instalment per date actually asked; the
   planner only asks for instalments it finds late by date).
4. `existing = chargesOf(loanType, loanId)` (PENALTY and WAIVER rows).
5. `plan = planner.plan(snapshot(loan), rows, existing, rule, D)`:
   - `MONTHLY_FLAT`: `periods = duePeriods(firstDue = rows[0].dueDate, penaltyStartDate, endDate, stopAtEnd,
     grace, D)` = months from `max(firstDue, penaltyStartDate ?? firstDue).month` while `penaltyDate(P) ≤ D`
     and (`!stopAtEnd` or `P.atDay(1) ≤ endDate`); skip `P` with an existing `PENALTY` row `(period_key = P,
     installment_id null)`; skip when `loan.startDate > P.atEndOfMonth()`; charge when any row with `dueDate ≤
     P.atEndOfMonth()` and `dueDate ≥ penaltyStartDate ?? MIN` has `amountDue − paidAsAt(penaltyDate(P)) > 0`;
     `amount = min(rule.amount, capTotal(rule, loan.instalmentAmount))`; `amount ≤ 0` → skip.
   - `PER_MISSED_INSTALMENT`: for each row with `dueDate ≥ penaltyStartDate ?? MIN`, `dpd(row.dueDate, D,
     grace) ≥ 1`, (`!stopAtEnd` or `D ≤ endDate`), no existing `PENALTY` for `installment_id = row.id`, and
     `amountDue − paidAsAt(D) > 0`: `amount = min(rule.amount, capTotal(rule, row.amountDue))`.
   - `PER_DAY_SLAB`: for each row as above (same filters, but an existing charge does not skip the row):
     `target = min(accrued(rule, dpd), capTotal(rule, row.amountDue))`; `charged = Σ existing PENALTY amounts
     for installment_id = row.id`; `delta = target − charged`; `delta > 0` and balance as at `D` > 0 →
     `PlannedCharge(row.id, D.toString(), delta, D, reason, dpd)`.
6. For each `PlannedCharge`: `penaltyExists(...)` → skip (counted as `skipped`); else insert the `loan_charge`
   row (`created_by` = job actor via `AuditedEntity`), `journalService.post(loanType, CHARGE entry, rule 13)`,
   `publisher.publishEvent(new PenaltyCharged(...))`. Any `DataIntegrityViolationException` propagates so the
   `REQUIRES_NEW` transaction rolls back cleanly and the next night retries the loan (rule 11). Return the number inserted.

**`PenaltyService.waive(loanType, loanId, chargeId, dto, user)`**, `@Transactional`
1. `loan = lockById(loanId)` (the first read of loan data, so later reads see rows committed by a waiver or
   receipt this one waited for; T-08 `PostingService` order); unknown → 404.
2. `DataScopes.filter("penalty.waive")` → loan must be in scope (rule 15), else 404; status not open → 409
   `LOAN_NOT_OPEN`.
3. `charge = repos.charges().findById(chargeId)`; absent or `charge.loanId ≠ loanId` → 404; `chargeType ≠
   PENALTY` → 409 `NOT_A_PENALTY`.
4. `balance = charge.amount − paidByCharge(...).get(chargeId) − Σ |existing WAIVER rows with
   reversesChargeId = chargeId|`; `≤ 0` → 409 `PENALTY_NOT_OPEN`.
5. `limit = penaltyQueryService.waiveLimitOf(user)`; `limit != null && balance > limit` → 403
   `WAIVE_LIMIT_EXCEEDED` (`detail = "Your limit is 300.00"`).
6. `reason` trimmed; outside 5–200 → 400 `WAIVE_REASON_REQUIRED`.
7. Insert the `WAIVER` row (rule 19); `journalService.post(loanType, WAIVER entry)`; publish `PenaltyWaived`;
   return `WaiverResponse` with `unpaidTotalAfter` (Σ open balances of the loan's penalties).

**`PenaltyQueryService.list`**, `@Transactional(readOnly = true)`
1. Scope check `penalty.view`; load loan (404 outside scope).
2. `charges = chargesOf`, `paid = paidByCharge`; build rows by rule 21; filter, counts, totals, order by rule 22.
3. `canWaive = user.hasAction("penalty.waive")` and the loan is in that action's scope; `waiveLimit =
   waiveLimitOf(user)`; `row.waivable = open && (waiveLimit == null || balance ≤ waiveLimit)`.

**`waiveLimitOf(user)`**: `RoleRepository.findActiveByUserIdHoldingPermission(userId, "penalty.waive")`; no
roles → `0.00` (cannot waive); any role with `penalty_waive_limit NULL` → `null` (unlimited); else the maximum.

**Worked example (synthetic, tests U3, U9).** Group loan from T-09 U8 (52 weekly rows of 715.38, first due
Wed 2026-01-14), `PER_DAY_SLAB` seeded (1–7 ₹5/day, 8–30 ₹10/day, 31+ flat ₹300), grace 0, no cap. Nobody pays.
Run 2026-01-15: row 1 dpd 1 → charge 5.00 (`period_key 2026-01-15`). Run 2026-01-22: row 1 dpd 8 → accrued 45.00,
charged 35.00 (if every night ran) → delta 10.00; row 2 dpd 1 → 5.00. Nights 01-16 … 01-21 missed and the next
run is 01-22: row 1 has one charge of 5.00 → delta 40.00 in one row; the total per instalment is the same 45.00.
Day 31 (2026-02-14): accrued 300.00, charged 265.00 → 35.00; day 32: delta 0 → nothing. Business loan from T-09 U6
(365 daily rows from 2026-01-16), `MONTHLY_FLAT` ₹500 grace 0: run 2026-02-01 (penalty date of 2026-01 is
01-31, so the first run on or after it): Σ paid as at 2026-01-31 over rows due ≤ 01-31 < Σ due → one charge 500.00
`period_key 2026-01`, `charged_on 2026-01-31`; run 2026-02-02 → nothing (exists); run 2026-03-01 → `2026-02`.
Journal after the first business charge: `PENALTY_RECEIVABLE` +500.00 debit, `PENALTY_INCOME` +500.00 credit.
Waive it: `WAIVER −500.00`, journal debit `PENALTY_INCOME` 500.00 / credit `PENALTY_RECEIVABLE` 500.00; both
accounts back to 0 for that loan; T-08 `dues` shows `chargesDue 0`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/penalties/PenaltiesPage.tsx` (`/app/penalties`): loan-number search (reuses T-08 `GET /api/loans/by-number/{n}`, so the user also needs `collection.view`; the field is hidden without it and the page then expects `?loanId=`), loan header (number, borrower when known, status, product, rule type), then `PenaltyListPanel`. Phone layout: single column, filters as a scrollable toggle row. |
| Panel | `PenaltyListPanel.tsx` (`loanId`, `onChanged`): filter toggles with counts (All / Unpaid / Partly paid / Paid / Waived, legacy `GroupPenaltyList.jsx:24-30`), table Due date · Instalment / Period · Days late · Charged on · Paid of Total · Balance · Status chip · Waive button (only when `row.waivable && canWaive`), footer "Unpaid total ₹…", "Total charged / paid / waived" line, waiver details (who, when, reason) in a row expander. **Grouping (owner, 2026-12-11):** rows are grouped per instalment (per period for `MONTHLY_FLAT`): one line with Σ charged, paid, waived, balance and status, the nightly charge rows shown when the line is expanded; the API stays per charge. Empty states as legacy ("No penalties on this loan." / "No penalties in "Waived"."). `data-testid="penalty-list"`, rows `penalty-row` with `data-status`. T-20 embeds the panel. |
| Dialog | `WaiveDialog.tsx`: amount shown (read-only, the balance), reason field (5–200, counter), limit hint ("Your limit: ₹300.00" or "No limit"), Confirm; on 403 `WAIVE_LIMIT_EXCEEDED` shows the server detail; on success toast + reload. |
| Role form | `frontend/src/features/core/roles/RoleFormPage.tsx` (T-24): new field "Penalty waive limit (₹)" with helper "Leave empty for no limit"; shown always, sent as `penaltyWaiveLimit` (string → number with 2 decimals, null when empty). Roles list shows the limit column. |
| API | `penaltiesApi.ts` (`list`, `waive`), `usePenaltyList` hook; `rolesApi.ts` extended. i18n namespace `ledger` (`penalties.*`), `shell:menu.items.penalties`. |
| Route + required action | `/app/penalties`, `RequireAction('penalty.view')` |
| Menu entry | `sn_core.menu_item` `'penalties'` seeded in V15 under `collection` (`T-06` merged); route registered in `appRoutes.ts` / `routes.tsx` |
| Replaces legacy screens | `fe-gl .../MemberLoanCollection/GroupPenaltyList.jsx` + its waive dialog; `fe-main/src/components/collections/PenaltySection.jsx` (never wired) |

## 10. Edge cases

- **Instalment paid between two runs after accruing** (slab): paid on day 10 with 65.00 charged; later runs find
  balance 0 → no more charges; the 65.00 stays due. A receipt (T-08) pays it penalty-first.
- **Partial payment**: balance > 0 → accrual continues on the instalment's full `dpd` (legacy charged on the
  whole EMI too; `LoanPenaltyServiceImpl.java:60-63` only stops at full payment).
- **Early payment** (T-08 rule 16): a future instalment PAID before due has balance 0 → never late.
- **Loan closes mid-month** (`MONTHLY_FLAT`): no charge for a month whose penalty date falls after
  `status ∉ open` (rule 2 at run time); a month already past its penalty date while the loan was still open is
  charged on the next run even if the loan closed in between? **No**: rule 2 is evaluated at run time, so a loan
  closed before the run is skipped. Recorded as assumption 6.
- **Product rule edited** (T-32): the next run uses the new rule; charges already written stand. A change from
  `PER_DAY_SLAB` to `NONE` stops accrual; a change of slabs may make `accrued(dpd) < charged` → delta ≤ 0,
  nothing written, nothing refunded.
- **Cap reached**: `target = capTotal`; later runs produce `delta = 0`.
- **`cap_percent_of_emi` on `MONTHLY_FLAT`** uses `loan.instalment_amount` (daily EMI for business → a 50 % cap
  of a 323.29 daily EMI makes the ₹500 flat 161.65; the default product has no cap). Documented for the admin
  in the product form helper text (T-32 screen, one i18n string; no logic change there).
- **`penalty_start_date` in the future**: nothing until then.
- **`due_date` on a Sunday / holiday** (T-09 rule 5): counts from the due date as stored; no shift.
- **Two app replicas**: `job_run_log` unique key gives one runner per date (T-00); a stale RUNNING row (> 6 h) is
  taken over and the idempotent body makes the re-run harmless (rule 11, KNOWN_GAPS 6).
- **Receipt and job on one loan at the same moment**: both lock the loan row; whichever is second sees the
  first's rows (T-08 rule 27).
- **Waive on a loan in another branch** (BRANCH scope): 404, not 403, as every scoped read (T-03).
- **Waive a `WAIVER` or `PROCESSING_FEE` row**: 409 `NOT_A_PENALTY`.
- **Caller with two roles**, limits 300 and NULL → unlimited; 300 and 1000 → 1000; holds `penalty.waive` on a
  role of the other workspace only → that role is not counted (roles are per loan type).
- **Role limit lowered after a waiver**: past waivers stand (insert-only); the list recomputes `waivable`.
- **Job runs on a date with no open loans**: `SUCCESS`, `rows_affected 0`.
- **Legacy group bug** (`dpd` 31 jumps from 265 to 300): kept by the `max` in rule 9; an admin who wants a smooth
  series edits the slabs (for example 31+ ₹10/day with a cap).

## 11. Tests

**Backend unit** (`backend/src/test/java/com/shreenidhi/microfin/ledger/penalty/`)
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `PenaltyCalculatorTest.dpdAndGrace` | due 2026-03-07, run 03-08, grace 0 → 1; grace 3 → −2 (not late); run 03-11 grace 3 → 1 |
| U2 | `PenaltyCalculatorTest.penaltyDate` | 2026-01 grace 0 → 01-31; grace 5 → 02-05; 2026-02 grace 0 → 02-28 |
| U3 | `PenaltyCalculatorTest.slabAccrued` | seeded slabs: dpd 1 → 5.00; 5 → 25.00; 7 → 35.00; 8 → 45.00; 30 → 265.00; 31 → 300.00; 400 → 300.00; a flat lower than the sum so far (flat 200 at 31+) → 265.00 (non-decreasing) |
| U4 | `PenaltyCalculatorTest.capTotal` | cap 100 → 100; percent 50 of 715.38 → 357.69; both → the smaller; none → null; `min(accrued, cap)` applied |
| U5 | `PenaltyPlannerTest.monthlyFlatFirstRun` | business U6 fixture, no payments, run 2026-02-01 → one charge 500.00 `2026-01` charged_on 01-31; run 01-31 → same (penalty date reached); run 01-30 → none |
| U6 | `PenaltyPlannerTest.monthlyFlatPaidInTime` | every row due ≤ 01-31 paid on or before 01-31 → none; paid on 02-01 only, run 02-02 → charged (as-at rule) |
| U7 | `PenaltyPlannerTest.monthlyFlatCatchUp` | no run since 2025-12; run 2026-03-01 with no charges → `2026-01` and `2026-02`, oldest first; with `2026-01` existing → only `2026-02` |
| U8 | `PenaltyPlannerTest.perMissedInstalment` | weekly fixture, amount 50, run day after first due → one 50.00 `period_key = due date`; next run → none for that row; second row late → one more |
| U9 | `PenaltyPlannerTest.slabDeltas` | worked example section 8: 5.00 / 10.00 / 40.00 catch-up / 35.00 at day 31 / 0 at day 32 |
| U10 | `PenaltyPlannerTest.stopsAndSkips` | balance 0 as at run → none; `penalty_start_date` after the due → none; `stopAtEndDate` and run > end_date → none; `NONE` → none; cap 100 → charges stop at 100 |
| U11 | `PenaltyPlannerTest.monthlyStartAfterMonthEnd` | loan start 2026-02-10, run 03-01 → no `2026-01`; `2026-02` charged only if a row due ≤ 02-28 is unpaid |
| U12 | `PenaltyServiceTest.waiveRules` (mocks) | charge balance 0 → `PENALTY_NOT_OPEN`; limit 300 balance 500 → `WAIVE_LIMIT_EXCEEDED`; NULL limit → ok; reason 3 chars → `WAIVE_REASON_REQUIRED`; `WAIVER` row has `amount = −balance`, `reverses_charge_id` set; journal request debit `PENALTY_INCOME` / credit `PENALTY_RECEIVABLE` |
| U13 | `PenaltyQueryServiceTest.statusAndOrder` | charges paid 0 / part / full / waived → UNPAID, PARTLY_PAID, PAID, WAIVED; counts; unpaid total; open first then due date |
| U14 | `PenaltyQueryServiceTest.waiveLimitOf` | roles (300, NULL) → null; (300, 1000) → 1000; none holding the action → 0.00 |
| U15 | `ArchitectureTest` (extend) | `..ledger.penalty..` depends on no `..business..` / `..group..` / `..core.{identity,products,settings,masters}.domain..` class (`core.audit.domain.AuditAction` allowed); `PenaltyJob.run` calls `JobRunner.runOnce`; no class outside `..ledger.penalty..` / `..ledger.posting..` creates a `LoanChargeBase` of type PENALTY / WAIVER |

**Backend integration (Testcontainers)**, `ledger/penalty/PenaltyJobIT`, `PenaltyControllerIT`
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V15 | — | applies; `ddl-auto=validate`; `roles.penalty_waive_limit` exists; `penalty.view` (SCREEN, scope 1) and `penalty.waive` (BUTTON, parent) seeded; ADMIN holds both ALL |
| I2 | `PenaltyJob.run` with clock 2026-02-01, business U6 fixture unpaid + group U8 fixture unpaid (disbursements posted through T-08 `postDisbursement`) | job actor | `job_run_log` `penalty-charge` 2026-02-01 SUCCESS; business: one `PENALTY` 500.00 `2026-01`; group: rows due ≤ 01-31 each have Σ charges = `accrued(dpd)`; one `journal_entry CHARGE` per charge; `audit_log` POST rows; trial balance: `PENALTY_RECEIVABLE` = Σ charges = `PENALTY_INCOME` |
| I3 | run again, same date | job actor | skipped `already-success`; no new rows. Mark the row FAILED by SQL and run again → body runs, writes **nothing** (idempotent), SUCCESS |
| I4 | run on 02-02 then 02-10 (clock moved) | job actor | 02-02: no business row, group deltas for one day; 02-10: group deltas for 8 days in one row per instalment; Σ equals the every-night series |
| I5 | pay a group instalment in full through `PostingService.postReceipt` (penalty-first) then run | business/group user + job | receipt allocates to the penalty charges oldest first (T-08 rule 14); further runs write nothing for that instalment |
| I6 | `GET /api/loans/{id}/penalties` | `penalty.view` ALL | 200; counts per filter; `unpaidTotal`; `canWaive false` without `penalty.waive`; `status=WAIVED` → only waived rows; `status=foo` → 400 |
| I7 | same | user without `penalty.view` | 403; with BRANCH scope on another branch → 404 |
| I8 | `POST …/waive {reason}` on the 500.00 charge | role with `penalty.waive` limit 300 | 403 `WAIVE_LIMIT_EXCEEDED`; limit raised to 1000 (via `PUT /api/roles/{id}` `penaltyWaiveLimit`) → 201; `WAIVER −500.00` row; journal WAIVER entry; `audit_log` REVERSE; `GET /api/loans/{id}/dues` (T-08) `chargesDue 0`; second waive → 409 `PENALTY_NOT_OPEN` |
| I9 | `POST …/waive` without `penalty.waive` / on a `WAIVER` row / on a CLOSED loan (status set by SQL) | various | 403 / 409 `NOT_A_PENALTY` / 409 `LOAN_NOT_OPEN` |
| I10 | `PUT /api/roles/{id}` `penaltyWaiveLimit = -1` / `12.345` | `role.edit` | 400 both; `null` → stored NULL; `GET /api/roles/{id}` echoes it |
| I11 | `PenaltyJobIT.concurrentWithReceipt` | two threads: job on one loan and a receipt | both commit; no deadlock; the receipt's allocations and the charge are consistent (balance figures agree with the list) |
| I12 | `DatabasePrivilegesIntegrationTest` (T-07 I15) | `sn_app` | `UPDATE sn_business.loan_charge` still denied (no new grants needed) |

**Playwright (`frontend/e2e/T-10-penalties.spec.ts`)** (API mocked with `page.route`, session seeded as T-08)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | holds `penalty.view`, `collection.view` | open `/app/penalties`, enter loan number | lookup and list called; five filter toggles with counts; rows with status chips; unpaid total |
| P2 | same | click "Waived" | list re-queried with `status=WAIVED`; empty state text when none |
| P3 | holds `penalty.waive`, `waiveLimit 300` | row balance 500 | no Waive button (`waivable false`); row balance 200 → button; dialog shows balance and "Your limit: ₹300.00" |
| P4 | same | confirm with reason "abc" | client-side error (min 5); with a valid reason → POST called with the reason only; toast; list reloaded |
| P5 | same | server returns 403 `WAIVE_LIMIT_EXCEEDED` detail | detail shown in the dialog, dialog stays open |
| P6 | without `penalty.waive` | open list | `canWaive false` → no Waive buttons |
| P7 | without `penalty.view` | open `/app/penalties` | redirected to `/unauthorized`; menu has no "Penalties" |
| P8 | holds `role.edit` | open a role form, set "Penalty waive limit" 300, save | PUT body carries `penaltyWaiveLimit: 300.00`; clearing it sends `null` |
| P9 | `penalty.view` | viewport 390 px | filters scroll horizontally; table columns collapse to Due / Balance / Status / action |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | On the dev stack, set the clock env (`APP_CLOCK_FIXED`, T-00) to a date after the first penalty date, wait for 00:30 or trigger the bean's `run()` from the actuator-less test endpoint used by T-00 | one `job_run_log` row; charges appear in the Penalties page and in the trial balance |

## 12. Rollback

Code: revert the PR. DB:

```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('penalty.view', 'penalty.waive');
DELETE FROM sn_core.permission WHERE code = 'penalty.waive';
DELETE FROM sn_core.permission WHERE code = 'penalty.view';
ALTER TABLE sn_core.roles DROP COLUMN penalty_waive_limit;
```

Data impact: `PENALTY` / `WAIVER` charge rows, their journal entries and audit rows are money records and are
**not** deleted on rollback (A2); a rolled-back deployment leaves them in place and T-38's reversal is the only way
to undo one. `job_run_log` rows for `penalty-charge` stay as history.

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md` (V15: `roles.penalty_waive_limit`, two permissions; `loan_charge` written by T-10; `job_run_log` job `penalty-charge`)  - [x] `docs/base/api.md` (two endpoints; role body field)  - [x] `docs/base/screens.md` (Penalties page and panel; role form field)
- [x] `docs/architecture.md` (section 6 "Penalty rule" row: evaluated per rule type; `ledger.penalty` in the module table)  - [x] `docs/KNOWN_GAPS.md` (resolve 6: idempotent body; add the items in section 14 that stay open)
- [x] `docs/base/features.md` H7, K1 → built; `docs/decisions.md` D-04 → implemented by T-10

## 14. Assumptions

1. **Drafted against the approved, unmerged T-08 spec** (owner's word by running `/design T-10` on 2026-12-11,
   the same basis T-08 used for T-09). Names taken from it: `JournalService.post`, `JournalEntryRequest`,
   `AccountCode.PENALTY_RECEIVABLE / PENALTY_INCOME`, `PostingService.postReceipt` / `dues` (tests), the V14 drop
   of `loan_charge.paid_amount / status`. `/deliver T-10` must wait until T-08 is merged.
2. **Flyway number V15.** V10–V12 (T-06, T-23, T-25), V13 (T-09) and V14 (T-08) are reserved by approved specs; if
   one is renumbered at review, T-10 takes the next free number at build time.
3. **Grace days come from `penalty_rule.grace_days`**, not from `loan_product.grace_days` (open question 1) and
   not from a column on `loan_account` (none exists; T-32 differs-5 said "copied onto the loan's terms at
   disbursement", which T-35 / T-41 may still add; if they do, the planner reads the loan's copy instead, one
   line).
4. **The rule is read live from the product**: a product edit changes future runs for every loan on the product.
   Freezing the rule per loan would need a snapshot column set at disbursement (T-35 / T-41's call).
5. **`PER_DAY_SLAB` writes one row per late instalment per run date** (delta accrual). The alternative, one row
   per instalment updated nightly, is impossible under A2; one row per instalment per week was considered and
   rejected because a missed night would shift every later row.
6. **A loan that closes before the run is never charged for a period that fell due while it was open**
   (rule 2 at run time). T-11's auto-close happens on the receipt that clears the balance, so such a loan owed
   nothing on the penalty date anyway except in the `MONTHLY_FLAT` case where it paid late inside the month and
   then closed; that penalty is forgone.
7. **Waiver is all-or-nothing per penalty** (rule 16) so that T-08's `DuesCalculator` rule 11 ("a charge with a
   reversing row is settled") stays correct. Partial waiver would need T-08 to subtract waiver amounts instead;
   not in this ticket.
8. **The per-role limit lives on `sn_core.roles`** as one nullable amount, edited on the T-24 role form. A
   per-permission limit column on `role_permission` was rejected as over-general for one use.
9. **No manual run endpoint** (rule 26). A `POST /api/penalties/run` behind `penalty.run` can be added later if the
   owner wants it; the body is idempotent so it would be safe.
10. **Job time 00:30 IST**; T-11 schedules its status job after it (01:00 suggested there). T-00's
    `RefreshTokenPurgeJob` runs at 02:30; no clash.
11. **Static menu entry** now; `menu_item` row when T-06 merges (as T-08 / T-09).
12. **`JobRunner` message on partial failure**: if `JobBody` cannot carry a message without changing T-00 code,
    the job logs the failed ids and the run stays SUCCESS with `rows_affected` = charges written; recorded in
    KNOWN_GAPS at build if so.
13. **Group rules are untested in legacy** (`be-gl`); the slab figures come from the code comment and method at
    `LoanPenaltyServiceImpl.java:153-175`, which T-32 already seeded as data.

## 15. Open questions

All five answered by the owner on 2026-12-11 (recorded for the build): 1 penalty rule's grace days; 2 panel groups
slab rows per instalment with an expander (section 9); 3 ADMIN only, unlimited; 4 `charged_on` = month end + grace;
5 cap base = the loan's `instalment_amount`.

1. **Which grace days?** `penalty_rule.grace_days` (as specified) or `loan_product.grace_days` (T-32 rule 7, also
   seeded 0)? Both exist; T-32 did not say which the job uses. Suggestion: the penalty rule's, and the product form
   hides the product-level field or labels it "grace before OVERDUE status" for T-11.
2. **Slab rows per day** (assumption 5): acceptable for the penalty list and the T-20 screen (a 60-day-late weekly
   instalment shows about 30 small rows), or should the list group them per instalment by default and show the
   rows in an expander? Suggestion: group per instalment in the panel (one line per instalment with Σ charged,
   paid, balance, status; rows on expand); the API stays per charge.
3. **Who waives, by default?** V15 grants `penalty.waive` to ADMIN only (unlimited). Should the owner want a
   "Branch manager" seed with a limit, that is a T-24 role the admin creates on the screen, not a migration.
   Suggestion: as specified.
4. **Penalty date for `MONTHLY_FLAT` when the grace is 0**: charged on the first run on or after the month end,
   so a business loan unpaid on 31 January is charged by the 1 February 00:30 run with `charged_on = 2026-01-31`.
   Legacy charged on the 31st 23:30 run. Same economic date; confirm the `charged_on` convention.
5. **Cap base for `MONTHLY_FLAT`** (`cap_percent_of_emi` × the loan's `instalment_amount`, a daily figure for
   business loans): keep, or define the base as the month's Σ `amount_due`? Suggestion: keep the simple rule and
   say so in the product form helper; the default products have no cap.
