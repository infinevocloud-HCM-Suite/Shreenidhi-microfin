# T-26 — Reports, Report Schedules, Download Log, Branded Exports, and Scheduled Mail

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans (C8) — `docs/order-of-work.md` |
| Loan type | Both (`BUSINESS` and `GROUP`) |
| Branch | `feature/T-26-reports` (from `develop`) |
| PR | #… |
| Depends on | `T-08` (MERGED #50), `T-11` (MERGED #66), `T-36` (MERGED #59), `T-21` (MERGED #91), `T-54` (MERGED #100); decisions `A3`, `A6` (**DECIDED**); open questions `K2`, `K3`, `K4` (§15, open for owner approval) |
| Size | **XL (18 days)** |
| Approved by / date | |

> **Tables already exist from `T-54` (`V26__T-54_remaining_target_tables.sql`).**
> `sn_core.report_schedule` and `sn_core.report_download_log` were created in `T-54` (`MUTABLE_TABLES` and
> `IMMUTABLE_TABLES` in `AppGrantsFlywayCallback`). `T-26`'s own Flyway script (`V27`) contains only permissions,
> `ADMIN` grants, menu items, and `app_setting` seeds (if approved in §15). Also reuses the generic export engine
> `com.shreenidhi.microfin.reports.export` delivered in `T-21`.

## 1. Requirement

Users need four operational and management reports — **Loan Report**, **Daily Collection Report**, **Overdue EMI
Report**, and **Agent Efficiency Report** — built **once** for both `BUSINESS` and `GROUP` workspaces using the
active workspace (`CurrentUser.loanType()`) and data scope (`ALL`, `BRANCH`, `OWN`).

In legacy:
- Three reports exist for business only (none for group); the group Overdue EMI report queries business loan data;
  headline totals ignore the as-of report date and read mutable cached totals (`loan_schedule`); group Agent Efficiency
  attributes periods to the current centre holder instead of the historical holder; scheduled report runners spin every
  minute without a lock and retry failed emails forever; and no report checks permissions or branch scope.

`T-26` delivers:
1. One unified reporting engine in `com.shreenidhi.microfin.reports` computing every figure directly from the ledger's
   five money tables (`loan_account`, `loan_installment`, `loan_receipt`, `loan_allocation`, `loan_charge`), strictly
   scoped to the caller's `loanType`, permitted branches / `OWN` holdings, and the chosen report date / date range.
2. Screen views (`GET`), branded Excel (`XLSX`) and PDF (`PDF`) downloads using `ReportExporter` (`T-21`), so screen,
   download, and scheduled email share the exact same query logic.
3. Immutable audit trail in `sn_core.report_download_log` for every view/export/email run (`SCREEN`, `XLSX`, `PDF`,
   `EMAIL`).
4. Single unified **Report Schedules** CRUD (`sn_core.report_schedule`: `DAILY`, `WEEKLY`, `MONTHLY` per
   `(report_code, loan_type, branch_key)`) and a locked `JobRunner` scheduler (`report-dispatch`) running in IST that
   generates the XLSX attachment, stores/enqueues delivery via `sn_core.notification_outbox` + `Mailer`, tracks
   `last_run_at`/`next_run_at`/`retry_count`, and stops/alerts after `report.email_max_retries` failures.

Users: Branch Managers, Accountants, Ops Managers, Field Agents (scoped `OWN` where permitted), and Admins holding
`report.*` permissions.

Out of scope:
- Loan Accounts list & single-loan statement (`T-21`, already merged).
- Dashboard KPI cards (`T-22`).
- Provisioning the Azure read replica (`mysql-sn-prod-replica`, `deployReplica=true` Bicep toggle in `infra/azure/`) —
  code supports the read-only `REPORT_DB_*` datasource config (`A3`), while infrastructure flip happens at deploy.
- SMS/WhatsApp receipt notifications (`T-48`).

## 2. Business rules

All money calculations use `BigDecimal` (scale `2`, `RoundingMode.HALF_UP`; `DECIMAL(15,2)` in DB). All dates and job
schedules run in **IST** (`Asia/Kolkata`) via the injected `Clock` (`AppTime.today(clock)` / `AppTime.now(clock)`).
Zero ledger writes occur in `reports`.

1. **Permissions & workspace guard:**
   - Every endpoint resolves `CurrentUser` from `SecurityContextHolder` (never from request params/body) and checks
     `@PreAuthorize("hasAuthority('...')")` using `ReportPermissions` constants:
     - `report.view` (`SCREEN`, `BOTH`, sort `700`, `scopeApplies = true`)
     - `report.loan.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `701`, `scopeApplies = true`)
     - `report.daily_collection.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `702`, `scopeApplies = true`)
     - `report.overdue_emi.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `703`, `scopeApplies = true`)
     - `report.agent_efficiency.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `704`, `scopeApplies = true`)
     - `report.export` (`BUTTON`, parent `report.view`, `BOTH`, sort `705`, `scopeApplies = false` — caller must also hold
       the requested report's `.view` action, resolved in service as in `T-21` rule 3)
     - `report.schedule.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `706`, `scopeApplies = true`)
     - `report.schedule.manage` (`BUTTON`, parent `report.schedule.view`, `BOTH`, sort `707`, `scopeApplies = true`)
     - `report.download_log.view` (`SCREEN`, parent `report.view`, `BOTH`, sort `708`, `scopeApplies = true`)
   - Active workspace (`CurrentUser.loanType()` non-null: `BUSINESS` or `GROUP`) is mandatory for all user-facing APIs;
     null workspace returns `403 FORBIDDEN`.
2. **Data scope (`ALL` / `BRANCH` / `OWN`):**
   - Scope is resolved per report view permission (`DataScopes.filter(...)`):
     - `ALL`: all active branches; optional `branchId` filters to that branch.
     - `BRANCH`: caller's `branchIds()` only; sending a foreign `branchId` → `403 FORBIDDEN` (`SCOPE_NOT_ALLOWED`); empty
       `branchIds()` matches nothing.
     - `OWN`:
       - Loan-level reports (`LOAN`, `DAILY_COLLECTION`, `OVERDUE_EMI`): `BUSINESS` restricts to loans where caller holds an
         assignment covering the report `asOf` / period date via `LoanOwnership` (`agent_loan_assignment` as of date,
         never current-only if historical); `GROUP` returns empty until `T-42` (`centre_agent`) populates assignments.
         Requesting foreign `agentId` under `OWN` → `403 SCOPE_NOT_ALLOWED`.
       - `AGENT_EFFICIENCY`: `OWN` returns only the row for `caller.userId()`. Passing foreign `agentId` → `403 SCOPE_NOT_ALLOWED`.
       - `Report Schedules` (`report.schedule.view` / `report.schedule.manage`) & `Download Log` (`report.download_log.view`):
         `ALL` manages all branches + `All branches` (`branchId = null`); `BRANCH` manages only schedules/logs for
         `caller.branchIds()` (cannot create/edit `branchId = null`, foreign `branchId` → `403 SCOPE_NOT_ALLOWED`);
         `OWN` on `download_log.view` sees only own download log rows (`user_id = caller.userId()`), `OWN` on schedules is
         denied management of branch/global schedules (`403`).
3. **"One rule per figure" (`docs/review/05-reports.md`, cutoff as-of date `D` / period `[from, to]`):**
   Every figure is computed from ledger tables in the selected loan schema (`sn_business` or `sn_group`):
   - **Disbursed**: `loan_account.principal`. Loans with `disbursed_on > to` (or `> D`) are excluded from the report.
   - **Effective closing cutoff**: if `loan_account.status IN ('CLOSED', 'FORECLOSED', 'WRITTEN_OFF')` and `closed_on <= D`,
     no post-closing overdue/advance accrues after `closed_on` (for open/as-of figures at `D`, closed-on-or-before-`D`
     loans show zero overdue).
   - **Paid (in `[from, to]`):** sum of `loan_allocation.amount` where `allocation_kind IN ('PRINCIPAL', 'INTEREST')` joined
     to `loan_receipt` with `status = 'POSTED'` and `receipt_date BETWEEN from AND to` (and **excluding** allocations of
     reversing/reversed receipts whose net receipt pair cancels out inside or by `to`: specifically `receipt_date <= to`
     for cumulative allocations — reversed + reversing receipts sum to `0` automatically when `amount` signs negate, or
     by excluding `receipt.status = 'REVERSED'` / net signed allocations per `T-08`/`T-21`). *Penalty allocations
     (`allocation_kind = 'PENALTY'` / `'FEE'` / `'BOUNCE'`) never count toward instalment Paid or reduce Overdue.*
   - **Outstanding (as of `D`):** `SUM(loan_installment.amount_due) - SUM(instalment allocations on POSTED receipts with receipt_date <= D)`
     clamped `>= 0.00` (and `0.00` for loans `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` with `closed_on <= D`).
   - **Overdue (as of `D`):** `SUM(MAX(0, inst.amount_due - inst_allocations_up_to_D))` over `loan_installment` where
     `inst.due_date <= D`; `0.00` if loan closed/foreclosed/written off on or before `D`.
   - **Advance (as of `D`):** `SUM(instalment allocations on POSTED receipts with receipt_date <= D)` applied to
     `loan_installment` rows with `inst.due_date > D`.
   - **Days overdue (as of `D`):** `DATEDIFF(D, MIN(inst.due_date))` across instalments with `inst.due_date <= D` and
     unpaid balance as of `D` `> 0`; `0` if none (or loan closed on/before `D`).
   - **Penalty charged / waived / paid / due (up to `D` / in `[from, to]`):**
     from `loan_charge` (`PENALTY` charged vs `WAIVER` waived up to `charged_on <= D`, net of reversals) and
     `loan_allocation` (`allocation_kind = 'PENALTY'`, `receipt_date <= D`). `penaltyDue = max(0, charged - waived - paid)`.
4. **Report 1 — Loan Report (`LOAN_REPORT`):**
   - Filters: `from`..`to` (both required, `from <= to`, span `<= 366` days → else `400 INVALID_FILTER`), optional
     `branchId`, optional `status` (`LoanStatus` values or `ALL`), optional `q` (loan number / borrower name / phone, min 2
     chars), pagination (`page`, `size` default 20, max 100), export (`XLSX` / `PDF`).
   - Columns: Loan #, Borrower Name, Borrower Code / Group Centre (`"GROUP"` shows centre/member when `T-41`/`T-42` exist,
     else `"—"`), Branch, Product, Disbursed Date, Disbursed Amount, Paid Amount (`from..to`), Principal/EMI Outstanding
     (as of `to`), Penalty Charged (in range), Penalty Paid (in range), Penalty Due (as of `to`), Overdue (as of `to`),
     Advance Paid (as of `to`), Days Overdue (as of `to`), Loan Status.
   - Footer / summary totals row across all matching rows (disbursed, paid, outstanding, overdue, advance, penalty due).
5. **Report 2 — Daily Collection Report (`DAILY_COLLECTION`):**
   - Filter: `asOf` date (required, default `today` IST, `asOf <= today` → else `400 INVALID_FILTER`), optional `branchId`.
   - Summary headline cards & KPIs (all strictly as of `asOf`):
     - `fundsDeployed` (principal across active/open loans as of `asOf`), `totalCollectedCumulative` (up to `asOf`),
       `totalOutstandingAsOf`, `expectedEmiToday` (`SUM(inst.amount_due)` with `due_date = asOf` on open loans),
       `collectedToday` (`SUM(loan_receipt.amount)` for `POSTED` receipts on `asOf`, broken down into `emiPaidToday`,
       `penaltyPaidToday`, `feePaidToday`, `otherPaidToday`), `overdueAsOf`, `advanceAsOf`, `monthlyExpected`,
       `monthlyCollected`, `monthlyShortfall`, `efficiencyPercent` (`collectedToday / expectedEmiToday * 100`, `0.00` if
       expected is `0`).
   - Workbook sheets (`XLSX`, matching legacy 5-sheet design) & screen tabs:
     1. `Summary`: headline metrics as of `asOf` + branch breakdown.
     2. `Loan Details`: one row per candidate loan open on `asOf` or having a `POSTED` receipt on `asOf` (Loan #, Borrower,
        Branch, Disbursed, Today's EMI Due, Today Paid, Today EMI Paid, Today Penalty Paid, EMI-Only Paid, Total Paid
        Till Date, Outstanding, Overdue, Advance, Total Penalty Paid, Total Penalty Due, Loan Status, Last Collection Date).
     3. `Monthly Closure`: loans closed / foreclosed / written off within `asOf`'s calendar month (`1st..asOf`).
     4. `Defaulters Summary`: branch-wise count & overdue totals across delinquency buckets (`1–30`, `31–60`, `61–90`, `90+` days overdue as of `asOf`).
     5. `Defaulters List`: loan-level defaulter list with overdue instalments & months overdue breakdown.
   - Executed in bounded batch SQL queries (no per-loan N+1 queries).
6. **Report 3 — Overdue EMI Report (`OVERDUE_EMI`):**
   - Works identically for both `BUSINESS` (`sn_business`) and `GROUP` (`sn_group`).
   - Filters: `asOf` (default `today`, `<= today`), optional `branchId`, optional `minDaysOverdue` (`>= 1`), optional
     `maxDaysOverdue` (`>= minDaysOverdue`), optional `minOverdueAmount` (`>= 0`), `page`/`size`/export.
   - Inclusion: loans not `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` on `asOf` with `daysOverdue >= minDays` (default `>= 1`) and
     `overdueAmount >= minOverdueAmount`.
   - Columns: Loan #, Borrower Name, Mobile, Branch, Assigned Agent / Centre, Loan Amount (Principal), Paid Till Date
     (`<= asOf`), Paid This Month (`1st..asOf`), Overdue Instalments Count, Overdue Amount (unpaid due `<= asOf`), Penalty
     Due (`<= asOf`), Total Pending Receivables (`overdueAmount + penaltyDue`), Oldest Unpaid Due Date, Days Overdue
     (`asOf - oldestUnpaidDueDate`). *(Explicitly renamed from legacy misleading labels.)*
7. **Report 4 — Agent Efficiency Report (`AGENT_EFFICIENCY`):**
   - Filters: `from`..`to` (default current month `1st..today`, `from <= to`, span `<= 366` days), optional `branchId`,
     optional `agentId`.
   - Attribution rule (`K2`, subject to §15 confirmation):
     - For `BUSINESS`: each calendar day `d ∈ [from, to]` on a loan belongs to whichever agent held the loan on `d`
       (`agent_loan_assignment` via `LoanOwnership.heldPeriods` / batch overlap query; temporary cover wins over permanent,
       per `T-36`).
       - `expectedAmount` = sum of `inst.amount_due` for instalments with `inst.due_date = d` on days `d` held by that agent.
       - `collectedAmount` = sum of EMI/principal+interest allocations on `POSTED` receipts dated `d` (`collected_by = agent` OR receipts on loans held by that agent on `d` — see `K2` §15!).
       - `penaltyCollected`, `missedCount` / `missedAmount` (instalments due on held days unpaid as of `to`), `advanceOrShortfall`,
         `overdueAsOfTo`, `efficiencyPercent = (collected / expected) * 100` (scale 2, `0.00` when `expected == 0`).
     - For `GROUP`: before `T-42` (`centre_agent`) populates agent assignments, agent attribution falls back to
       `loan_receipt.collected_by` for collected amounts (`0.00` expected where `centre_agent` has no rows), returning clean
       non-failing results.
   - Multi-sheet XLSX / drill-down tabs: `Agent Summary`, `Day-by-Day`, `Missed Payments`, `Receipts`.
8. **Export limits & Download Log (`sn_core.report_download_log`):**
   - `ReportExporter` streams `XLSX` (`SXSSFWorkbook`) and `PDF` (`OpenPDF`) with header metadata (report title, workspace,
     branch/date filters, generated timestamp IST, page numbers).
   - Synchronous HTTP downloads cap at **10,000 rows** (`422 EXPORT_LIMIT_EXCEEDED`, configurable/decided in §15; PDF caps
     tabular exports cleanly or refuses > 5,000 rows for layout safety).
   - Every screen run (`SCREEN` — optional or summary/export only, see §15), `XLSX`, `PDF`, and `EMAIL` dispatch writes an
     immutable row to `sn_core.report_download_log` (`user_id = caller.userId()` or `SystemUser.ID` for scheduled emails,
     `report_code`, `loan_type`, `format`, `filters_json` with PII-safe filter params, `row_count`, `at = AppTime.now(clock)`).
9. **Report Schedules (`sn_core.report_schedule`):**
   - Uniqueness per `(report_code, loan_type, branch_key)` where `branch_key = IFNULL(branch_id, 0)`. Duplicate triggers
     `409 SCHEDULE_ALREADY_EXISTS`.
   - Frequencies (`DAILY`, `WEEKLY`, `MONTHLY`):
     - `DAILY`: `dayOfWeek = null`, `dayOfMonth = null`.
     - `WEEKLY`: `dayOfWeek IN ('MON'..'SUN')` required, `dayOfMonth = null`.
     - `MONTHLY`: `dayOfMonth BETWEEN 1 AND 31` required (`31` means last day of month; capped cleanly at Feb 28/29 / Apr 30),
       `dayOfWeek = null`.
   - `runTime`: IST `HH:mm` (`LocalTime`). `recipients`: 1..20 valid email addresses separated by `,` (stored normalized as
     comma-separated trimmed lowercase list, `<= 1000` chars).
   - Creating, updating, or toggling `active` recomputes `next_run_at` in IST (`> now` for next eligible slot) and writes
     `audit_log` (`table_name = 'report_schedule'`, `INSERT` / `UPDATE`).
   - Optimistic locking (`version` on `ReportSchedule` → stale update returns `409 CONCURRENT_MODIFICATION`).
10. **Scheduled Dispatch Job (`report-dispatch`):**
    - Uses `JobRunner` + `sn_core.job_run_log` (per-date / polling run lock) in **IST** on a configured cron (e.g., every
      15 minutes `0 */15 * * * *` in IST) querying `report_schedule WHERE active = 1 AND next_run_at <= now`.
    - For each due schedule:
      - Resolves filters (`asOf` / period derived from run date in IST, `branchId` from schedule), executes the exact same
        `ReportQueryService` + `ReportExporter` to generate `XLSX` bytes (stored in `FileStore` or attached directly — §15),
        and calls `OutboxService.enqueue(Channel.EMAIL, ...)` per recipient inside a per-schedule transaction, updating
        `last_run_at = now`, advancing `next_run_at`, resetting `retry_count = 0`, and writing a `report_download_log` row
        (`format = 'EMAIL'`).
      - On failure: increments `retry_count`; if `retry_count < maxRetries` (default `3`, `K4`), keeps `active = 1` and
        schedules retry (+15 min without advancing `last_run_at`); once `retry_count >= maxRetries`, marks the run failed in
        `job_run_log`, alerts configured admins (`OutboxService` alert or stops retrying until manual trigger/update), never
        looping indefinitely every minute.
11. **Read-only datasource (`A3`):**
    - Dedicated Spring read-only `DataSource` / `JdbcTemplate` bean (`reportJdbcTemplate`) configured from `REPORT_DB_HOST`
      (defaults/falls back in prod Bicep to primary FQDN until `deployReplica=true`, `REPORT_DB_USER` / `REPORT_DB_PASSWORD`,
      and in dev/Testcontainers uses the primary datasource when `REPORT_DB_HOST` is omitted so local/CI tests need no
      extra container). Report queries execute under `@Transactional(readOnly = true)` against `reportJdbcTemplate`.

## 3. Legacy behaviour (reference)

> **Reference notice:** `D:\shreenidhi-legacy-ref\*` worktrees are not checked out on this workstation; legacy entries below
> cite the exact paths and lines recorded in `docs/review/05-reports.md`, `docs/base/features.md`,
> `docs/base/open-questions.md`, and `docs/features/T-54-remaining-target-tables/spec.md`. Verify detailed helper lines in
> `be-main` / `be-gl` before `/approve T-26`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Loan Report (Business only): date range filter, disbursed, paid, stored outstanding, penalty, overdue/advance (`EMI × days - paid`) | `be-main C/ReportController.java:12` (`docs/base/features.md` J4; `docs/review/05-reports.md`) | Partial — unified for BL+GL, uses ledger allocations up to end date instead of stored totals |
| 2 | Daily Collection Report (Business only): 5-sheet Excel (`Summary`, `Loan Details`, `Monthly Closure`, `Defaulters Summary`, `Defaulters List`); queries per active loan & mixes server/UTC time | `be-main C/DailyCollectionController.java:13` (`docs/base/features.md` J5; `docs/review/05-reports.md`) | Yes (5-sheet structure) — batch SQL, strict `asOf` date, IST everywhere, BL+GL |
| 3 | Overdue EMI Report (BL, plus broken GL copy reading BL): days-overdue filter miscalculated remaining EMIs instead of oldest unpaid due date | `docs/review/05-reports.md` (#3 & Group Overdue EMI table) | Partial — fixed Days Overdue (`asOf - min unpaid dueDate`), fixed column labels, reads real `sn_group` |
| 4 | Agent Efficiency: Business (days loan held) + Group (`collected` & `penalty` attributed to current centre holder, 4 sheets) | `be-main C/report/AgentEfficiencyController.java:28`; `be-gl C/groupLoans/GroupAgentEfficiencyController.java:29` (`docs/base/features.md` J7) | Yes — unified screen & exports with date-accurate assignment history (`T-36`) |
| 5 | Report Scheduler: 2 separate schedulers polling every minute (`DAILY`, `WEEKLY` day name, `MONTHLY` 1–31 / `LAST_DAY`), infinite retry every minute on email error | `be-main C/reportScheduler/ReportSchedulerController.java:10`; `C/EmailScheduleConfigController.java:11`; `ReportSchedulerRunner.java:16`; `EmailScheduleRunner.java:52`; `ReportSchedulerServiceImpl.java:55-77,323-392` (`T-54/spec.md`) | Partial — one scheduler + one `sn_core.report_schedule` table + `JobRunner` lock + retry cap (`K4`) |
| 6 | Report Download Log: Business Loan Report only | `be-main model/report/ReportDownloadLog.java`; `V13__R-02_agent_efficiency.sql:5-14` (`T-54/spec.md`; `docs/base/features.md` J9) | Yes — expanded to all 4 reports and all formats (`SCREEN`/`XLSX`/`PDF`/`EMAIL`) |
| 7 | Zero permission or branch scope checks on Loan, Daily Collection, and Overdue EMI controllers | `docs/review/05-reports.md` | **No** — `@PreAuthorize` + `DataScope` (`ALL`/`BRANCH`/`OWN`) on every endpoint |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Business & group report controllers/services duplicated; 3 reports missing/broken on group | Single parameterized query + export implementation in `com.shreenidhi.microfin.reports` switching `sn_business` / `sn_group` | Architecture §10 ("written once"); fixes GL bugs |
| D2 | Lifetime stored `loan_schedule.total_outstanding_amount` & ongoing overdue after loan closed | Computed dynamically from `loan_installment`, `loan_allocation`, `loan_charge`, `loan_receipt` capped at `asOf`/`to` and `closed_on` | Accurate point-in-time historical balances (`docs/review/05-reports.md`) |
| D3 | Penalty payments subtracted from EMI overdue in Loan Report | Instalment allocations vs penalty allocations separated strictly (`AllocationKind`) | Ledger invariant (`T-08`) & `docs/review/05-reports.md` |
| D4 | Two report scheduler configs & minute-polling infinite retry without lock | Single `sn_core.report_schedule` (`V26` per branch/all-branches), `JobRunner` lock, `report-dispatch` retry cap (`K4`), `OutboxService` | Multi-replica safety & stop endless failure spam (`docs/base/open-questions.md` K4) |
| D5 | No `@PreAuthorize` / branch scope; broken `"Collections report"` button in BL FE | Explicit `report.*` permissions, `ALL`/`BRANCH`/`OWN` data scopes, dead legacy button removed | `CLAUDE.md` rule 5 & `docs/review/05-reports.md` |

## 5. Database

All tables (`sn_core.report_schedule`, `sn_core.report_download_log`, `sn_core.notification_outbox`, `sn_core.job_run_log`,
plus ledger tables) **already exist** via `V26__T-54_remaining_target_tables.sql` and `V1`/`V2`/`V7`.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.report_schedule` | Unchanged (created in `T-54` V26) | `id`, `report_code`, `loan_type`, `branch_id`, `branch_key`, `recipients`, `frequency`, `run_time`, `day_of_week`, `day_of_month`, `filters_json`, `last_run_at`, `next_run_at`, `retry_count`, `active`, `version`, audit cols |
| `sn_core.report_download_log` | Unchanged (created in `T-54` V26) | Insert-only (`AppGrantsFlywayCallback.IMMUTABLE_TABLES`): `id`, `user_id`, `report_code`, `loan_type`, `format`, `filters_json`, `row_count`, `at`, audit cols |
| `sn_core.permission` | New rows (`V27`) | 9 codes (`report.view` + 8 children, `sort_order` `700..708`) + `ADMIN` `ALL` grants |
| `sn_core.menu_item` | New rows (`V27`) | `reports` group (`sort_order = 500`) + `reports-hub` (`/app/reports`, `510`), `report-schedules` (`/app/reports/schedules`, `520`), `report-downloads` (`/app/reports/downloads`, `530`), `phone_bar_allowed = 0` |
| `sn_core.app_setting` | New rows (`V27`) | `report.email_max_retries` (`INT`, `3`), `report.email_alert_recipients` (`TEXT`, `NULL`, optional alert list) |

```sql
-- backend/src/main/resources/db/migration/V27__T-26_reports_permissions_menu.sql
-- T-26: report permissions, ADMIN grants, Reports menu group & items, and email retry settings.
-- Note: sn_core.report_schedule & sn_core.report_download_log were created in V26 (T-54).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.view', 'SCREEN', NULL, 'Reports: open Reports workspace', 'BOTH', 700, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.view');

SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.loan.view', 'SCREEN', @report_view, 'Reports: view Loan Report', 'BOTH', 701, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.loan.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.daily_collection.view', 'SCREEN', @report_view, 'Reports: view Daily Collection Report', 'BOTH', 702, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.daily_collection.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.overdue_emi.view', 'SCREEN', @report_view, 'Reports: view Overdue EMI Report', 'BOTH', 703, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.overdue_emi.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.agent_efficiency.view', 'SCREEN', @report_view, 'Reports: view Agent Efficiency Report', 'BOTH', 704, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.agent_efficiency.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.export', 'BUTTON', @report_view, 'Reports: download Excel / PDF exports', 'BOTH', 705, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.export');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.schedule.view', 'SCREEN', @report_view, 'Reports: view Report Schedules', 'BOTH', 706, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.schedule.view');

SET @report_schedule_view = (SELECT id FROM sn_core.permission WHERE code = 'report.schedule.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.schedule.manage', 'BUTTON', @report_schedule_view, 'Reports: create, edit, pause or run Report Schedules', 'BOTH', 707, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.schedule.manage');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.download_log.view', 'SCREEN', @report_view, 'Reports: view report download log', 'BOTH', 708, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.download_log.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN (
       'report.view', 'report.loan.view', 'report.daily_collection.view',
       'report.overdue_emi.view', 'report.agent_efficiency.view',
       'report.export', 'report.schedule.view', 'report.schedule.manage',
       'report.download_log.view'
   )
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'reports', 'GROUP', NULL, 'menu.reports', 'Reports', NULL, 'report', NULL, 'BOTH', 500, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'reports');

SET @g_reports = (SELECT id FROM sn_core.menu_item WHERE item_key = 'reports');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'reports-hub', 'ITEM', @g_reports, 'menu.reports-hub', 'Reports', '/app/reports', 'report', p.id, 'BOTH', 510, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'report.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'reports-hub');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'report-schedules', 'ITEM', @g_reports, 'menu.report-schedules', 'Report Schedules', '/app/reports/schedules', 'schedule', p.id, 'BOTH', 520, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'report.schedule.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'report-schedules');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'report-downloads', 'ITEM', @g_reports, 'menu.report-downloads', 'Download Log', '/app/reports/downloads', 'history', p.id, 'BOTH', 530, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'report.download_log.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'report-downloads');

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, version, created_at, created_by)
SELECT 'report.email_max_retries', '3', 'INT', 0, 'Maximum retry attempts for a failed scheduled report email before alerting', 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting WHERE setting_key = 'report.email_max_retries');

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, version, created_at, created_by)
SELECT 'report.email_alert_recipients', NULL, 'TEXT', 1, 'Optional comma-separated emails notified when a scheduled report exceeds retries', 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting WHERE setting_key = 'report.email_alert_recipients');
```

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ReportPermissions` | `com.shreenidhi.microfin.reports` | New | 9 `@PermissionDef` constants (`report.view`, `report.loan.view`, `report.daily_collection.view`, `report.overdue_emi.view`, `report.agent_efficiency.view`, `report.export`, `report.schedule.view`, `report.schedule.manage`, `report.download_log.view`) |
| `ReportCode` | `com.shreenidhi.microfin.reports` | New | Enum: `LOAN_REPORT`, `DAILY_COLLECTION`, `OVERDUE_EMI`, `AGENT_EFFICIENCY` |
| `ReportSchedule`, `ReportScheduleRepository`, `ScheduleFrequency`, `ScheduleDayOfWeek` | `com.shreenidhi.microfin.reports.domain` | New | Entity mapped to `@Table(catalog = "sn_core", name = "report_schedule")` + optimistic `@Version` + JPA repository |
| `ReportDownloadLog`, `ReportDownloadLogRepository`, `DownloadFormat` | `com.shreenidhi.microfin.reports.domain` | New | Insert-only entity mapped to `@Table(catalog = "sn_core", name = "report_download_log")` + `JpaSpecificationExecutor` |
| `LoanReportRow`, `LoanReportSummary`, `LoanReportResponse` | `com.shreenidhi.microfin.reports.api` | New | Row records (`BigDecimal` amounts, `LocalDate`, `LoanStatus`, `daysOverdue`), page + totals |
| `DailyCollectionReportDto` (+ summary, loan detail row, monthly closure row, defaulter bucket & row) | `com.shreenidhi.microfin.reports.api` | New | Records for all 5 sheets / screen tabs |
| `OverdueEmiRow`, `OverdueEmiSummary`, `OverdueEmiResponse` | `com.shreenidhi.microfin.reports.api` | New | Row records + page + summary |
| `AgentEfficiencyRow`, `AgentEfficiencyDayRow`, `AgentMissedRow`, `AgentPaymentRow`, `AgentEfficiencyReportDto` | `com.shreenidhi.microfin.reports.api` | New | Records for all 4 efficiency sheets / tabs |
| `ReportScheduleDto`, `ReportScheduleRequest`, `DownloadLogRow` | `com.shreenidhi.microfin.reports.api` | New | Schedule CRUD DTOs (`@NotBlank` / `@NotNull`) + log row record |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/reports/loan` | `report.loan.view` | `from`, `to` (ISO date), `branchId?`, `status?`, `q?`, `page`, `size`, `sort?` | `LoanReportResponse` (page + totals) | `400 INVALID_FILTER`, `403 FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| `GET` | `/api/reports/loan/export` | `report.export` (+ service check `report.loan.view`) | `format` (`XLSX`/`PDF`), same filters | File stream (`Content-Disposition`) | `400`, `403`, `422 EXPORT_LIMIT_EXCEEDED` |
| `GET` | `/api/reports/daily-collection` | `report.daily_collection.view` | `asOf` (ISO date, default today), `branchId?` | `DailyCollectionReportDto` | `400 INVALID_FILTER`, `403` |
| `GET` | `/api/reports/daily-collection/export` | `report.export` (+ service check `report.daily_collection.view`) | `format` (`XLSX`/`PDF`), `asOf?`, `branchId?` | 5-sheet XLSX or PDF | `400`, `403`, `422 EXPORT_LIMIT_EXCEEDED` |
| `GET` | `/api/reports/overdue-emi` | `report.overdue_emi.view` | `asOf?`, `branchId?`, `minDaysOverdue?`, `maxDaysOverdue?`, `minAmount?`, `page`, `size` | `OverdueEmiResponse` | `400 INVALID_FILTER`, `403` |
| `GET` | `/api/reports/overdue-emi/export` | `report.export` (+ service check `report.overdue_emi.view`) | `format`, same filters | File stream | `400`, `403`, `422 EXPORT_LIMIT_EXCEEDED` |
| `GET` | `/api/reports/agent-efficiency` | `report.agent_efficiency.view` | `from`, `to`, `branchId?`, `agentId?` | `AgentEfficiencyReportDto` | `400 INVALID_FILTER`, `403` |
| `GET` | `/api/reports/agent-efficiency/export` | `report.export` (+ service check `report.agent_efficiency.view`) | `format`, `from`, `to`, `branchId?`, `agentId?` | 4-sheet XLSX or PDF | `400`, `403`, `422 EXPORT_LIMIT_EXCEEDED` |
| `GET` | `/api/reports/schedules` | `report.schedule.view` | `branchId?`, `loanType?`, `active?` | `List<ReportScheduleDto>` | `403` |
| `POST` | `/api/reports/schedules` | `report.schedule.manage` | `ReportScheduleRequest` | `201 ReportScheduleDto` | `400`, `403`, `409 SCHEDULE_ALREADY_EXISTS` |
| `PUT` | `/api/reports/schedules/{id}` | `report.schedule.manage` | `ReportScheduleRequest` (with `version`) | `ReportScheduleDto` | `400`, `403`, `404`, `409` |
| `POST` | `/api/reports/schedules/{id}/toggle` | `report.schedule.manage` | — | `ReportScheduleDto` | `403`, `404` |
| `POST` | `/api/reports/schedules/{id}/run-now` | `report.schedule.manage` | — | `202` / summary | `403`, `404` |
| `GET` | `/api/reports/downloads` | `report.download_log.view` | `reportCode?`, `format?`, `from?`, `to?`, `page`, `size` | `Page<DownloadLogRow>` | `400`, `403` |

Acting user always comes from `CurrentUser` (`CurrentUsers.require()`).

## 8. Service logic

1. **Datasource & Query Builder (`ReportQuerySupport`, `ReportDatasourceConfig`):**
   - When `app.reports.datasource.host` (`REPORT_DB_HOST`) is configured in prod, binds a read-only Hikari pool (`sn_report`);
     when blank (dev/test), falls back cleanly to primary read-only transactions (`@Transactional(readOnly = true)`).
   - Resolves schema prefix (`sn_business` vs `sn_group`) from validated `LoanType` enum (never user SQL input).
   - Resolves effective `branchIds` / `OWN` filter from `DataScopes.filter(...)` + explicit `branchId`.
2. **Batch SQL Report Computations (`LoanReportService`, `DailyCollectionReportService`, `OverdueEmiReportService`, `AgentEfficiencyReportService`):**
   - Each report fetches candidate loans, aggregated `loan_installment`, `loan_allocation`, `loan_charge`, `loan_receipt`,
     borrower names (`BorrowerNamePort`), and agent holders (`LoanOwnership`) in bounded `GROUP BY loan_id` queries (constant
     query count, `O(1)` statements per call).
   - Export services build an `ExportDocument` via `RowSource` streaming in chunks (`ReportExporter.write(format, doc, response.getOutputStream())`), then log a row to `sn_core.report_download_log` (using a `REQUIRES_NEW` or writable core transaction since report reads may execute against read-only datasource).
3. **Report Schedule Service & Dispatch Job (`ReportScheduleService`, `ReportDispatchJob`):**
   - Validates recipients (`1..20` RFC-like emails, total `<= 1000` chars), frequency + `dayOfWeek` / `dayOfMonth`, and branch
     scope (`BRANCH` user cannot pick `null` or foreign branch → `403`).
   - Computes `nextRunAt` in IST (`Asia/Kolkata`) using `YearMonth.lengthOfMonth()` clamping when `frequency == MONTHLY` and
     `dayOfMonth > monthLength` (`31` = last day of month).
   - `ReportDispatchJob` runs via `JobRunner` with lock key `report-dispatch`, fetches active due schedules (`nextRunAt <= now`),
     generates the multi-sheet `XLSX`, sends/enqueues mail per recipient via `OutboxService`/`Mailer` with audit +
     `report_download_log` (`EMAIL`), advances `nextRunAt`, and respects `report.email_max_retries`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/reports/` (`ReportsPage.tsx` with report switcher tabs: Loan, Daily Collection, Overdue EMI, Agent Efficiency; `ReportSchedulesPage.tsx` + `ScheduleDialog.tsx`; `DownloadLogPage.tsx`; shared `ReportExportButtons.tsx`) |
| Route + required action | `/app/reports` (`report.view` + per-tab permission), `/app/reports/schedules` (`report.schedule.view`), `/app/reports/downloads` (`report.download_log.view`) |
| Menu entry | `Reports` group (`reports`, `sort_order = 500`) → `Reports` (`reports-hub`, `510`), `Report Schedules` (`report-schedules`, `520`), `Download Log` (`report-downloads`, `530`), `phone_bar_allowed = 0` |
| Replaces legacy screens | Business `LoanReport`, `DailyCollection`, `OverdueEmi`, `AgentEfficiency`, `ReportSchedules`, `EmailSchedules`, `DownloadLog`; Group `GroupAgentEfficiency`, broken `OverdueEmi`; removes dead "Collections report" button |

## 10. Edge cases

- Future `asOf` or `to` > `today` IST → `400 INVALID_FILTER`.
- Loan closed (`CLOSED` / `FORECLOSED` / `WRITTEN_OFF`) on or before `asOf` → `overdue = 0.00`, `daysOverdue = 0`, excluded from Overdue EMI report even if historical unpaid instalments exist (`WRITTEN_OFF`).
- Reversed receipt (`POSTED` original + reversing entry or `REVERSED` row) → net paid = `0.00`, penalty waiver never inflates paid amount, penalty payments never reduce EMI overdue.
- `MONTHLY` schedule set for day `31` in February (28/29) or April (30) → runs on last day of month (`28`/`29`/`30`), then resumes `31` in 31-day months.
- `GROUP` workspace before `T-41`/`T-42` creates members/centres → borrower/centre columns gracefully render `"—"` and `OWN` returns empty without SQL error.
- Export exceeding 10,000 rows → returns `422 EXPORT_LIMIT_EXCEEDED` cleanly without leaving partial ZIP/PDF streams or logging a `row_count`.
- Duplicate `(report_code, loan_type, branch_key)` schedule → `409 SCHEDULE_ALREADY_EXISTS` (caught specifically, never swallowing unrelated DB errors).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ReportFilterValidationTest` | `from > to`, span > 366d, `asOf > today`, invalid `status`, `minDaysOverdue < 1`, `maxDays < minDays`, invalid schedule emails/`WEEKLY` missing day/`MONTHLY` out of 1..31 → `400 INVALID_FILTER` |
| U2 | `ScheduleNextRunCalculatorTest` | `DAILY`, `WEEKLY` (roll-over week), `MONTHLY` day `31` in Jan→Feb (non-leap `28`, leap `29`)→Mar (`31`) and Apr (`30`), all in IST |
| U3 | `ReportMathUnitTest` | Separate EMI vs penalty allocations, closed/foreclosed/written-off zeroing at `closedOn <= D`, advance vs overdue split on `D`, `0` expected → `0.00` efficiency % |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway `V27` + `PermissionCatalogueConsistencyTest` + `MenuSeedIntegrationTest` | — | 9 `report.*` permissions seeded & granted to `ADMIN`, menu group + 3 items seeded, `V26` tables writable/insert-only verified under `sn_app` |
| I2 | `GET /api/reports/loan` & `/export` (`BUSINESS` & `GROUP`) | `ALL` / `BRANCH` / `OWN` | As-of cutoff `to` excludes later receipts & post-closing days; penalty alloc does not reduce overdue; foreign `branchId` → `403`; `XLSX`/`PDF` valid bytes + `report_download_log` row |
| I3 | `GET /api/reports/daily-collection` & `/export` | `BRANCH` / `ALL` | Exact match between screen totals and all 5 XLSX sheets (`Summary`, `Loan Details`, `Monthly Closure`, `Defaulters Summary`, `Defaulters List`); bounded query count (`<= 12` statements) |
| I4 | `GET /api/reports/overdue-emi` (`BUSINESS` & `GROUP`) | `BRANCH` | Correct `daysOverdue = DATEDIFF(asOf, min unpaid dueDate)`; `minDaysOverdue`/`maxDaysOverdue`/`minAmount` filter accurately; `GROUP` reads `sn_group` |
| I5 | `GET /api/reports/agent-efficiency` | `ALL` / `OWN` | Agent attribution changes mid-month across `PERMANENT` → `TEMPORARY` cover (`T-36`); `OWN` sees self only, foreign `agentId` → `403 SCOPE_NOT_ALLOWED` |
| I6 | `POST/PUT/toggle/run-now /api/reports/schedules` + `ReportDispatchJob` | `ALL` / `BRANCH` | `UK` duplicate → `409`; `BRANCH` global/foreign → `403`; due job sends mail once (`JobRunner` lock + `notification_outbox` + `EMAIL` download log); retry cap stops at `maxRetries` |
| I7 | `GET /api/reports/downloads` | `ALL` / `BRANCH` / `OWN` | Filter by `reportCode`, `format`, dates; `OWN` sees own logs only |
| I8 | All 14 endpoints | Unprivileged (`403`) & unauthenticated (`401`); missing workspace (`403`) | Strict status codes; `report.export` without view permission → `403`; `ArchitectureTest` passes (`reports.export` generic) |

**Playwright (`frontend/e2e/T-26-reports.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `report.view` + all 4 report views + `report.export` (`ALL`) | Open `/app/reports`, switch all 4 report tabs, filter by dates/branch, trigger XLSX & PDF export | Tab requests match filter params; totals render formatted `₹` / `dd-MM-yyyy`; export triggers correct URL |
| P2 | `report.schedule.view` + `report.schedule.manage` (`BRANCH`) | Open `/app/reports/schedules`, create `MONTHLY` day `31` schedule, toggle active, edit, trigger `Run now` | `All branches` option disabled for `BRANCH` scope; duplicate `409` displays inline error |
| P3 | `report.download_log.view` | Open `/app/reports/downloads`, filter by format/report | Paged download log renders |
| P4 | Partial permissions (`report.loan.view` only, no `report.export` or schedule perms) | Open `/app/reports` | Other 3 tabs & Export buttons hidden; `/app/reports/schedules` redirects `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Download Daily Collection 5-sheet XLSX & Loan Report PDF, open in Excel / LibreOffice / PDF reader | Column alignments, Indian money grouping, `₹` glyph, 5 named sheets, and header filter summary render cleanly |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the `V27` row from `sn_core.flyway_schema_history`):
```sql
DELETE FROM sn_core.app_setting WHERE setting_key IN ('report.email_max_retries', 'report.email_alert_recipients');
DELETE FROM sn_core.role_phone_bar WHERE menu_item_id IN (SELECT id FROM sn_core.menu_item WHERE item_key IN ('reports', 'reports-hub', 'report-schedules', 'report-downloads'));
DELETE FROM sn_core.menu_item WHERE item_key IN ('reports-hub', 'report-schedules', 'report-downloads');
DELETE FROM sn_core.menu_item WHERE item_key = 'reports';
DELETE FROM sn_core.role_permission WHERE permission_id IN (SELECT id FROM sn_core.permission WHERE code LIKE 'report.%');
DELETE FROM sn_core.permission WHERE code IN (
    'report.download_log.view', 'report.schedule.manage', 'report.schedule.view', 'report.export',
    'report.agent_efficiency.view', 'report.overdue_emi.view', 'report.daily_collection.view',
    'report.loan.view', 'report.view'
);
```
*(Tables `report_schedule` and `report_download_log` belong to `T-54` `V26` and stay untouched.)*

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `V27` permissions (`report.*`), `menu_item` (`reports`), `app_setting` (`report.*`)
- [ ] `docs/base/api.md`: all `/api/reports/*` endpoints
- [ ] `docs/base/screens.md`: Reports hub, Report Schedules, Download Log screens
- [ ] `docs/architecture.md` §4/§10: `reports` read-only datasource (`REPORT_DB_HOST`) & `report-dispatch` job
- [ ] `docs/base/open-questions.md`: mark `K2`, `K3`, `K4` answered
- [ ] `docs/KNOWN_GAPS.md`: export row cap threshold / `GROUP` fallback until `T-41`/`T-42`

## 14. Assumptions
1. `T-08`, `T-11`, `T-36`, `T-21`, and `T-54` (`V26` creating `report_schedule` & `report_download_log`) are all `MERGED` on `main`/`develop`.
2. Next free Flyway version is `V27` (`T-52` also targets `V27` in `tracker.md` notes; whichever merges second renumbers to `V28`).
3. Legacy code directories (`D:\shreenidhi-legacy-ref\*`) were unavailable locally during drafting; citations in §3 come from existing target/review docs and should be verified against `be-main`/`be-gl` at `/approve T-26`.
4. Azure read-replica provisioning (`deployReplica=true` in `infra/azure/main.bicep`) is triggered outside app code when prod traffic warrants it; `T-26` supports the secondary `REPORT_DB_*` datasource config cleanly.

## 15. Open questions

1. **`K2` — Agent Efficiency `collectedAmount` & `efficiencyPercent` attribution (`docs/base/open-questions.md`):**
   - Suggestion: attribute `expectedAmount` from instalments due on days `[from, to]` the agent held the loan (`LoanOwnership`), and `collectedAmount` from EMI/principal+interest allocations on `POSTED` receipts collected on held days (`collected_by` as tie-breaker / `"collected for others"` shown in a separate column, matching legacy Group Agent Efficiency). Confirm?
2. **`K3` — Historical / migrated loan cutoff:**
   - Suggestion: include all history in `[from, to]` / `asOf` (with migrated loans included seamlessly, optional `"Include migrated"` toggle defaulting to `true`). Confirm?
3. **`K4` — Failed scheduled report email retries & alert:**
   - Suggestion: cap retries at `3` (`report.email_max_retries`), spacing attempts cleanly across `report-dispatch` runs, then log `FAILED` in `job_run_log` and notify `report.email_alert_recipients` (or active `ADMIN` users if unset). Confirm?
4. **Notification attachment dispatch (`Mailer` / `notification_outbox`):**
   - `OutboxService` (`core.notify`) currently writes `notification_outbox` rows (`to_address`, `template_code`, `payload_json`), while `LoggingMailer` only logs metadata. Should `T-26` store the generated scheduled XLSX in `FileStore` (referencing its path/id in `payload_json` + an `OutboxDispatchJob` that loads it as a `MailAttachment`), or dispatch directly via `Mailer` while recording `report_download_log` + `notification_outbox` status?
5. **Screen `REPORT_DOWNLOAD_LOG` logging granularity:**
   - Log `XLSX`, `PDF`, and `EMAIL` always, and also log every `SCREEN` load (or only exports/emails so page-2 pagination doesn't spam `report_download_log`)? Suggestion: log `SCREEN` on initial non-paged report runs (`page == 0` / summary view) + every `XLSX`/`PDF`/`EMAIL`. Confirm?
6. **Sync export cap (`10,000` rows XLSX / `5,000` PDF vs `5,000` like `T-21`):**
   - Confirm whether `T-26` uses `5,000` (consistent with `T-21` `EXPORT_LIMIT_EXCEEDED`) or `10,000` for XLSX.
