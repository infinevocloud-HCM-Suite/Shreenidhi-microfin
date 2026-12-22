# T-11 — Loan status job (OVERDUE / NPA), auto-close, admin write-off, status history

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | B. Money (B4) |
| Loan type | Both (code in `ledger.status`; one job over `sn_business` and `sn_group`) |
| Branch | `feature/T-11-loan-status-write-off` (from `develop`) |
| PR | — |
| Depends on | T-08 (MERGED #50), T-10 (MERGED #56), T-32 (MERGED #29), T-07 (MERGED #24), T-03 (MERGED #26); decisions 6, D-05, D-06, A1, A2, A4 (all DECIDED) |
| Developer | — |
| Approved by / date | Owner, 2026-12-16 |

## 1. Requirement

Staff need to see at a glance which loans are behind and which are bad, and a loan that is fully paid must stop
being "active". Legacy has neither: business loans carry no overdue or NPA status at all, group loans only mark
single EMIs, and a loan is closed by a person pressing **Close**, with no balance check and no permission, so a
loan can be closed with money still owed and nobody can tell afterwards why.

T-11 builds four things in `ledger.status`:

1. **Status job.** Nightly (01:00 IST, after T-10's penalty job) it works out each open loan's **days past due
   (DPD)** and sets the loan to `ACTIVE`, `OVERDUE` or `NPA` from the day counts on the loan's product
   (decision D-05: `overdue_after_days`, `npa_after_days`, T-32). It also marks unpaid past-due instalments
   `OVERDUE` and reports any drift of `cached_outstanding` (database.md DB5).
2. **Auto-close** (decision 6). When a receipt (T-08) or a penalty waiver (T-10) brings the loan's outstanding to
   zero, the loan becomes `CLOSED` in the same transaction. There is no "Close" button.
3. **Write-off** (decision D-06). The only way to close a loan that still owes money: a user holding
   `loan.write_off` (seeded to ADMIN only) writes it off **with a comment**. The shortfall is recorded as one
   `WRITE_OFF` charge row and one `WRITE_OFF` journal entry (T-08 posting table), and the loan becomes `WRITTEN_OFF`.
4. **Status history.** Every status change, from the job, a receipt, a waiver or a write-off, writes one
   `loan_status_history` row, one `audit_log` row and a `LoanStatusChanged` event (A4). A **Loan status** page shows
   the loan's status, DPD, outstanding and history, and has the Write off button. T-20 embeds its panel later.

Users: the system (nightly job, auto-close); branch managers and agents (read status and history); admins (write-off);
T-22 dashboard and T-26 reports (read `status`, DPD and the history).

Not in this ticket: recovery after a write-off (a receipt on a `WRITTEN_OFF` loan) and undoing a write-off (later ticket,
KNOWN_GAPS); foreclosure (`FORECLOSED`, T-12); report buckets 1–30 / 31–60 / 61–90 / 90+ (T-26 reads DPD from this
ticket's `LoanStatusQueryService`); the dashboard cards (T-22); SMS on status change (T-48); the Collection screen
that embeds the panel (T-20); closure certificate (later, open-questions F1).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP` (`common.Money`); no interest is calculated in this ticket; balances change
only through the ledger (`JournalService`, `loan_charge` insert), never by editing an amount.

**Days past due**
1. **DPD of a loan on date D** = `D − min(due_date)` in days over the loan's instalments with
   `amount_due − paid_amount > 0` **and** `due_date < D`. No such instalment → DPD = 0. Charges (penalty, fee,
   bounce) never count towards DPD: a loan whose instalments are all paid but which still owes a penalty has DPD 0.
   (RBI practice: overdue is principal or interest past due.) DPD is computed, never stored.
2. **Thresholds** come from the loan's product **as it is today**, through `ProductCatalog.termsOf(productId)`:
   `overdueAfterDays` (≥ 1, default 1) and `npaAfterDays` (> overdue, default 90) (T-32 rule 7). The product's
   `grace_days` is **not** used by this ticket (it belongs to the penalty rule, T-10 question 1).
3. **Target status** (pure function `LoanStatusEvaluator.evaluate(current, dpd, outstanding, terms)`), for a loan whose
   current status is open (`ACTIVE`, `OVERDUE`, `NPA`):
   - outstanding (rule 6) = 0 → `CLOSED`;
   - else DPD ≥ `npaAfterDays` → `NPA`;
   - else current = `NPA` and DPD > 0 → stays `NPA` (**sticky NPA**: an NPA loan goes back to `ACTIVE` only when
     every past-due instalment is paid, DPD = 0; paying some arrears does not make it `OVERDUE`);
   - else DPD ≥ `overdueAfterDays` → `OVERDUE`;
   - else → `ACTIVE`.
   `CLOSED`, `FORECLOSED` and `WRITTEN_OFF` are final: the evaluator is never called for them and no code in this
   ticket moves a loan out of them. _(One exception since T-38: approving a receipt reversal reopens a `CLOSED`
   loan through `LoanStatusService.applyAfterReversal` and clears `closed_on`.)_
4. **Instalment cache.** In the same loan transaction as rule 3, every instalment with `due_date < D`, balance > 0
   and status `PENDING` or `PARTLY_PAID` becomes `OVERDUE` (`loan_installment` is the mutable cache, A2; T-08 rule 17
   already keeps `OVERDUE` until full payment). Nothing else on the instalment changes.
5. **One status change = one history row.** `loan_status_history`: `from_status`, `to_status`, `changed_at` = now
   (IST), `changed_by` = acting user (the system user `1` for the job), `reason` (≤ 500): job → `"DPD <n> (overdue
   after <o>, NPA after <p>)"`; auto-close → `"Fully paid by receipt <receipt number>"` or `"Fully paid after penalty
   waiver"`; write-off → the user's comment. `loan_account.status` and `status_changed_at` are set in the same
   transaction. No history row when the target equals the current status.

**Outstanding**
6. **Outstanding** = `Dues.maxCollectible` from T-08's `DuesCalculator` (instalment balances, past and future, plus open
   charge balances; WAIVER-reversed charges excluded). The status code calls `PostingSupport.computeCurrentDues`
   (made reachable from `ledger.status`, see section 6), so there is one definition of "owed".

**Auto-close (decision 6)**
7. A synchronous `@EventListener` on T-08's `ReceiptPosted` runs inside the posting transaction (the loan row is
   already locked by `PostingService`). It reloads the loan (same transaction), recomputes DPD and outstanding as of
   today, and applies rule 3. When the target is `CLOSED`: `closed_on` = the receipt's `receiptDate` (may be
   back-dated), `changed_by` = `recordedBy`. When the receipt only clears arrears (e.g. `OVERDUE` with DPD now 0) the
   loan goes to `ACTIVE` at once instead of waiting for the night.
8. The same listener on T-10's `PenaltyWaived`: a waiver of the last open penalty on a loan whose instalments are all
   paid closes it (`closed_on` = today, `changed_by` = the waiver's user).
9. A receipt or waiver never makes the status worse (the evaluator could only return the same or a better status after
   money in); the listener does not touch instalment statuses (T-08 already did).
10. The nightly job also closes any open loan whose outstanding is 0 (a safety net for migrated loans and for a
    missed listener), with `closed_on` = the date of its last receipt (or today when there is none) and reason
    `"Fully paid (status job)"`.

**Write-off (decision D-06)**
11. Action `loan.write_off` (BUTTON under `loan.status.view`, data scope applies). Flyway grants it to **ADMIN only**.
    No role names in code (CLAUDE.md rule 5).
12. Allowed only when the loan is `ACTIVE`, `OVERDUE` or `NPA` (else 409 `LOAN_NOT_OPEN`) and outstanding > 0
    (else 409 `NOTHING_OWED`: such a loan is closed by rule 10). No minimum DPD or status (decision D-06; owner 2026-12-16, question 2).
13. **Comment** required, trimmed, 10–500 characters (else 400 `WRITE_OFF_COMMENT_REQUIRED`). Stored on the charge
    (`reason`) and on the history row (`reason`).
14. **Confirmed amount.** The request carries `expectedTotal`, the total the user saw in the preview. If it differs
    from the total computed under the lock → 409 `WRITE_OFF_AMOUNT_CHANGED` (a receipt or penalty arrived in
    between); the screen reloads the preview.
15. **Split of the shortfall**, as of today, from the same `Dues`:
    - per unpaid instalment (past and future), T-08 rule 15 split: `interestUnpaid = interest_due − min(paid_amount,
      interest_due)`, `principalUnpaid = balance − interestUnpaid`;
    - `penaltyUnpaid` = Σ open balances of `PENALTY` and `BOUNCE` charges (the same group `DuesCalculator` treats as
      penalty);
    - `feeUnpaid` = Σ open balances of `PROCESSING_FEE` and `OTHER_FEE` charges;
    - `total = principalUnpaid + interestUnpaid + penaltyUnpaid + feeUnpaid` = outstanding (rule 6), checked, else
      `IllegalStateException` and rollback.
16. **What is written**, in one transaction, loan row locked first (`lockById`, T-10 lock order):
    - one `loan_charge`: `charge_type = WRITE_OFF`, `amount = −total` (negative, like WAIVER and REBATE),
      `installment_id = NULL`, `period_key = NULL`, `reverses_charge_id = NULL`, `reason` = comment,
      `approved_by` = acting user, `charged_on` = today. `PostingSupport.loadOpenCharges` reads only positive charges,
      so the row never shows as a due;
    - one journal entry, `entry_type = WRITE_OFF`, `entry_date` = today, source `loan_charge` / the row's id,
      narration = comment, lines exactly as T-08's posting table (zero lines omitted):
      Dr `WRITE_OFF_EXPENSE` principalUnpaid · Dr `UNEARNED_INTEREST` interestUnpaid · Dr `PENALTY_INCOME`
      penaltyUnpaid · Dr `FEE_INCOME` feeUnpaid / Cr `LOAN_RECEIVABLE` principalUnpaid + interestUnpaid ·
      Cr `PENALTY_RECEIVABLE` penaltyUnpaid · Cr `FEE_RECEIVABLE` feeUnpaid;
    - loan: `status = WRITTEN_OFF`, `status_changed_at` = now, `closed_on` = today, `cached_outstanding = 0` (the
      receivable is now zero in the book);
    - history row (rule 5) and the `LoanWrittenOff` and `LoanStatusChanged` events (rule 18).
    Instalment and charge rows are not changed. No back-dating: the write-off date is always today.
17. A `WRITTEN_OFF` loan is not open, so T-08 posting (`LOAN_NOT_OPEN`), T-10 penalty job and waiver already refuse it.

**Events and audit (A4)**
18. `LoanStatusChanged(loanType, loanId, fromStatus, toStatus, changedOn, changedBy, reason, dpd)` is published for every
    change. `LoanStatusAuditListener` writes one `audit_log` row: `sn_business|sn_group`, table `loan_account`,
    `AuditAction.STATUS`, before `{status}`, after `{status, dpd, reason}`. `LoanWrittenOff(loanType, loanId,
    chargeId, journalEntryId, principal, interest, penalty, fee, total, comment, userId)` adds one row: table
    `loan_charge`, `AuditAction.POST`, after = the event. No outbox rows (no outside consumer yet; T-48 adds SMS).

**Reading**
19. `loan.status.view` (SCREEN, scope applies) reads the status panel and history. Out of scope or unknown loan → 404
    (T-10 rule 15 pattern). The loan type comes from the caller's workspace (`CurrentUser`).
20. History is newest first, all rows (a loan has few changes; no paging).

**Job**
21. `LoanStatusJob` runs at **01:00 IST** (`@Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")`) through
    `JobRunner.runOnce("loan-status", today, body)`; run date D = today. Order in the night: T-36 cover end 00:15,
    T-10 penalties 00:30, T-11 status 01:00, T-04 token purge 02:30.
22. Per schema (`BUSINESS`, then `GROUP`): page open loans (`status IN ('ACTIVE','OVERDUE','NPA')`) by `id`, 500 at a
    time; each loan in its own `REQUIRES_NEW` transaction: `lockById`, re-check open, compute DPD and outstanding,
    rule 4 then rule 3. A failure on one loan is logged (loan id only, no PII) and the run goes on (KNOWN_GAPS 28:
    the run stays `SUCCESS`, rows = status changes). A missed night catches up by itself: the job evaluates "as of
    today", so a loan goes straight to its current status (no history row for the skipped days).
23. **Drift check** (DB5), after the loop, read-only: per schema one SQL compares `cached_outstanding` of open loans
    with Σ instalment balances + Σ open positive charge balances; mismatches are logged at WARN as
    `"cached_outstanding drift: <n> loans: <ids, max 50>"`. No repair in this ticket (the next receipt rewrites it).

## 3. Legacy behaviour (reference)

`P` = `src/main/java/sreenidhi/microfinanceSystem`. Group rules from `be-gl` / `fe-gl` are **untested in legacy**.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| L1 | One `LoanStatus` enum for both types: APPLIED, ACTIVE, COMPLETED, CLOSED, FORECLOSED, REJECTED; no OVERDUE, NPA or written-off state | `be-main/src/main/java/sreenidhi/microfinanceSystem/enumuration/LoanStatus.java:5-10` | Changed: T-07 enum `ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED, WRITTEN_OFF` (application states live in the stage engine, T-47) |
| L2 | Business close `PUT /api/loan-schedule/{id}/close`: no `@PreAuthorize`, `updatedBy` hard-coded `0L` | `be-main/src/main/java/sreenidhi/microfinanceSystem/controller/collection/LoanScheduleController.java:68-76` | No: there is no close endpoint; close is automatic (rules 7–10) |
| L3 | Business close service checks only "already CLOSED"; no balance, penalty or tenure check; sets CLOSED; ends the agent assignment (`LOAN_CLOSED`, today IST); no closed date, closed by or remarks | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/collection/LoanScheduleServiceImpl.java:245-257` | No (D-06): a balance can only be closed by write-off with a comment; `closed_on`, history row and audit always written. Agent link: T-36 sweep, incl. `WRITTEN_OFF` (question 4) |
| L4 | Business close UI: "Foreclose Loan" button in the EMI calendar dialog, `window.confirm`, then `PUT /close`; its balance check reads fields the DTO does not have, so it always passes | `fe-main/src/components/collections/EMICalendar.jsx:596-663, 627-657, 860-868`; `be-main/src/main/java/sreenidhi/microfinanceSystem/dto/collection/LoanScheduleDTO.java:13-37` | No: removed; Write off dialog with server-side checks (section 9) |
| L5 | Group close (**GET** `/api/member-loans/{id}/close`, no `@PreAuthorize`): only COMPLETED loans; sets CLOSED, `closedDate`, `closedBy` = JWT user; no remarks | `be-gl/src/main/java/sreenidhi/microfinanceSystem/controller/groupLoans/MemberLoanController.java:98-102`; `be-gl/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/groupLoans/MemberLoanServiceImpl.java:443-457` | Changed: no separate manual close after "completed"; zero balance closes at once (decision 6, F1) |
| L6 | Group auto-complete: after each collection, when no EMI is other than PAID → loan COMPLETED, stage "COMPLETED" | `be-gl/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/groupLoans/LoanCollectionServiceImpl.java:340-355` | Changed: → `CLOSED` directly, on outstanding (incl. charges) = 0 (rule 7) |
| L7 | Group close button only when COMPLETED, permission `close-member-loan-application` (Admin, Manager); dialog says irreversible | `fe-gl/src/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/ViewFullLoanDetailsModal.jsx:276-283, 1357-1383`; `be-main/src/main/java/sreenidhi/microfinanceSystem/config/AdminInitializer.java:222, 303, 343` | No (no manual close) |
| L8 | Nightly group job 23:55 (no time zone): EMIs PENDING / PARTIAL with due date < today → DUE, then penalty | `be-main/src/main/java/sreenidhi/microfinanceSystem/Scheduler/LoanEmiScheduler/EmiDueAndPenaltyScheduler.java:37-70` | Kept in spirit: instalment → `OVERDUE` when `due_date < D` (rule 4), 01:00 IST, both types |
| L9 | Group DPD = days from due date to today | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/groupLoans/LoanPenaltyServiceImpl.java:36-108` | Kept: DPD from the oldest unpaid past-due instalment (rule 1) |
| L10 | Business "overdue" never stored; computed as `dailyEmi × days to yesterday − emiPaid` (after end date: total − paid); four different formulas across dashboard, loan report, scheduled overdue report and the EMI calendar label | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/collection/CollectionDueCalculator.java:64-100`; `…/dashboard/AdminDashboardServiceImpl.java:160-165`; `…/service/impl/ReportServiceImpl.java:64-74`; `…/reportScheduler/BusinessReportGenerator.java:362-385` | Changed: one DPD from the instalment rows; `LoanStatusQueryService.dpdOf` for T-22 / T-26 |
| L11 | Browser health labels: Completed (outstanding ≤ 0), On Track (arrears ≤ ½ EMI), Behind Schedule (≤ 7 EMIs), else "Overdue · At Risk" | `fe-gl/src/components/collections/EMICalendar.jsx:564-577` | No: replaced by the stored status and DPD (N5) |
| L12 | Business day status set by hand between OVER_DUE and PAID (`POST /collections/status`, ADMIN / APPROVAL_MANAGER / AGENT) | `be-main/src/main/java/sreenidhi/microfinanceSystem/controller/collection/PaymentCollectionController.java:231-239`; `fe-main/src/components/collections/EMIEditDialog.jsx:16` | No: status is never edited by hand (assumption 4) |
| L13 | Write-off / bad debt: **not found** in any of the four folders; only penalty waivers and the foreclosure rebate | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/collection/PenaltyServiceImpl.java:474-506`; `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/groupLoans/LoanForeclosureServiceImpl.java:209-291` | New (D-06) |
| L14 | Loan status history: **not found** (no table; business uses `updateDate` as close date) | `be-main/src/main/resources/db/migration/V1__R-00a_baseline.sql`; `be-main/src/main/java/sreenidhi/microfinanceSystem/model/collection/LoanSchedule.java:96` | New: `loan_status_history` + `audit_log` |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | No OVERDUE / NPA status | Nightly status from DPD and the product's day counts | D-05, N5, H8, K2 |
| D2 | Business loan closed by hand, any balance, no permission, no who / when / why (L2–L4) | No close button; auto-close at zero; a balance closes only by write-off with a comment and `loan.write_off` | Decision 6, D-06, F2 |
| D3 | Group COMPLETED then manual CLOSED (L5–L7) | `CLOSED` at once when outstanding is 0 | Decision 6, F1 |
| D4 | Group "completed" ignores penalties; an EMI paid early (ADVANCE) can block completion | Outstanding includes open charges; status from balances, not EMI flags | One definition of owed (T-08 `Dues`) |
| D5 | Group DUE job at 23:55 with no time zone | 01:00 IST through `JobRunner` (once per date, catch-up) | T-00 job rule, T-10 order |
| D6 | Four overdue formulas (L10) | One DPD | Consistent reports (T-26) |
| D7 | Day status editable by hand (L12) | Status only from money and the job | Audit; A2 |
| D8 | No status history | History row + audit row + event per change | Architecture audit_log, A4 |
| D9 | Business close ends the agent link inside the close service | T-36 nightly sweep (CLOSED/FORECLOSED); `WRITTEN_OFF` added to that sweep by T-36 (question 4) | `ledger` may not call `business` |

## 5. Database

No table or column changes: T-07 already created `loan_account.status` (`ACTIVE, OVERDUE, NPA, CLOSED, FORECLOSED,
WRITTEN_OFF`), `closed_on`, `status_changed_at`, `loan_status_history` (on the `sn_app` mutable allowlist,
`AppGrantsFlywayCallback`), `loan_charge.charge_type = WRITE_OFF`; T-08 the `WRITE_OFF` journal type and account
`5010 Write-off expense`; T-32 `loan_product.overdue_after_days` / `npa_after_days`.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Rows | `loan.status.view` (SCREEN), `loan.write_off` (BUTTON, parent `loan.status.view`) |
| `sn_core.role_permission` | Rows | ADMIN → both, scope `ALL` |
| `sn_core.menu_item` | Row | `loan-status` under group `collection`, path `/app/loans/status`, sort 403 |
| `sn_{business,group}.loan_account` | Written | `status`, `status_changed_at`, `closed_on`, `cached_outstanding` (write-off only) |
| `sn_{business,group}.loan_installment` | Written | `status` → `OVERDUE` (rule 4) |
| `sn_{business,group}.loan_status_history` | Inserted | one row per change |
| `sn_{business,group}.loan_charge` | Inserted | `WRITE_OFF` row (rule 16) |
| `sn_{business,group}.journal_entry` / `journal_line` | Inserted | `WRITE_OFF` entry |
| `sn_core.audit_log` | Inserted | rule 18 |
| `sn_core.job_run_log` | Inserted | job `loan-status` |

```sql
-- backend/src/main/resources/db/migration/V18__T-11_loan_status_write_off_permissions.sql
-- T-11: loan status and write-off permissions, ADMIN grants, menu item. No table changes.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('loan.status.view', 'SCREEN', NULL, 'Loan status: status, days past due and history', 'BOTH', 550, 1, @now, 1);

SET @status_view = (SELECT id FROM sn_core.permission WHERE code = 'loan.status.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('loan.write_off', 'BUTTON', @status_view, 'Write off a loan with money still owed (with a comment)', 'BOTH', 551, 1, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('loan.status.view', 'loan.write_off')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'loan-status', 'ITEM', g.id, 'menu.loan-status', 'Loan status', '/app/loans/status', 'report', p.id, 'BOTH', 403, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'loan.status.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'loan-status');
```

Rollback SQL in section 12. Data from legacy: N/A — no migration in this ticket. The migration tickets (T-13 / T-14)
load legacy loans as `ACTIVE` (or `CLOSED` for closed ones) and the first status job run sets OVERDUE / NPA; a legacy
loan closed with a balance comes in as `WRITTEN_OFF` with a comment "Closed in legacy with balance" (their decision,
noted here so they do not invent another state).

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields / role |
|---|---|---|---|
| `LoanStatusEvaluator` | `ledger.status` | New | pure: `evaluate(LoanStatus current, int dpd, BigDecimal outstanding, StatusTerms terms) → LoanStatus`; `dpd(List<InstalmentBalance>, LocalDate asOf) → int` |
| `StatusTerms` | `ledger.status` | New | record `(int overdueAfterDays, int npaAfterDays)` from `ProductCatalog.termsOf` |
| `LoanStatusService` | `ledger.status` | New | `applyAfterMoney(loanType, loanId, closedOn, userId, reason)` (listeners), `evaluateLoan(loanType, loanId, runDate)` (`REQUIRES_NEW`, job), `changeStatus(...)` (private: account fields + history + event) |
| `LoanStatusJob` | `ledger.status` | New | `@Scheduled` 01:00 IST, `JOB_NAME = "loan-status"`, paging, drift check |
| `LoanStatusListener` | `ledger.status` | New | `@EventListener` on `ReceiptPosted`, `PenaltyWaived` |
| `LoanStatusAuditListener` | `ledger.status` | New | `@EventListener` on `LoanStatusChanged`, `LoanWrittenOff` |
| `WriteOffService` | `ledger.status` | New | `preview(loanType, loanId, user)`, `writeOff(loanType, loanId, WriteOffRequest, user)` |
| `WriteOffCalculator` | `ledger.status` | New | pure: `split(Dues) → WriteOffSplit(principal, interest, penalty, fee, total)` |
| `LoanStatusQueryService` | `ledger.status` | New | `panel(loanType, loanId, user)`; `dpdOf(loanType, loanId, asOf)` for T-22 / T-26 |
| `LoanStatusChanged`, `LoanWrittenOff` | `ledger.status` | New | event records (rule 18) |
| `LoanStatusPermissions` | `ledger.status` | New | `LOAN_STATUS_VIEW = "loan.status.view"`, `LOAN_WRITE_OFF = "loan.write_off"` |
| `LoanStatusException` | `ledger.status` | New | codes `LOAN_NOT_OPEN`, `NOTHING_OWED`, `WRITE_OFF_COMMENT_REQUIRED`, `WRITE_OFF_AMOUNT_CHANGED` |
| `LoanScopeGuard` | `ledger` | New (extracted) | `resolveScope(user, permission)`, `assertLoanInScope(scope, loanType, loan, today)` moved from `PenaltyQueryService` (which now delegates; no behaviour change) so `ledger.status` does not copy them |
| `PostingSupport.computeCurrentDues` | `ledger.posting` | Changed (visibility) | `public` (was package-private), so the status code uses T-08's one definition of dues |
| `LoanAccountRepository` | `ledger.domain` | Changed | `findIdsByStatusInAndIdGreaterThanOrderById(statuses, afterId, Pageable)` (per schema) |
| `LoanStatusHistoryRepository` | `ledger.domain` | Changed | `findByLoanIdOrderByChangedAtDescIdDesc(loanId)` |
| `api.StatusPanelResponse` | `ledger.status.api` | New | `loanId, loanNumber, borrowerName, branchName, productName, status, statusSince, dpd, overdueAfterDays, npaAfterDays, outstanding, closedOn, canWriteOff, history[]` |
| `api.StatusHistoryRow` | `ledger.status.api` | New | `fromStatus, toStatus, changedAt, changedByName, reason` |
| `api.WriteOffPreview` | `ledger.status.api` | New | `loanId, loanNumber, status, dpd, principal, interest, penalty, fee, total, asOf` |
| `api.WriteOffRequest` | `ledger.status.api` | New | `comment` (trimmed and checked 10–500 by the service → 400 `WRITE_OFF_COMMENT_REQUIRED`, rule 13), `expectedTotal` (required, scale 2; checked in the service after the action check → 400 `VALIDATION_FAILED`) |
| `api.WriteOffResponse` | `ledger.status.api` | New | `loanId, status, closedOn, chargeId, journalEntryId, principal, interest, penalty, fee, total, writtenOffByName` |

No `ledger` class imports `business` or `group`. T-36 (business) may listen to `LoanStatusChanged` to end the agent
link on `CLOSED` / `WRITTEN_OFF` (later); T-36 ends `WRITTEN_OFF` links in its nightly sweep (question 4).

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans/{loanId}/status` | `loan.status.view` (scoped) | — | 200 `StatusPanelResponse` (`canWriteOff` = caller holds `loan.write_off` in scope and the loan is open with outstanding > 0) | 404 unknown / out of scope |
| GET | `/api/loans/{loanId}/write-off/preview` | `loan.write_off` (scoped) | — | 200 `WriteOffPreview` (writes nothing) | 404; 409 `LOAN_NOT_OPEN`, `NOTHING_OWED` |
| POST | `/api/loans/{loanId}/write-off` | `loan.write_off` (scoped) | `WriteOffRequest` | 201 `WriteOffResponse` | 400 `WRITE_OFF_COMMENT_REQUIRED` / validation; 404; 409 `LOAN_NOT_OPEN`, `NOTHING_OWED`, `WRITE_OFF_AMOUNT_CHANGED` |

Acting user and loan type come from `CurrentUser`, never from the payload. The loan number search on the page reuses
T-08's `GET /api/loans/by-number` (`collection.view`); without it the page takes `?loanId=` (as T-10's page).
Controller: `ledger.status.api.LoanStatusController`. Errors use the T-00 problem format.

## 8. Service logic

**`LoanStatusService.evaluateLoan(loanType, loanId, D)`** — `@Transactional(REQUIRES_NEW)`, used by the job
1. `repos = ledgerRepositories.forType(loanType)`; `loan = repos.accounts().lockById(loanId)`; absent or not open → return 0.
2. `insts = repos.installments().findByLoanIdAndStatusNotOrderBySeqNo(loanId, PAID)`.
3. Rule 4: for each inst with `due_date < D`, balance > 0, status `PENDING|PARTLY_PAID` → `OVERDUE`; save.
4. `dues = PostingSupport.computeCurrentDues(repos, loanId, D)`; `dpd = LoanStatusEvaluator.dpd(dues.instalments(), D)`;
   `terms = StatusTerms.of(productCatalog.termsOf(loan.productId))`.
5. `target = evaluate(loan.status, dpd, dues.maxCollectible, terms)`. Equal → return 0.
6. `closedOn` (only for `CLOSED`) = latest `receipt_date` of the loan's posted receipts, else D.
7. `changeStatus(loan, target, closedOn, SYSTEM_USER, reasonFor(target, dpd, terms), dpd)` → return 1.

**`changeStatus(loan, target, closedOn, userId, reason, dpd)`** (private, caller holds the lock)
1. `from = loan.status`; `loan.status = target`; `loan.statusChangedAt = now`; `CLOSED`/`WRITTEN_OFF` → `loan.closedOn = closedOn`.
2. Insert `loan_status_history(from, target, now, userId, reason)`.
3. Publish `LoanStatusChanged` → audit row in the same transaction.

**`LoanStatusListener.onReceiptPosted(e)`** — runs inside `PostingService.postReceipt`'s transaction
1. `loan = repos.accounts().findById(e.loanId)` (already locked by the poster; same transaction).
2. `today = AppTime.today(clock)`; steps 4–5 above with `D = today` (no instalment marking).
3. Target `CLOSED` → `changeStatus(..., closedOn = e.receiptDate, userId = e.recordedBy, reason = "Fully paid by receipt "
   + e.receiptNumber)`. Other better target → `changeStatus(..., reason = "Arrears paid by receipt <no>; DPD <n>")`.
   An exception here rolls the receipt back: closing is part of posting (decision 6).
4. `onPenaltyWaived(e)`: the same with `closedOn = today`, `userId = e.waivedBy`, reason `"Fully paid after penalty waiver"`.

**`WriteOffService.preview`** — `@Transactional(readOnly = true)`
1. Scope `LoanScopeGuard.resolveScope(user, LOAN_WRITE_OFF)`; load the loan (no lock); scope check → 404.
2. Open check (409), `dues = computeCurrentDues(today)`, `split = WriteOffCalculator.split(dues)`; total 0 → 409 `NOTHING_OWED`.
3. Return `WriteOffPreview`.

**`WriteOffService.writeOff`** — `@Transactional`
1. Resolve scope; **`lockById` first** (T-10 lock order), then scope check → 404.
2. Open check → 409 `LOAN_NOT_OPEN`. Comment trim + length → 400.
3. `dues`, `split`; `total = 0` → 409 `NOTHING_OWED`; `total ≠ expectedTotal` → 409 `WRITE_OFF_AMOUNT_CHANGED`
   (body carries the new total as `currentTotal`).
4. Insert the `WRITE_OFF` charge (rule 16), `saveAndFlush`.
5. `journalService.post(loanType, JournalEntryRequest(WRITE_OFF, today, loanId, "loan_charge", chargeId, comment, …, lines))`.
6. `loan.cachedOutstanding = 0`; `changeStatus(loan, WRITTEN_OFF, today, user.userId(), comment, dpd)`.
7. Publish `LoanWrittenOff`; return `WriteOffResponse`.

**`LoanStatusJob.run()`** — `JobRunner.runOnce("loan-status", today, body)`; body: for each loan type, page ids
(rule 22) and call `evaluateLoan` per id inside try/catch; sum changes; then the drift query (rule 23); return the sum.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/status/LoanStatusPage.tsx`, `LoanStatusPanel.tsx` (exported for T-20), `WriteOffDialog.tsx`, `LoanStatusChip.tsx` (shared chip: ACTIVE green, OVERDUE amber, NPA red, CLOSED grey, FORECLOSED grey, WRITTEN_OFF dark red), `useLoanStatus.ts`, `loanStatusApi.ts`; i18n keys in namespace `ledger` (`status.*`, `writeOff.*`) for every language folder |
| Route + required action | `/app/loans/status` (`?loanId=` when the caller lacks `collection.view`), `loan.status.view`; `app/appRoutes.ts` |
| Menu entry | `menu_item` `loan-status` (V18), group Collection, desktop and phone (not on the phone bar) |
| Layout | Loan-number search (as Penalties page) → header: number, borrower, branch, product, `LoanStatusChip`, "since <date>", DPD with the product thresholds ("DPD 34 · overdue after 1 · NPA after 90"), outstanding, closed on → history table (When, From → To chips, By, Reason; newest first; reason wraps) → **Write off** button (only when `canWriteOff`) |
| Write-off dialog | Loads the preview: principal, interest, penalty, fee, **total** (read-only, money as text from the server); warning "This closes the loan as WRITTEN_OFF. It cannot be undone here."; comment (10–500, counter); checkbox "I have checked the amount"; Confirm disabled until both; sends `expectedTotal`; `WRITE_OFF_AMOUNT_CHANGED` → reloads the preview and shows "The amount changed; check it again"; other server errors stay in the dialog; success closes it and reloads the panel |
| Phone | Header stacks; history collapses to When / To / Reason; dialog full-screen |
| Replaces legacy screens | The Close button of the business loan schedule / loan detail and of the group member-loan screen (`fe-main/src/components/collections/EMICalendar.jsx:596-663`; `fe-gl/.../ViewFullLoanDetailsModal.jsx:1357-1383`) |

## 10. Edge cases

- Receipt that pays exactly the outstanding: loan `CLOSED` in the same transaction, `closed_on` = receipt date; a second
  receipt → T-08 `LOAN_NOT_OPEN`.
- Back-dated receipt that clears the balance: `closed_on` = the back-dated receipt date; `status_changed_at` = now.
- All instalments paid, one penalty open: DPD 0, status `ACTIVE` (not overdue); waiving that penalty closes the loan.
- Loan `NPA` (DPD 120), receipt clears 100 days of arrears (DPD 20): stays `NPA` (sticky); the next receipt that clears
  the rest → `ACTIVE` at once.
- `OVERDUE` loan, receipt clears all arrears: `ACTIVE` at once (no wait for the night).
- Admin lowers `npa_after_days` on the product from 90 to 60: the next job run moves loans with DPD 60–89 to `NPA`
  (thresholds are read as today, assumption 1).
- Job missed for 3 nights: the next run evaluates as of today; one history row per loan whose status changed.
- Daily business loan, today's instalment unpaid at 01:00: not past due yet (`due_date < D` is false for today); yesterday's
  unpaid one gives DPD 1 → `OVERDUE` with the default `overdue_after_days = 1`.
- Write-off while a receipt is being posted: the second to lock waits; if the receipt went first, the write-off gets
  `WRITE_OFF_AMOUNT_CHANGED` (or `NOTHING_OWED` / `LOAN_NOT_OPEN` if it closed the loan).
- Write-off of a loan with only future instalments unpaid (DPD 0): allowed (no DPD minimum, question 2); the
  unearned interest of those instalments is reversed (Dr `UNEARNED_INTEREST`), not booked as expense.
- Double click on Confirm: the second request finds the loan `WRITTEN_OFF` → 409 `LOAN_NOT_OPEN`; the dialog shows the
  result of the first.
- Loan with a migrated `penalty_start_date`: no effect on DPD.
- Group loan: the same rules; DPD from its weekly / fortnightly / monthly due dates.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LoanStatusEvaluator.dpd` | instalments due D−5 (unpaid), D−2 (unpaid), D (unpaid) → 5; all paid → 0; only future unpaid → 0 |
| U2 | `dpd` | partly paid instalment due D−3 with balance 0.01 → 3; paid exactly → skipped |
| U3 | `evaluate` | ACTIVE, dpd 0, outstanding > 0 → ACTIVE; dpd 1 (overdue 1) → OVERDUE; dpd 90 (NPA 90) → NPA |
| U4 | `evaluate` | NPA, dpd 20 → NPA (sticky); NPA, dpd 0 → ACTIVE; OVERDUE, dpd 0 → ACTIVE |
| U5 | `evaluate` | any open status, outstanding 0 → CLOSED; thresholds 3 / 30: dpd 2 → ACTIVE, 3 → OVERDUE, 30 → NPA |
| U6 | `WriteOffCalculator.split` | 2 unpaid instalments (one partly paid into interest), 1 penalty, 1 bounce, 1 fee → exact split; Σ = maxCollectible; scale 2 |
| U7 | `split` | partly paid beyond interest (principal partly paid) → `interestUnpaid` 0 for that row |
| U8 | `LoanStatusService` reason text | job / receipt / waiver reasons as rule 5, ≤ 500 chars |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Job on D with business loan, instalment D−1 unpaid | system | loan `OVERDUE`, instalment `OVERDUE`, 1 history row (changed_by 1, reason "DPD 1 …"), 1 audit `STATUS` row, `job_run_log` SUCCESS rows 1 |
| I2 | Job, loan DPD 90 | system | `NPA`; run again same date → `JobRunner` skips, no new rows |
| I3 | Job, NPA loan after receipts leave DPD 10 | system | stays `NPA`, no history row |
| I4 | Group loan, weekly schedule, DPD 8 with product overdue 7 | system | `OVERDUE` in `sn_group` |
| I5 | Job with one loan whose product lookup throws | system | that loan skipped and logged, others updated, run SUCCESS |
| I6 | Job: open loan with outstanding 0 (inserted by fixture) | system | `CLOSED`, `closed_on` = last receipt date |
| I7 | Drift check: fixture sets wrong `cached_outstanding` | system | WARN log names the loan id; value unchanged |
| I8 | `POST /api/loans/{id}/receipts` paying the full outstanding | `collection.record` | 201; loan `CLOSED` in the same transaction, `closed_on` = receipt date, history `changed_by` = recorder |
| I9 | Receipt clears arrears of an OVERDUE loan, more instalments in future | `collection.record` | loan `ACTIVE`, history reason names the receipt |
| I10 | Receipt on an NPA loan clearing part of the arrears | `collection.record` | stays `NPA` |
| I11 | Waive the last penalty of a fully paid loan | `penalty.waive` | loan `CLOSED`, `closed_on` = today |
| I12 | Listener failure (forced) during receipt | `collection.record` | receipt rolled back (no receipt, no allocation, no journal) |
| I13 | `GET /status` | `loan.status.view` ALL | panel with DPD, thresholds, outstanding, history newest first, `canWriteOff` false without `loan.write_off` |
| I14 | `GET /status` out of BRANCH scope | `loan.status.view` BRANCH | 404 |
| I15 | `GET /write-off/preview` | ADMIN | split as U6; writes nothing |
| I16 | `POST /write-off` | ADMIN | 201; one `WRITE_OFF` charge `amount = −total`; journal entry balanced with lines as rule 16; loan `WRITTEN_OFF`, `closed_on` today, `cached_outstanding` 0; history reason = comment; audit `STATUS` + `POST` rows; trial balance: receivables of the loan net 0 |
| I17 | `POST /write-off` with stale `expectedTotal` | ADMIN | 409 `WRITE_OFF_AMOUNT_CHANGED`, nothing written |
| I18 | `POST /write-off` comment 9 chars / blank | ADMIN | 400 `WRITE_OFF_COMMENT_REQUIRED` |
| I19 | `POST /write-off` on CLOSED loan; on loan with 0 outstanding but still ACTIVE | ADMIN | 409 `LOAN_NOT_OPEN`; 409 `NOTHING_OWED` |
| I20 | After write-off: receipt, penalty job, waive | various | `LOAN_NOT_OPEN` / not charged / `LOAN_NOT_OPEN` |
| I21 | Concurrent write-off and receipt on one loan (two threads) | ADMIN + `collection.record` | exactly one succeeds as specified in section 10; journal balanced |
| I22 | 403 per endpoint: `GET /status` without `loan.status.view`; preview and POST without `loan.write_off` | user lacking the action | 403 |
| I23 | V18 | migrate | permissions, ADMIN grants and menu item present once; re-run safe (`NOT EXISTS`) |
| I24 | `PenaltyQueryService` after `LoanScopeGuard` extraction | T-10 integration tests | unchanged results (run T-10's suite) |

**Playwright (`frontend/e2e/T-11-loan-status.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin | Open Loan status, search an OVERDUE loan | chip OVERDUE, DPD and thresholds shown, history rows, Write off visible |
| P2 | user with `loan.status.view` only | open the same loan | no Write off button |
| P3 | admin | Write off → dialog shows split and total; Confirm disabled until comment ≥ 10 and checkbox | then Confirm → chip WRITTEN_OFF, history row with the comment, button gone |
| P4 | admin | server answers `WRITE_OFF_AMOUNT_CHANGED` (route mock) | preview reloads with the new total and the message, dialog stays open |
| P5 | user without `collection.view` | `/app/loans/status?loanId=…` | panel loads without the search box |
| P6 | phone viewport | open panel and dialog | collapsed history columns; full-screen dialog |
| P7 | user without `loan.status.view` | go to `/app/loans/status` | not in menu; route shows the no-access page |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On a copy of migrated data (after T-13/T-14), run the job once | count of OVERDUE / NPA loans looks plausible to the owner (no legacy figure to reconcile against: legacy has no such status) |

## 12. Rollback

Code: revert the PR. DB:
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'loan-status';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('loan.write_off', 'loan.status.view');
DELETE FROM sn_core.permission WHERE code = 'loan.write_off';
DELETE FROM sn_core.permission WHERE code = 'loan.status.view';
DELETE FROM sn_core.flyway_schema_history WHERE version = '18';
```
Data impact: status values, history rows, `WRITE_OFF` charges and journal entries written while the code ran stay
(immutable money rows, A2). Loans the job moved to OVERDUE / NPA can be set back to `ACTIVE` by a one-off script
approved by the owner; written-off loans stay written off (a reversal needs T-38-style reversing entries).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (V18 rows; who writes `loan_status_history`, `closed_on`)  - [ ] `docs/base/api.md` (3 endpoints)
- [ ] `docs/base/screens.md` (Loan status)  - [ ] `docs/architecture.md` (`ledger.status`; status job and write-off rows marked _(T-11)_)
- [ ] `docs/KNOWN_GAPS.md` (recovery after write-off and undo of a write-off)

## 14. Assumptions

1. Thresholds are read from the product **as it is today**, not frozen on the loan: overdue / NPA is a classification
   policy, and a policy change should apply to every loan (unlike the rate or penalty, which are contract terms).
2. DPD counts instalments only, not penalties or fees (rule 1).
3. Sticky NPA (rule 3) follows the RBI upgrade rule (an NPA becomes standard only when all arrears are paid). Confirm
   with the compliance adviser (architecture A6).
4. The nightly job, a receipt and a waiver are the only things that move status; there is no "Change status" button.
5. `closed_on` of an auto-close is the receipt date; of a write-off, today.
6. One `WRITE_OFF` charge row per loan for the whole shortfall (not one per instalment); the split lives in the journal lines.
7. `cached_outstanding` is set to 0 on write-off (the book receivable is zero; lists show 0).
8. `BOUNCE` charges are written off against the penalty accounts (same group as `DuesCalculator`); T-38 may move them.
9. The drift check only logs (database.md DB5 "alerts on drift"); repair is left to the next receipt.
10. The menu entry sits under Collection next to Penalties; T-20 later embeds `LoanStatusPanel` in the Collection screen.
11. The extraction of `LoanScopeGuard` from `PenaltyQueryService` and making `PostingSupport.computeCurrentDues` public are
    the only changes to T-08 / T-10 code.

## 15. Open questions

All five answered by the owner on 2026-12-16 (suggestions taken): 1 seed to ADMIN only, no lock on granting;
2 no minimum DPD or status for write-off; 3 sticky NPA kept; 4 T-36 adds `WRITTEN_OFF` to its nightly closed-loan
sweep during its build (T-11 unchanged); 5 job at 01:00 IST.

1. **Write-off seed**: ADMIN only (as decision D-06). Should the permission also be **un-grantable** to other roles in the
   Roles screen (T-24), or is "seeded to ADMIN, admins decide" enough? Suggestion: enough; the Roles screen shows it like
   any button.
2. **Minimum DPD for write-off?** Decision D-06 names none. Suggestion: none in code; the comment carries the reason.
   Alternative: only `NPA` loans can be written off.
3. **Sticky NPA** (rule 3): keep (suggested, RBI rule), or let NPA fall back to OVERDUE when DPD drops below the NPA days?
4. **Agent link on close / write-off**: T-36 (in build) ends links of `CLOSED` / `FORECLOSED` loans in its nightly sweep
   but not `WRITTEN_OFF`. Suggestion: T-36 adds `WRITTEN_OFF` to that sweep during its build (one-word change), and later
   listens to `LoanStatusChanged` instead; otherwise logged in KNOWN_GAPS.
5. **Job time 01:00 IST** after the penalty job (T-10 suggestion). OK?
