# T-26 — Reports, Report Schedules, Download Log, Branded Exports, Mail via Outbox

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | C. Business loans (C8) — `docs/order-of-work.md` |
| Loan type | Both (`BUSINESS` and `GROUP`) |
| Branch | `feature/T-26-reports` (from `develop`) |
| PR | #… |
| Depends on | `T-08` (MERGED #50), `T-11` (MERGED #66), `T-36` (MERGED #59), `T-21` (MERGED #91), `T-54` (MERGED #100); decisions `A3`, `A4`, `A6` (**DECIDED**) |
| Blocks | `T-48` (uses the outbox dispatcher), `T-55` (period due list), `T-56` (auditor export) |
| Size | **XL (21 days)** — 18 + 3 for the outbox dispatcher and the SMTP mailer (owner 2026-12-24) |
| Approved by / date | Owner, 2026-12-24 |

> Draft by Sayeed 2026-12-23; revised by Claude for the owner 2026-12-24 after the owner's review (legacy code
> read and cited, all open questions decided by the owner, scope handed over by `T-20` / `T-21` settled).
>
> **Tables already exist** from `T-54` (`V26__T-54_remaining_target_tables.sql:8-57`): `sn_core.report_schedule`
> (mutable) and `sn_core.report_download_log` (insert-only). This ticket's Flyway file holds seeds and one small
> `ALTER`. The generic exporter `com.shreenidhi.microfin.reports.export` exists from `T-21`.

## 1. Requirement

Office staff and managers need four reports — **Loan Report**, **Daily Collection Report**, **Overdue EMI
Report**, **Agent Efficiency Report** — on screen, as Excel and as PDF, and some of them by email on a schedule.
Each report is written **once** and reads the ledger of the active workspace (`CurrentUser.loanType()`), limited
to the caller's data scope (`ALL` / `BRANCH` / `OWN`).

Problems in legacy that this ticket removes: three reports exist for business only; the group Overdue EMI report
reads business loans; totals come from stored running totals and ignore the report date; "Days Overdue" is really
the number of instalments left; group Agent Efficiency credits today's centre holder; the daily mail runner retries
every minute for ever; only Agent Efficiency checks permissions or branches.

`T-26` delivers:
1. The four reports in `com.shreenidhi.microfin.reports`, every figure from the five money tables with one rule per
   figure (§2 rule 4), always as of the report date.
2. Screen (`GET`), Excel and PDF through `ReportExporter`, with the company letterhead (L5).
3. `sn_core.report_download_log` written for every report run, export and scheduled mail, **including the two
   `T-21` exports** (KNOWN_GAPS 49).
4. A read-only datasource for reports (decision `A3`), also used by the two `T-21` exports (KNOWN_GAPS 50).
5. Report Schedules (one table, one screen) and a locked dispatch job.
6. Mail that really leaves: an outbox dispatcher (`core.notify`) and an SMTP `Mailer` (decision `A4`).

Users: admins, accountants, branch managers (branch scope), field agents where a role grants `OWN`.

Out of scope:
- Loan Accounts list and loan statement screens (`T-21`, merged); only their export logging and datasource change.
- **Period due list** (`H12`, moved here by `T-20` D13) → new ticket **`T-55`** (owner 2026-12-24).
- **Auditor export** (decision `A6`: journal, trial balance, loan statements) → new ticket **`T-56`** (owner 2026-12-24).
- Dashboard (`T-22`); SMS / WhatsApp (`T-48`).
- Legacy placeholder reports "Daily", "Monthly", "Penalty" and the dead "Collections report" button: dropped
  (`features.md` Q5).
- A read replica: dropped by the owner 2026-12-23 (`architecture.md:186`); the datasource points at the primary.

## 2. Business rules

Money is `BigDecimal`, scale 2, `HALF_UP`; DB `DECIMAL(15,2)`. Dates and times are IST through the injected
`Clock` (`AppTime.today(clock)`, `AppTime.now(clock)`). `reports` never writes to a ledger table.
`D` = the report's as-of date; `[from, to]` = the report's period, where `to` is also the as-of date.

**Access**

1. **Permissions.** Every endpoint has `@PreAuthorize("hasAuthority('<code>')")` with a `ReportPermissions`
   constant; the acting user comes from `CurrentUsers.require()`.

   | Code | Kind | Parent | Scope applies |
   |---|---|---|---|
   | `report.view` | SCREEN | — | yes |
   | `report.loan.view` | SCREEN | `report.view` | yes |
   | `report.daily_collection.view` | SCREEN | `report.view` | yes |
   | `report.overdue_emi.view` | SCREEN | `report.view` | yes |
   | `report.agent_efficiency.view` | SCREEN | `report.view` | yes |
   | `report.export` | BUTTON | `report.view` | no |
   | `report.schedule.view` | SCREEN | `report.view` | yes |
   | `report.schedule.manage` | BUTTON | `report.schedule.view` | yes |
   | `report.download_log.view` | SCREEN | `report.view` | yes |

   An export needs `report.export` **and** the report's own `.view` code; the scope of the `.view` code is used
   (same pattern as `T-21` rule 3). Missing `.view` → 403 `FORBIDDEN`.
2. **Workspace.** `CurrentUser.loanType()` selects the schema (`sn_business` or `sn_group`). It is never read from
   the request. No workspace → 403 `FORBIDDEN`. The schema name comes from the `LoanType` enum, never from text.
3. **Data scope** (`DataScopes.filter(code)`, `ScopeFilter.narrowToBranch`):
   - `ALL`: every branch; optional `branchId` narrows.
   - `BRANCH`: the caller's branches; a `branchId` outside them → 403 `SCOPE_NOT_ALLOWED`; no branches → empty result.
   - `OWN`, loan-level reports (Loan, Daily Collection, Overdue EMI): only loans the caller held on the as-of
     date (`LoanOwnership.heldLoanIds(loanType, userId, D)`). `GROUP` returns nothing until `T-42` registers a
     provider (`CompositeLoanOwnership` is fail-closed).
   - `OWN`, Agent Efficiency: only the caller's own row; another `agentId` → 403 `SCOPE_NOT_ALLOWED`.
   - Schedules: `ALL` may use any branch and "All branches" (`branch_id` null); `BRANCH` only its own branches
     (null or a foreign branch → 403 `SCOPE_NOT_ALLOWED`); `OWN` → 403 `SCOPE_NOT_ALLOWED` on every schedule endpoint.
   - Download log: `ALL` every row; `BRANCH` rows whose `branch_id` is in the caller's branches plus the caller's
     own rows; `OWN` the caller's own rows.

**Figures**

4. **One rule per figure** (`docs/review/05-reports.md`). Table and column names are the real ones
   (`V2__T-07_core_and_ledger_tables.sql:258-406`).
   - **Instalment money up to a date** `paid(i, X)` = `SUM(a.amount)` over `loan_allocation a` joined to
     `loan_receipt r` where `a.installment_id = i.id`, `a.kind IN ('PRINCIPAL','INTEREST')` and
     `r.receipt_date <= X`. **No status filter and no exclusion of reversed receipts:** a reversal is its own
     receipt with negative mirror allocations dated on the reversal day (`T-38` rules 13–14), so the signed sum is
     correct on every date. A receipt reversed after `X` still counts as paid on `X` — that is what was true then.
   - **Closed on a date:** `closed_on IS NOT NULL AND closed_on <= X`.
   - **Disbursed** = `loan_account.principal`. A loan with `disbursed_on > D` is not in the report.
   - **Paid in `[from, to]`** = the same signed sum with `r.receipt_date BETWEEN from AND to`.
   - **Outstanding (D)** = `max(0, SUM(i.amount_due) − SUM(paid(i, D)))` over all instalments; `0.00` when closed on `D`.
   - **Overdue (D)** = `SUM(max(0, i.amount_due − paid(i, D)))` over instalments with `due_date <= D`; `0.00` when closed on `D`.
   - **Overdue instalments (D)** = count of those instalments with a positive unpaid part.
   - **Advance (D)** = `SUM(paid(i, D))` over instalments with `due_date > D`; `0.00` when closed on `D`.
   - **Days overdue (D)** = `DATEDIFF(D, MIN(due_date))` over instalments with `due_date <= D` and a positive unpaid
     part; `0` when none or closed on `D`.
   - **Penalty charged** (up to `D`, or in `[from, to]`) = `SUM(c.amount)` over `loan_charge c` with
     `charge_type = 'PENALTY'` by `charged_on`.
   - **Penalty waived** = `−SUM(w.amount)` over `loan_charge w` with `charge_type = 'WAIVER'` whose
     `reverses_charge_id` names a `PENALTY` charge (`T-10` rule 19), by `w.charged_on`.
   - **Penalty paid** = `SUM(a.amount)` over allocations with `kind = 'PENALTY'`, by `r.receipt_date`.
   - **Penalty due (D)** = `max(0, charged − waived − paid)`, each up to `D`.
   - **Fees paid** = allocations with `kind = 'FEE'` (processing, other and bounce charges). **Other** = allocations
     with `kind = 'ADVANCE'` (no code writes it today). Neither counts as instalment money.
   - **Status (D)** = the latest `loan_status_history.to_status` with `DATE(changed_at) <= D`; no row → `ACTIVE`.
   - **Migrated** = `loan_account.migrated_from IS NOT NULL` (decision K3: all history, migrated loans flagged).
   - **Efficiency %** = `min(100, collected ÷ expected × 100)`, 1 decimal `HALF_UP`, never below 0; **null** (shown
     "—") when expected is 0 (`be-main/.../serviceimpl/efficiency/EfficiencyCalculator.java:274-286`).
5. **Filters on computed figures** (status, days overdue, overdue amount) are applied in SQL on the aggregated
   rows, so pages and totals are exact. Each report uses a fixed number of statements, never one per loan.

**Reports**

6. **Loan Report (`LOAN_REPORT`).**
   - Filters: `from`, `to` (required; `from <= to`; `to <= today`; span ≤ 366 days), `branchId?`, `status?`
     (a `LoanStatus`, matched on Status (`to`)), `q?` (loan number, borrower name or phone; min 2 characters; through
     `BorrowerNamePort.matchingIds`), `page` (default 0), `size` (default 20, max 100).
   - Rows: loans with `disbursed_on <= to`, ordered by `loan_number`.
   - Columns: Loan No, Borrower, Branch, Product, Disbursed On, Disbursed, Paid (`from..to`), Outstanding (`to`),
     Penalty Charged (`from..to`), Penalty Paid (`from..to`), Penalty Due (`to`), Overdue (`to`), Advance (`to`),
     Days Overdue (`to`), Status (`to`), Migrated (Yes / No).
   - Totals over **all** matching rows: Disbursed, Paid, Outstanding, Penalty Due, Overdue, Advance.
7. **Daily Collection Report (`DAILY_COLLECTION`).**
   - Filters: `asOf` (default today; `<= today`), `branchId?`. Not paged on screen: the Summary tab loads first, the
     other tabs are paged (`sheet`, `page`, `size`).
   - **Summary** (all as of `asOf`): Funds Deployed (principal of loans disbursed on or before `asOf` and not closed
     on `asOf`), Total Collected (instalment money up to `asOf`), Outstanding, Expected Today (`SUM(amount_due)` with
     `due_date = asOf` on loans not closed on `asOf`), Collected Today (`SUM(r.amount)` with `receipt_date = asOf`),
     split into EMI / Penalty / Fees / Other by allocation kind, Overdue, Advance, Month Expected (instalments due
     `1st..asOf`), Month Collected (instalment money `1st..asOf`), Month Shortfall (`max(0, expected − collected)`),
     Efficiency % (**EMI collected today ÷ Expected Today**, rule 4). One line per branch, plus a total.
   - **Loan Details:** loans not closed on `asOf`, plus loans with a receipt dated `asOf`. Columns: Loan No,
     Borrower, Branch, Disbursed, Today's EMI, Today Paid, Today EMI Paid, Today Penalty Paid, EMI Only (Yes / No,
     `loan_receipt.emi_only`), Total Paid, Outstanding, Overdue, Advance, Due Till Date (instalments due `<= asOf`),
     Received Till Date, Total Penalty Paid, Total Penalty Due, Status, Last Collection Date, Migrated.
   - **Monthly Dues:** per loan, the unpaid part of instalments grouped by the month of `due_date`, for instalments
     due up to the end of `asOf`'s month. One column per month (`MMM-yyyy`) that has dues, a Total column, a total row.
   - **Defaulters Till Date:** the same table for instalments due `<= asOf`, plus Penalty Due and Total.
   - **Previous Months Defaulters:** the same, only months before `asOf`'s month.
   - At most the 24 latest months get a column; older dues go into one "Older" column.
8. **Overdue EMI Report (`OVERDUE_EMI`).**
   - Filters: `asOf` (default today; `<= today`), `branchId?`, `minDaysOverdue?` (≥ 1; default 1),
     `maxDaysOverdue?` (≥ min), `minOverdueAmount?` (≥ 0), `page`, `size`.
   - Rows: loans not closed on `asOf` with Days Overdue in the range and Overdue ≥ the minimum; worst first
     (Days Overdue desc, then Loan No).
   - Columns: Loan No, Borrower, Mobile, Branch, Agent (`LoanOwnership.holdersOf` on `asOf`; "—" when none), Loan
     Amount, Paid Till Date, Paid This Month (`1st..asOf`), Overdue Instalments, Overdue Amount, Penalty Due, Total
     Receivable (`Overdue Amount + Penalty Due`), Oldest Unpaid Due Date, Days Overdue, Migrated.
   - Totals over all matching rows: Overdue Amount, Penalty Due, Total Receivable, loan count.
9. **Agent Efficiency Report (`AGENT_EFFICIENCY`)** (decision K2: credit goes to the holder on the day).
   - Filters: `from`, `to` (default 1st of this month..today; `to <= today`; span ≤ 366 days), `branchId?`, `agentId?`.
   - **Holder of a loan on day `d`** = the `T-36` assignment covering `d`, a temporary cover winning over the
     permanent holder; nobody → the **Unassigned** bucket. Read in one batch through the new
     `LoanOwnership.holdersBetween` (§6). `GROUP` has no provider until `T-42`, so every group figure is Unassigned.
   - Per agent: **Loans** (held on `to`), **Expected** (`SUM(amount_due)` of instalments due on a day in
     `[from, to]` that the agent held the loan), **Collected** (instalment money of receipts dated on a held day),
     **Efficiency %** (rule 4), **Advance** (`max(0, collected − expected)`), **Penalty Collected** (penalty
     allocations of those receipts), **Missed Count / Missed Amount** (instalments due on a held day in
     `[from, min(to, today − 1)]` not fully paid by their due date: `amount_due − paid(i, due_date)`), **Overdue**
     (Overdue (`to`) of loans held on `to`), **Collected for others** (money on receipts with `collected_by` = the
     agent on days the agent did not hold the loan; shown, not part of Efficiency).
   - Total row = sum of every agent and Unassigned; its Advance is the sum of the rows' Advance.
   - Tabs / sheets: `Agents`, `Day by day` (date, agent, expected, collected), `Missed` (loan, borrower, agent, due
     date, missed amount), `Receipts` (date, receipt no, loan, credited agent, collected by, EMI part, penalty part).

**Exports and log**

10. **Exports.** `XLSX` (Apache POI `SXSSFWorkbook`) and `PDF` (OpenPDF) through `ReportExporter`. More than
    **5,000** rows in any sheet → 400 `EXPORT_LIMIT_EXCEEDED` before a byte is written (same cap and status as
    `T-21`, owner 2026-12-24). Count first, then log, then stream.
11. **Letterhead (L5).** Every export, including the two `T-21` exports, carries: the logo
    (`classpath:branding/logo.png`; PDF only; skipped when the file is absent), "Shreenidhi Finance", the report
    title, the workspace, a filter line (for example "From 01-12-2026 to 24-12-2026 · Branch: All"), "Generated
    dd-MM-yyyy HH:mm IST", and in PDF "Page x of y". In Excel the block is rows 1–4 above a frozen header row.
12. **Download log.** One insert-only row per event in `sn_core.report_download_log`:
    - `SCREEN`: when a report is run from page 0 (paging does not add rows; owner 2026-12-24).
    - `XLSX` / `PDF`: every export, also `LOAN_ACCOUNTS` and `LOAN_STATEMENT` from `T-21`.
    - `EMAIL`: every scheduled or run-now dispatch, `user_id = SystemUser.ID` for scheduled runs.
    - Columns: `user_id`, `report_code`, `loan_type`, `format`, `branch_id` (the branch filter; null = all in scope),
      `row_count`, `at`, `filters_json`. `filters_json` holds dates, branch, status, the overdue filters, `agentId`,
      `scheduleId` and `hasSearch` (true / false). **The search text `q` is never stored** (it can be a name or phone).
    - The row is written in its own transaction on the primary; if it fails, the request fails
      (`be-main/.../serviceimpl/efficiency/AgentEfficiencyServiceImpl.java:195-196`).

**Schedules**

13. **Schedule.** One row per `(report_code, loan_type, branch_key)`; duplicate → 409 `SCHEDULE_ALREADY_EXISTS`.
    `loan_type` is the caller's workspace. Only the four report codes can be scheduled. Attachment is always `XLSX`.
    - `frequency`: `DAILY` (no day), `WEEKLY` (`dayOfWeek` `MON`..`SUN` required), `MONTHLY` (`dayOfMonth` 1..31
      required; the run day is `min(dayOfMonth, days in the month)`, so 31 is the last day).
    - `runTime`: IST `HH:mm`.
    - `recipients`: 1..20 addresses, trimmed, lower-cased, no duplicates, joined by `,`, ≤ 1000 characters. Each
      address's domain must be in the setting `report.email_allowed_domains` (comma-separated; owner 2026-12-24).
      Outside it, or the setting empty → 400 `RECIPIENT_DOMAIN_NOT_ALLOWED`.
    - `period` (stored in `filters_json`):

      | Report | Allowed `period` | Default |
      |---|---|---|
      | `DAILY_COLLECTION`, `OVERDUE_EMI` | `RUN_DATE` (as of the run date), `PREVIOUS_DAY` | `RUN_DATE` |
      | `LOAN_REPORT`, `AGENT_EFFICIENCY` | `MONTH_TO_DATE` (1st..run date), `PREVIOUS_MONTH`, `PREVIOUS_7_DAYS` | `MONTH_TO_DATE` |

      `OVERDUE_EMI` also stores `minDaysOverdue`, `maxDaysOverdue`, `minOverdueAmount`.
    - `next_run_at` = the first slot strictly after now; recomputed on create, update and activate. Activating also
      sets `retry_count = 0`.
    - Every create, update and toggle writes `audit_log` (`AuditLogService`, table `report_schedule`).
    - Stale `version` → 409 `CONCURRENT_MODIFICATION`.
14. **Dispatch job** (`ReportDispatchJob`, cron `0 */15 * * * *`, zone `Asia/Kolkata`).
    - Reads schedules with `active = 1 AND next_run_at <= now`.
    - **Lock:** one `JobRunner.runOnce` per schedule and slot: job name `report-dispatch:<scheduleId>:<HHmm of
      next_run_at>`, run date = the date of `next_run_at`. `JobRunner` allows one success per name and date and lets
      a later tick take over a `FAILED` row (`JobRunner.java:66-153`), so two replicas never send the same slot and a
      failed slot is retried by the next tick.
    - **One slot, one transaction:** build the filters from `period` and the slot date; run the report as the system
      user over the schedule's branch (or all branches) and loan type; write the `XLSX` to `FileStore`
      (`FileCategory.REPORT_EXPORT`); enqueue one outbox row per recipient (rule 15); write the `EMAIL` download-log
      row; set `last_run_at = now`, `retry_count = 0`, `next_run_at` = next slot after now.
    - **No rows:** an `OVERDUE_EMI` run with no matching loan sends nothing and writes no log row; the schedule
      still advances (`be-main/.../ReportSchedulerServiceImpl.java:223-232`).
    - **Missed slots** (app was down): one run for the due slot; `next_run_at` is computed from now, never replayed.
    - **Failure** (decision K4: 3 retries, then an alert): the slot's transaction rolls back; in a separate
      transaction `retry_count` goes up by one. While `retry_count <= report.email_max_retries` (3) the schedule
      stays due and the next tick retries. After the third retry fails: `retry_count = 0`, `next_run_at` = next
      slot, and one alert mail (rule 16). `EXPORT_LIMIT_EXCEEDED` is not retried: alert at once and advance.
    - **Run now** (`POST .../run-now`): the same slot work inside the request, for the caller, without the job
      lock; it does not change `next_run_at` or `retry_count`; it sets `last_run_at`. Answer: 202 with
      `{ recipients, rowCount }`. A failure is returned to the caller (no retry, no alert).

**Mail**

15. **Outbox mail** (decision `A4`). A mail is one `notification_outbox` row per recipient: `channel = EMAIL`,
    `to_address`, `template_code`, and `payload_json = { "subject", "model": {…}, "attachment": { "fileKey",
    "fileName", "contentType" } | null }`. `OutboxDispatchJob` (`core.notify`, every 60 seconds, not in the
    `migrate` profile):
    - Takes due rows (`status = PENDING`, `channel = EMAIL`, `send_after <= now`) one at a time with
      `SELECT … FOR UPDATE SKIP LOCKED`, so replicas never send the same row. At most 50 rows per run.
    - Loads the attachment from `FileStore`, renders `classpath:mail/<template_code>.html` (`MailTemplates`), sends
      through `Mailer`.
    - Success: `SENT`, `sent_at = now`. Failure: `attempts + 1`, `last_error` = the exception class and SMTP code
      only (no address, no body); while `attempts <= report.email_max_retries` → `send_after = now + 15 minutes`;
      after that → `FAILED` and one alert (rule 16).
    - When a row ends (`SENT` or `FAILED`) and no other `PENDING` row names the same `fileKey`, the file is deleted.
    - `SMS` and `WHATSAPP` rows are left alone (`T-48`).
    - Templates: `report-scheduled` (report name, workspace, branch, period, row count) and
      `report-schedule-failed` (report name, workspace, branch, slot, reason code). **No borrower data in a mail body.**
16. **Alert.** Recipients = setting `report.email_alert_recipients` (comma-separated); when empty, the email of every
    active user holding role `ADMIN`. The alert is an outbox row with `template_code = report-schedule-failed`.
    A failed alert row is only marked `FAILED` and logged; it never raises another alert.
17. **SMTP mailer.** `SmtpMailer implements Mailer` (`common.mail`), active when `app.mail.provider = smtp` and the
    profile is not `dev` / `test` (`LoggingMailer` keeps those). Settings from env: `MAIL_HOST`, `MAIL_PORT`
    (default 587), `MAIL_USERNAME`, `MAIL_PASSWORD`; STARTTLS required; connect / read / write timeout 10 s. Works
    with the Brevo SMTP relay that legacy uses (`be-main/.../service/impl/DailyCollectionServiceImpl.java:282`).

**Datasource**

18. **Read-only datasource (`A3`).** A second Hikari pool `sn-report` (read-only, user `sn_report`) from
    `REPORT_DB_HOST`, `REPORT_DB_USER`, `REPORT_DB_PASSWORD` (already set in `infra/azure/modules/containerapps.bicep:203-205`).
    When `REPORT_DB_HOST` is blank (dev, test, CI) the primary pool is used; in the `prod` profile a blank host stops
    the start.
    - The four reports read only through `ReportJdbc` (a `NamedParameterJdbcTemplate` over that pool). All
      statements of one report run in one read-only transaction (one snapshot), timeout 30 s.
    - The two `T-21` export methods (`LoanAccountExportService.exportList`, `.exportStatement`) are JPA code; they
      are switched by `@OnReportDatasource`: the application `DataSource` becomes a routing datasource
      (primary / report) and the annotation routes that transaction to the report pool. The `T-21` screens stay on
      the primary.
    - Small lookups through ports (`LoanOwnership`, `BorrowerNamePort`, branch and staff names) stay on the primary.
    - ArchUnit: classes in `..reports.query..` do not depend on `jakarta.persistence..`,
      `org.springframework.data.repository..` or `javax.sql.DataSource`; only `ReportJdbc` touches the pool.

## 3. Legacy behaviour (reference)

`BM` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `BG` = the same path in `be-gl` (**untested in
legacy**), `FM` = `fe-main/src`, `FG` = `fe-gl/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Loan Report: `POST /api/reports/loan-report`, from / to dates, no permission check | `BM/controller/ReportController.java:12-19` | Changed: `GET`, action, scope |
| 2 | Loan Report rows: loans with `loan_start_date < endDate`; Paid = all `loan_transaction.paid_amount` up to the end date (penalty included); Outstanding = stored `total_outstanding_amount` | `BM/repository/ReportRepository.java:66-93` | No: rule 4 |
| 3 | Loan Report Overdue / Advance = `daily EMI × days since start` compared with paid till date; closed loans keep growing | `BM/service/impl/ReportServiceImpl.java:64-78` | No: per instalment, stops at closing |
| 4 | Loan Report totals: disbursed, paid, outstanding, penalty, overdue, advance | `BM/service/impl/ReportServiceImpl.java:93-126` | Yes |
| 5 | Daily Collection: `GET /api/daily-collections/report`, `POST /send-email`, no permission check | `BM/controller/DailyCollectionController.java:13-31` | Changed |
| 6 | Daily workbook sheets: Summary, Loan Details, Monthly Closer Report, Till Date Monthly Defaulter, Previous Months Defaulters | `BM/service/impl/DailyCollectionServiceImpl.java:451,832,1125,1628,2043` | Yes, renamed (rule 7) |
| 7 | Loan Details: 18 columns | `BM/service/impl/DailyCollectionServiceImpl.java:849-856` | Yes, plus Branch and Migrated |
| 8 | Month-wise dues: daily EMI spread over months, payments applied oldest month first; only months with dues get a column | `BM/service/impl/DailyCollectionServiceImpl.java:123-185,1186-1200` | Changed: unpaid instalments by due month |
| 9 | Summary "Collection Efficiency" = total paid ÷ total disbursed | `BM/service/impl/DailyCollectionServiceImpl.java:591-597` | No: EMI collected today ÷ expected today |
| 10 | Overdue EMI (scheduled mail only): active loans; filters `startDays`, `endDays`, `dueAmount` | `BM/serviceimpl/reportScheduler/BusinessReportGenerator.java:106-131,157-160` | Yes, as screen filters too |
| 11 | Overdue EMI figures from stored totals: paid till date, penalty, cumulative due | `BM/serviceimpl/reportScheduler/BusinessReportGenerator.java:266-325` | No: rule 4 |
| 12 | "Days Overdue" = `(total repayable − paid) ÷ daily EMI`, i.e. instalments left | `BM/serviceimpl/reportScheduler/BusinessReportGenerator.java:362-384` | No: oldest unpaid due date |
| 13 | "Today Collection" = daily EMI; "Total Collection" = cumulative due + daily EMI | `BM/serviceimpl/reportScheduler/BusinessReportGenerator.java:327-353` | No: columns renamed to what they hold |
| 14 | Group Overdue EMI is a copy that reads business loans | `BM/serviceimpl/reportScheduler/GroupReportGenerator.java` | No: reads `sn_group` |
| 15 | Agent Efficiency endpoints, guarded by role names | `BM/controller/report/AgentEfficiencyController.java:28-63` | Changed: actions |
| 16 | Efficiency rules: holder on the day; expected = daily EMI per held day; collected credited to the agent on the payment, else the holder; missed = due days up to `min(to, yesterday)` not paid on time | `BM/serviceimpl/efficiency/EfficiencyCalculator.java:25-36,304-398` | Changed: collected goes to the holder (K2) |
| 17 | Efficiency % = `min(100, collected ÷ expected × 100)`, 1 decimal; advance = `max(0, collected − expected)`; total advance = sum of rows | `BM/serviceimpl/efficiency/EfficiencyCalculator.java:228-286,483-495` | Yes |
| 18 | Period clipped to `[go-live, today]` | `BM/serviceimpl/efficiency/EfficiencyCalculator.java:55-90` | No: all history (K3); `to <= today` kept |
| 19 | Branch scope: admin all or one branch; others only their branches | `BM/serviceimpl/efficiency/AgentEfficiencyServiceImpl.java:229-256` | Yes, as data scope |
| 20 | Download log: written by Agent Efficiency exports only; a log failure fails the download | `BM/serviceimpl/efficiency/AgentEfficiencyServiceImpl.java:195-203`; `be-main/src/main/resources/db/migration/V13__R-02_agent_efficiency.sql:5-14` | Yes, for every report and format |
| 21 | Group Agent Efficiency: credit to the centre's current agent; expected per EMI due in the period; missed = EMI not fully paid by its due date | `BG/serviceimpl/groupLoans/efficiency/GroupEfficiencyCalculator.java:20-31` | Changed: holder on the day (after `T-42`) |
| 22 | Report scheduler: one config per loan type and report type; `PUT` and `GET`; no permission check | `BM/controller/reportScheduler/ReportSchedulerController.java:10-29`; `BM/serviceimpl/reportScheduler/ReportSchedulerServiceImpl.java:55-77` | Changed: per branch too, actions |
| 23 | Scheduled types: Overdue EMI, Daily Collection, and placeholders Monthly and Penalty | `BM/serviceimpl/reportScheduler/BusinessReportGenerator.java:77-94` | Changed: the four real reports |
| 24 | Runner every minute, no lock; on failure logs `FAILED` and moves to the next slot; no rows → `NO_DATA`, no mail | `BM/Scheduler/reportScheduler/ReportSchedulerRunner.java:16`; `BM/serviceimpl/reportScheduler/ReportSchedulerServiceImpl.java:194-282` | Changed: lock, 3 retries, alert; `NO_DATA` kept |
| 25 | Next run: daily; weekly by day name; monthly `min(day, month length)` or `LAST_DAY` | `BM/serviceimpl/reportScheduler/ReportSchedulerServiceImpl.java:313-392` | Yes (`31` = last day) |
| 26 | Second scheduler for the Daily Collection mail: every minute, in UTC; on a send failure the next run time is not moved, so it retries every minute for ever | `BM/controller/EmailScheduleConfigController.java:11-45`; `BM/service/impl/EmailScheduleRunner.java:52-143` | No: one scheduler, IST, retry cap |
| 27 | Mail sent straight through the Brevo API inside the job | `BM/service/impl/DailyCollectionServiceImpl.java:282` | Changed: outbox + SMTP |
| 28 | Screens | `FM/pages/LoanReportGenerator.jsx`, `FM/pages/Reports.jsx`, `FM/pages/AgentEfficiency.jsx`, `FM/pages/schedule_BL_Overdue_EmiReport.jsx`, `FG/GroupLoanComponents/Admin/AgentEfficiency/GroupAgentEfficiency.jsx` | Replaced (§9) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Reports written per loan type; three missing for group, one reading the wrong tables | One implementation for both | `architecture.md:273`; `05-reports.md` |
| D2 | Stored running totals, as of now | Computed from instalments, allocations and charges as of the report date; stops at closing | `05-reports.md` "One rule per figure" |
| D3 | Penalty money counted as paid EMI | Instalment, penalty and fee money separated by allocation kind | `T-08` allocation kinds |
| D4 | "Days Overdue" = instalments left | Report date − oldest unpaid due date | `05-reports.md` row 3 |
| D5 | Daily "efficiency" = paid ÷ disbursed | EMI collected today ÷ expected today, capped at 100 | Owner review 2026-12-24 |
| D6 | Month-wise dues by spreading the daily EMI | Unpaid instalments grouped by due month | Instalment rows exist now (`T-09`) |
| D7 | Efficiency: collected credited to the agent on the payment | Credited to the loan's holder on the receipt date; "Collected for others" shown apart | K2, owner 2026-12-24 |
| D8 | Efficiency clipped to go-live | All history; loans carry a Migrated flag | K3, owner 2026-12-24 |
| D9 | Two schedulers, every minute, no lock, one retries for ever | One table, one job every 15 minutes, lock per slot, 3 retries then an alert | K4, owner 2026-12-24 |
| D10 | Any address can receive reports | Only domains in `report.email_allowed_domains` | Owner 2026-12-24 (borrower data in the files) |
| D11 | Mail sent inside the job through a vendor API | Outbox row, dispatcher, SMTP `Mailer` | Decision `A4` |
| D12 | Log for one report's exports | Log for every report, format, scheduled mail and first screen page | J9; owner 2026-12-24 |
| D13 | No permission or scope on three reports | Action on every endpoint, `ALL` / `BRANCH` / `OWN` | CLAUDE.md rule 5 |
| D14 | Placeholder Monthly and Penalty reports | Dropped | `features.md` Q5 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.report_schedule` | Unchanged (`V26`) | `filters_json` holds `period` and the Overdue EMI filters |
| `sn_core.report_download_log` | **Changed** | `branch_id BIGINT NULL` + index, for the `BRANCH` scope (rule 3) |
| `sn_core.permission`, `role_permission` | New rows | 9 codes, sort 700–708, `ADMIN` granted with scope `ALL` |
| `sn_core.menu_item` | New rows | group `reports` (500); items `reports-hub` (510), `report-schedules` (520), `report-downloads` (530) |
| `sn_core.app_setting` | New rows | `report.email_max_retries` (INT, 3), `report.email_alert_recipients` (TEXT, null), `report.email_allowed_domains` (TEXT, null) |

**File number:** `V27` is also drafted on the unmerged `T-35` and `T-52` branches, so `V27__T-26_reports_seeds.sql` uses `V27` while `develop` stops at `V26` (`T-54`); if either merges first, renumber to the next free version on `develop`.

```sql
-- backend/src/main/resources/db/migration/V27__T-26_reports_seeds.sql
-- T-26: download-log branch column, report permissions, ADMIN grants, Reports menu, mail settings.
-- report_schedule and report_download_log were created in V26 (T-54). created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

ALTER TABLE sn_core.report_download_log
    ADD COLUMN branch_id BIGINT NULL AFTER loan_type,
    ADD KEY ix_report_download_branch_at (branch_id, at);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.view', 'SCREEN', NULL, 'Reports: open Reports', 'BOTH', 700, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.view');

SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, v.kind, @report_view, v.label, 'BOTH', v.sort_order, v.scope_applies, @now, 1
  FROM (SELECT 'report.loan.view' AS code, 'SCREEN' AS kind, 'Reports: view Loan Report' AS label, 701 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'report.daily_collection.view', 'SCREEN', 'Reports: view Daily Collection Report', 702, 1
        UNION ALL SELECT 'report.overdue_emi.view',      'SCREEN', 'Reports: view Overdue EMI Report',      703, 1
        UNION ALL SELECT 'report.agent_efficiency.view', 'SCREEN', 'Reports: view Agent Efficiency Report', 704, 1
        UNION ALL SELECT 'report.export',                'BUTTON', 'Reports: download Excel and PDF',       705, 0
        UNION ALL SELECT 'report.schedule.view',         'SCREEN', 'Reports: view Report Schedules',        706, 1
        UNION ALL SELECT 'report.download_log.view',     'SCREEN', 'Reports: view the download log',        708, 1) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

SET @report_schedule_view = (SELECT id FROM sn_core.permission WHERE code = 'report.schedule.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.schedule.manage', 'BUTTON', @report_schedule_view, 'Reports: add, edit, pause or run Report Schedules', 'BOTH', 707, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.schedule.manage');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('report.view', 'report.loan.view', 'report.daily_collection.view', 'report.overdue_emi.view',
                  'report.agent_efficiency.view', 'report.export', 'report.schedule.view',
                  'report.schedule.manage', 'report.download_log.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'reports', 'GROUP', NULL, 'menu.reports', 'Reports', NULL, 'report', NULL, 'BOTH', 500, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.menu_item WHERE item_key = 'reports');

SET @g_reports = (SELECT id FROM sn_core.menu_item WHERE item_key = 'reports');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT v.item_key, 'ITEM', @g_reports, CONCAT('menu.', v.item_key), v.label, v.path, v.icon, p.id, 'BOTH', v.sort_order, 0, @now, 1
  FROM (SELECT 'reports-hub' AS item_key, 'Reports' AS label, '/app/reports' AS path, 'report' AS icon, 'report.view' AS code, 510 AS sort_order
        UNION ALL SELECT 'report-schedules', 'Report Schedules', '/app/reports/schedules', 'schedule', 'report.schedule.view',     520
        UNION ALL SELECT 'report-downloads', 'Download Log',     '/app/reports/downloads', 'history',  'report.download_log.view', 530) v
  JOIN sn_core.permission p ON p.code = v.code
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = v.item_key);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT v.k, v.val, v.t, v.n, v.d, @now, 1
  FROM (SELECT 'report.email_max_retries' AS k, '3' AS val, 'INT' AS t, 0 AS n, 'Retries after a failed scheduled report or mail before an alert (K4)' AS d
        UNION ALL SELECT 'report.email_alert_recipients', NULL, 'TEXT', 1, 'Comma-separated emails told when a scheduled report fails; empty = active ADMIN users'
        UNION ALL SELECT 'report.email_allowed_domains',  NULL, 'TEXT', 1, 'Comma-separated email domains allowed as report recipients; empty = no schedule can be saved') v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting s WHERE s.setting_key = v.k);
```

Role → action seeds: `ADMIN` only, as every ticket so far; other roles get them on the Roles screen.

Data from legacy: none in this ticket. Legacy `report_scheduler_config`, `email_schedule_config`, their logs and
`report_download_log` are **not** carried over (operational history; recipients must pass the new domain rule).
Schedules are set up again by an admin after go-live. To be recorded in the `T-45` mapping as "not migrated".

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ReportPermissions` | `reports` | New | the 9 `@PermissionDef` constants of rule 1 |
| `ReportCode` | `reports` | New | `LOAN_REPORT`, `DAILY_COLLECTION`, `OVERDUE_EMI`, `AGENT_EFFICIENCY` (schedulable); `LOAN_ACCOUNTS`, `LOAN_STATEMENT` (log only) |
| `ReportJdbc`, `ReportDatasourceConfig`, `OnReportDatasource`, `ReportRoutingDataSource` | `reports.query` | New | rule 18 |
| `FigureSql` | `reports.query` | New | the SQL fragments of rule 4, used by all four reports |
| `LoanReportService`, `DailyCollectionReportService`, `OverdueEmiReportService`, `AgentEfficiencyReportService` | `reports.query` | New | one per report; each has `run(filter, scope)` for the screen and `document(filter, scope)` → `ExportDocument` |
| `LoanReportRow` | `reports.api` | New | `loanId`, `loanNumber`, `borrowerName`, `branchName`, `productName`, `disbursedOn`, `disbursed`, `paid`, `outstanding`, `penaltyCharged`, `penaltyPaid`, `penaltyDue`, `overdue`, `advance`, `daysOverdue`, `status`, `migrated` |
| `LoanReportResponse` | `reports.api` | New | `rows`, `page`, `size`, `totalRows`, `totals { disbursed, paid, outstanding, penaltyDue, overdue, advance }` |
| `DailySummary` | `reports.api` | New | `asOf`, `fundsDeployed`, `totalCollected`, `outstanding`, `expectedToday`, `collectedToday`, `emiPaidToday`, `penaltyPaidToday`, `feePaidToday`, `otherPaidToday`, `overdue`, `advance`, `monthExpected`, `monthCollected`, `monthShortfall`, `efficiencyPercent` (nullable), `branches[]` (same figures per `branchId`, `branchName`) |
| `DailyLoanRow` | `reports.api` | New | `loanId`, `loanNumber`, `borrowerName`, `branchName`, `disbursed`, `todayEmi`, `todayPaid`, `todayEmiPaid`, `todayPenaltyPaid`, `emiOnly`, `totalPaid`, `outstanding`, `overdue`, `advance`, `dueTillDate`, `receivedTillDate`, `totalPenaltyPaid`, `totalPenaltyDue`, `status`, `lastCollectionDate`, `migrated` |
| `MonthlyDuesSheet` | `reports.api` | New | `months[]` (`yyyy-MM`, plus `OLDER`), `rows[] { loanId, loanNumber, borrowerName, dues{month→amount}, penaltyDue?, total }`, `totals{month→amount}`, `page`, `size`, `totalRows` |
| `OverdueEmiRow` | `reports.api` | New | `loanId`, `loanNumber`, `borrowerName`, `mobile`, `branchName`, `agentName`, `loanAmount`, `paidTillDate`, `paidThisMonth`, `overdueInstalments`, `overdueAmount`, `penaltyDue`, `totalReceivable`, `oldestUnpaidDueDate`, `daysOverdue`, `migrated` |
| `OverdueEmiResponse` | `reports.api` | New | `rows`, `page`, `size`, `totalRows`, `totals { overdueAmount, penaltyDue, totalReceivable, loans }` |
| `AgentEfficiencyRow` | `reports.api` | New | `agentUserId` (null = Unassigned), `agentName`, `loans`, `expected`, `collected`, `efficiencyPercent` (nullable), `advance`, `penaltyCollected`, `missedCount`, `missedAmount`, `overdue`, `collectedForOthers` |
| `AgentEfficiencyResponse` | `reports.api` | New | `from`, `to`, `rows`, `total`, `days[] { date, agentUserId, expected, collected }`, `missed[] { loanNumber, borrowerName, agentUserId, dueDate, amount }`, `receipts[] { receiptDate, receiptNumber, loanNumber, creditedAgentUserId, collectedBy, emiPart, penaltyPart }` |
| `ReportSchedule`, `ReportScheduleRepository`, `ScheduleFrequency`, `SchedulePeriod` | `reports.schedule` | New | entity on `sn_core.report_schedule` with `@Version` |
| `ReportScheduleRequest` | `reports.api` | New | `reportCode`, `branchId` (nullable), `frequency`, `runTime` (`HH:mm`), `dayOfWeek?`, `dayOfMonth?`, `recipients[]`, `period`, `minDaysOverdue?`, `maxDaysOverdue?`, `minOverdueAmount?`, `active`, `version` (update only). **No `loanType`.** |
| `ReportScheduleDto` | `reports.api` | New | the request fields + `id`, `loanType`, `branchName`, `lastRunAt`, `nextRunAt`, `retryCount`, `version` |
| `NextRunCalculator`, `ReportScheduleService`, `ScheduledReportRunner`, `ReportDispatchJob` | `reports.schedule` | New | rules 13–14 |
| `ReportDownloadLog`, `ReportDownloadLogRepository`, `DownloadFormat`, `DownloadLogService` | `reports.log` | New | insert-only entity; the service implements `DownloadLogPort` |
| `DownloadLogRow` | `reports.api` | New | `id`, `at`, `userId`, `userName`, `reportCode`, `loanType`, `format`, `branchId`, `branchName`, `rowCount`, `filters` |
| `DownloadLogPort` | `common.reports` | New | `record(reportCode, loanType, format, branchId, rowCount, filters)`; lets `ledger` log without importing `reports` |
| `LoanOwnership`, `LoanTypeOwnership` | `ledger.posting` | Changed | new `holdersBetween(loanType, loanIds, from, to)` → `List<AgentHeldPeriod(loanId, agentUserId, agentName, from, to)>`, merged, non-overlapping; default empty |
| `BusinessLoanOwnership` | `business.agents` | Changed | implements `holdersBetween` in one query per 500 loan ids, cover wins (`T-36`) |
| `LoanAccountExportService` | `ledger.accounts` | Changed | `@OnReportDatasource`; calls `DownloadLogPort`; passes the filter line for the letterhead |
| `ExportDocument` | `reports.export` | Changed | new `List<String> headerLines` (filter line); the old 4-argument constructor stays |
| `PdfDocumentWriter`, `ExcelDocumentWriter` | `reports.export` | Changed | letterhead (rule 11); page x of y |
| `OutboxDispatchJob`, `OutboxMailPayload` | `core.notify` | New | rule 15 |
| `NotificationOutboxRepository` | `core.notify.domain` | Changed | `claimNextDue` (`FOR UPDATE SKIP LOCKED`), `countPendingByFileKey` |
| `SmtpMailer`, `SmtpMailProperties` | `common.mail` | New | rule 17 |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/reports/loan` | `report.loan.view` | `from`, `to`, `branchId?`, `status?`, `q?`, `page`, `size` | `LoanReportResponse` | 400 `INVALID_FILTER`; 403 `FORBIDDEN`, `SCOPE_NOT_ALLOWED` |
| `GET` | `/api/reports/loan/export` | `report.export` (+ `report.loan.view` in the service) | `format` (`XLSX` / `PDF`), same filters | file | 400 `INVALID_FILTER`, `EXPORT_LIMIT_EXCEEDED`; 403 |
| `GET` | `/api/reports/daily-collection` | `report.daily_collection.view` | `asOf?`, `branchId?` | `DailySummary` | 400 `INVALID_FILTER`; 403 |
| `GET` | `/api/reports/daily-collection/sheet` | `report.daily_collection.view` | `sheet` (`LOAN_DETAILS`, `MONTHLY_DUES`, `DEFAULTERS_TILL_DATE`, `PREVIOUS_MONTHS`), `asOf?`, `branchId?`, `page`, `size` | page of `DailyLoanRow`, or `MonthlyDuesSheet` | 400; 403 |
| `GET` | `/api/reports/daily-collection/export` | `report.export` (+ view) | `format`, `asOf?`, `branchId?` | 5-sheet file | 400; 403 |
| `GET` | `/api/reports/overdue-emi` | `report.overdue_emi.view` | `asOf?`, `branchId?`, `minDaysOverdue?`, `maxDaysOverdue?`, `minOverdueAmount?`, `page`, `size` | `OverdueEmiResponse` | 400; 403 |
| `GET` | `/api/reports/overdue-emi/export` | `report.export` (+ view) | `format`, same filters | file | 400; 403 |
| `GET` | `/api/reports/agent-efficiency` | `report.agent_efficiency.view` | `from?`, `to?`, `branchId?`, `agentId?` | `AgentEfficiencyResponse` | 400; 403 |
| `GET` | `/api/reports/agent-efficiency/export` | `report.export` (+ view) | `format`, same filters | 4-sheet file | 400; 403 |
| `GET` | `/api/reports/schedules` | `report.schedule.view` | `branchId?`, `active?` | `List<ReportScheduleDto>` of the caller's workspace | 403 |
| `POST` | `/api/reports/schedules` | `report.schedule.manage` | `ReportScheduleRequest` | 201 `ReportScheduleDto` | 400 `VALIDATION_FAILED`, `RECIPIENT_DOMAIN_NOT_ALLOWED`; 403; 409 `SCHEDULE_ALREADY_EXISTS` |
| `PUT` | `/api/reports/schedules/{id}` | `report.schedule.manage` | `ReportScheduleRequest` + `version` | `ReportScheduleDto` | 400; 403; 404; 409 `SCHEDULE_ALREADY_EXISTS`, `CONCURRENT_MODIFICATION` |
| `POST` | `/api/reports/schedules/{id}/toggle` | `report.schedule.manage` | `{ version }` | `ReportScheduleDto` | 403; 404; 409 `CONCURRENT_MODIFICATION` |
| `POST` | `/api/reports/schedules/{id}/run-now` | `report.schedule.manage` | — | 202 `{ recipients, rowCount }` | 400 `EXPORT_LIMIT_EXCEEDED`; 403; 404 |
| `GET` | `/api/reports/downloads` | `report.download_log.view` | `reportCode?`, `format?`, `from?`, `to?`, `page`, `size` | page of `DownloadLogRow`, newest first | 400; 403 |

Acting user and workspace come from `CurrentUsers.require()`, never from the request. A schedule of the other
workspace → 404. The two `T-21` export endpoints keep their paths, actions and errors.

## 8. Service logic

1. **A report request.** Validate the filter (400 `INVALID_FILTER`) → resolve workspace and scope (rules 2–3) → run
   the report's statements through `ReportJdbc.inSnapshot(...)` → resolve names through the ports in batches of 500
   ids → for page 0 write the `SCREEN` log row (own transaction, primary) → return.
2. **An export.** Same checks → count → over the cap → 400 `EXPORT_LIMIT_EXCEEDED` → write the log row → build the
   `ExportDocument` with `RowSource`s that read in chunks of 500 loans → `ReportExporter.write` to the response.
3. **Schedule create / update / toggle** (`ReportScheduleService`, one transaction on the primary): scope check →
   validate frequency, day, period and recipients → set `loan_type` from the workspace → compute `next_run_at`
   (`NextRunCalculator`, IST) → save (unique key → 409) → `audit_log`.
4. **Dispatch tick** (`ReportDispatchJob`): for each due schedule call `JobRunner.runOnce(name, slotDate, body)`;
   the body is `ScheduledReportRunner.runSlot(schedule, slot)` (rule 14). A `RuntimeException` from one schedule is
   caught, `retry_count` is updated in a new transaction, and the loop goes on to the next schedule.
5. **Outbox tick** (`OutboxDispatchJob`): loop up to 50 times { one transaction: claim one row → send → update }.
6. **`T-21` exports:** `exportList` and `exportStatement` gain `@OnReportDatasource`, one `DownloadLogPort.record`
   call after the cap check (`branchId` = the branch filter, or the loan's branch for a statement), and the filter
   line for the letterhead.
7. **Configuration added** (`application.yml`, values from env, no secret in the file):
   `app.reports.datasource.{host,user,password}` ← `REPORT_DB_HOST`, `REPORT_DB_USER`, `REPORT_DB_PASSWORD`;
   `app.mail.smtp.{host,port,username,password}` ← `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`.
   `infra/azure/modules/containerapps.bicep` gets the four `MAIL_*` entries (`MAIL_PASSWORD` as a Key Vault secret
   reference `mail-password`) and `MAIL_PROVIDER=smtp`. `pom.xml` gets `spring-boot-starter-mail`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/reports/`: `ReportsPage.tsx` (tabs Loan, Daily Collection, Overdue EMI, Agent Efficiency; each tab shown only with its `.view` code), `ReportSchedulesPage.tsx` + `ScheduleDialog.tsx` (one form for add and edit), `DownloadLogPage.tsx`, `ReportExportButtons.tsx` (shown only with `report.export`). Uses the shared filter bar and the one money / date formatter (`T-25`, `T-00`). |
| Route + required action | `/app/reports` (`report.view`), `/app/reports/schedules` (`report.schedule.view`), `/app/reports/downloads` (`report.download_log.view`) |
| Menu entry | group `Reports` → `Reports`, `Report Schedules`, `Download Log`; not on the phone bar. `frontend/src/app/menuIcons.ts` gains `schedule` and `history`. |
| Schedule form | "All branches" is offered only with scope `ALL`. Period choices follow the chosen report (rule 13). The domain rule and a duplicate show as inline errors. "Run now" asks for confirmation. |
| Replaces legacy screens | `FM/pages/LoanReportGenerator.jsx`, `FM/pages/Reports.jsx`, `FM/pages/AgentEfficiency.jsx`, `FM/pages/schedule_BL_Overdue_EmiReport.jsx`, the same four in `FG/pages/`, `FG/GroupLoanComponents/Admin/AgentEfficiency/GroupAgentEfficiency.jsx` |

## 10. Edge cases

- `asOf` or `to` after today, `from > to`, span over 366 days, `minDaysOverdue < 1`, `maxDaysOverdue < minDaysOverdue` → 400 `INVALID_FILTER`.
- Loan closed, foreclosed or written off on or before the date → Outstanding, Overdue, Advance `0.00`, Days Overdue `0`; not in the Overdue EMI report. Reopened by a reversal (`closed_on` back to null, `T-38` rule 19) → treated as open again.
- Receipt dated the 5th, reversed on the 20th: a report as of the 10th counts it; as of the 20th it does not.
- A penalty payment never lowers Overdue; a waiver never raises Paid.
- A loan nobody held on a day → Unassigned in Agent Efficiency, "—" in the Overdue EMI Agent column.
- `GROUP` before `T-41` / `T-42`: borrower name "—" (`NoBorrowerNamePort`), `OWN` scope empty, Agent Efficiency all Unassigned. No error.
- `MONTHLY` day 31 → 28 / 29 February, 30 April, 31 again in May.
- Schedule edited while the job runs → the job's save loses to `@Version`; the slot counts as failed and is retried.
- App stopped during a slot → the `RUNNING` row is taken over after `app.jobs.stale-after` (`JobRunner`).
- Recipient domain removed from the setting later → existing schedules keep running; the next save is refused.
- SMTP down → outbox rows retry three times, 15 minutes apart, then `FAILED` and one alert per schedule slot.
- Export over 5,000 rows → 400, no log row, no partial file.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ReportFilterValidationTest` | every 400 case of §10; defaults (`asOf` = today, period = month to date) |
| U2 | `NextRunCalculatorTest` | daily before / after the time; weekly roll-over; monthly 31 in Jan → Feb (28, leap 29) → Mar; all in IST |
| U3 | `EfficiencyTest` | cap at 100; 1 decimal; null when expected is 0; never negative |
| U4 | `SchedulePeriodTest` | each `period` → the right dates for a slot date; a period not allowed for the report → 400 |
| U5 | `RecipientRulesTest` | trim, lower-case, duplicates, 21 addresses, 1001 characters, domain outside the setting, empty setting |
| U6 | `OutboxMailPayloadTest` | JSON round trip; `last_error` holds no address |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway + `PermissionCatalogueConsistencyTest` + `MenuSeedIntegrationTest` | — | 9 codes, `ADMIN` grants, menu group and 3 items, 3 settings, `branch_id` column; log table still insert-only for `sn_app` |
| I2 | `GET /api/reports/loan` | `ALL`, `BRANCH`, `OWN`; both workspaces | figures of rule 4 on a made-up ledger: receipt after `to` ignored; penalty payment does not lower Overdue; waiver lowers Penalty Due; closed loan stops; Status (`to`) from history; Migrated flag; totals over all pages; foreign branch 403 |
| I3 | Reversal as of dates | `ALL` | receipt on day 5, reversed on day 20: paid as of day 10, not paid as of day 20 |
| I4 | `GET /api/reports/daily-collection`, `/sheet`, `/export` | `ALL`, `BRANCH` | summary equals the sum of Loan Details; today's split by kind; efficiency uses EMI only; month columns only for months with dues, "Older" column; XLSX has the 5 named sheets with the same totals; ≤ 14 statements for the whole workbook |
| I5 | `GET /api/reports/overdue-emi` | `BRANCH`; both workspaces | Days Overdue from the oldest unpaid due date; early-paid instalment not overdue; the three filters; `GROUP` reads `sn_group` |
| I6 | `GET /api/reports/agent-efficiency` | `ALL`, `OWN` | holder changes mid-month and a temporary cover: expected and collected follow the holder of the day; receipt by a non-holder → "Collected for others"; missed only up to yesterday; Unassigned bucket; total row; `OWN` sees itself, foreign `agentId` 403 |
| I7 | Exports of all four + the two `T-21` exports | `report.export` with and without the `.view` code | valid XLSX and PDF bytes with the letterhead lines; 5,001 rows → 400; one log row each with `branch_id`; no `q` text in `filters_json` |
| I8 | Schedules CRUD, toggle | `ALL`, `BRANCH`, `OWN` | duplicate 409; `BRANCH` null or foreign branch 403; `OWN` 403; stale version 409; other workspace 404; domain rule 400; `audit_log` rows; `loan_type` from the workspace |
| I9 | `ReportDispatchJob` | system | due schedule → file stored, one outbox row per recipient, `EMAIL` log row, next slot set; second call in the same slot skipped (`job_run_log`); failing report → retried on the next 3 ticks, then alert row and next slot; Overdue EMI with no rows → no mail, advanced; run-now leaves `next_run_at` alone |
| I10 | `OutboxDispatchJob` | system | row sent with the attachment through a recording `Mailer` → `SENT`; failing mailer → 3 retries 15 minutes apart → `FAILED` + alert; two concurrent runs send a row once; file deleted after the last row; SMS row untouched |
| I11 | `SmtpMailer` | — | against an in-process SMTP test server (GreenMail): subject, HTML body, one attachment, STARTTLS |
| I12 | Datasource | — | with `REPORT_DB_*` set to a read-only user: a report query runs as that user; a `T-21` export runs as that user; an `INSERT` through `ReportJdbc` fails; `prod` profile with a blank host does not start (`ProdProfileIntegrationTest`) |
| I13 | `GET /api/reports/downloads` | `ALL`, `BRANCH`, `OWN` | filters; scope of rule 3; `SCREEN` row only for page 0 |
| I14 | All 15 endpoints (`EndpointSecurityTest`) | no login 401; no action 403; no workspace 403 | — |
| I15 | `ArchitectureTest` | — | `reports.query` rule (rule 18); `reports.export` still generic; `ledger` does not import `reports` outside `reports.export` |

**Playwright (`frontend/e2e/T-26-reports.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | all four `.view` codes + `report.export`, `ALL` | open `/app/reports`, each tab, change dates and branch, export Excel and PDF | requests carry the filters; money and dates in the one format; null efficiency shows "—"; export URLs correct |
| P2 | `report.schedule.view` + `.manage`, `BRANCH` | add a monthly schedule on day 31, edit, pause, run now | "All branches" not offered; period list follows the report; 409 and the domain error show inline |
| P3 | `report.download_log.view` | open the log, filter by report and format | paged rows |
| P4 | `report.loan.view` only | open `/app/reports` | one tab, no export buttons; `/app/reports/schedules` → `/unauthorized` |
| P5 | Daily Collection tab | open each of the four sheets | month columns come from the response; paging works |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Open the Daily Collection workbook and a Loan Report PDF in Excel, LibreOffice and a PDF reader | logo, header block, Indian digit grouping, ₹, five sheets, page x of y |
| M2 | On the test environment with real SMTP settings: run a schedule now | one mail per recipient with the attachment |

## 12. Rollback

Code: revert the PR; set `MAIL_PROVIDER=log` to stop mail at once without a deploy of code.
DB (as `sn_migrate`, then delete this file's row from `sn_core.flyway_schema_history`):
```sql
DELETE FROM sn_core.app_setting WHERE setting_key IN
    ('report.email_max_retries', 'report.email_alert_recipients', 'report.email_allowed_domains');
DELETE FROM sn_core.role_phone_bar WHERE menu_item_id IN
    (SELECT id FROM sn_core.menu_item WHERE item_key IN ('reports', 'reports-hub', 'report-schedules', 'report-downloads'));
DELETE FROM sn_core.menu_item WHERE item_key IN ('reports-hub', 'report-schedules', 'report-downloads');
DELETE FROM sn_core.menu_item WHERE item_key = 'reports';
DELETE FROM sn_core.role_permission WHERE permission_id IN (SELECT id FROM sn_core.permission WHERE code LIKE 'report.%');
DELETE FROM sn_core.permission WHERE code = 'report.schedule.manage';
DELETE FROM sn_core.permission WHERE code LIKE 'report.%' AND code <> 'report.view';
DELETE FROM sn_core.permission WHERE code = 'report.view';
ALTER TABLE sn_core.report_download_log DROP KEY ix_report_download_branch_at, DROP COLUMN branch_id;
```
Rows in `report_schedule`, `report_download_log` and `notification_outbox` stay (tables belong to `T-54` / `T-07`).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `report_download_log.branch_id`; `report.*` permissions, menu items, settings
- [ ] `docs/base/api.md`: the 15 `/api/reports/*` endpoints
- [ ] `docs/base/screens.md`: Reports, Report Schedules, Download Log
- [ ] `docs/base/features.md`: `H12` period due list → `T-55`; `J9` legacy note (written by Agent Efficiency only); Q5 answered (dropped)
- [ ] `docs/base/open-questions.md`: `K2`, `K3`, `K4` answered (owner 2026-12-24)
- [ ] `docs/architecture.md`: §4 `reports` datasource and routing; `Mailer` no longer "Proposed" (SMTP); outbox dispatcher; `A6` export → `T-56`
- [ ] `docs/decisions.md`: `A3` text still says the replica is deferred to `T-26`; align with `architecture.md:186` (dropped 2026-12-23); `A6` ticket list `T-26` → `T-56`
- [ ] `docs/order-of-work.md`: C8 size and the two new tickets
- [ ] `docs/KNOWN_GAPS.md`: close 49 and 50; add: group reports are Unassigned / "—" until `T-41` / `T-42`; legacy schedules not migrated
- [ ] `docs/developer-setup.md`: `REPORT_DB_*` and `MAIL_*` variables
- [ ] `docs/CHANGELOG.md`

## 14. Assumptions
1. `T-08`, `T-11`, `T-36`, `T-21`, `T-54` are merged on `develop` (checked in the tracker 2026-12-24).
2. A reversal is a separate receipt with negative allocations on the same instalments, dated on the reversal day, and
   the original row is not updated (`T-38` rules 13–14; `loan_receipt` is insert-only). Rule 4 depends on this.
3. `T-11` writes a `loan_status_history` row on every status change, so Status (`D`) can be read from it; a loan
   with no row is `ACTIVE`.
4. The month-wise sheets are defined on instalments (rule 7), not by the legacy daily-EMI spread; figures can differ
   from legacy for the same loan. The comparison belongs to the migration report (`T-45`).
5. The logo file `backend/src/main/resources/branding/logo.png` is supplied by the owner (legacy has
   `fe-main/public/images/ReportLogo.png`); without it exports carry the text header only.
6. Production may reach an SMTP relay on port 587 from the Container Apps subnet, and the owner creates the
   `mail-password` secret in the Key Vault by hand before the release (Azure is built by hand first).
7. `sn_report` exists in production (`infra/azure/sql/db-users.sql:14-30`); local and CI runs use the primary pool.
8. The Flyway number is the next free one at build time (§5).
9. Settings `report.*` are edited on the existing Settings screen (`T-32`); no new screen.

## 15. Open questions

None. Decided by the owner on 2026-12-24:
1. **K2:** efficiency is credited to the loan's holder on the day; "Collected for others" is shown separately.
2. **K3:** all history; migrated loans are flagged; no toggle.
3. **K4:** 3 retries, then an alert to `report.email_alert_recipients`, else active `ADMIN` users; the schedule moves on.
4. **Mail:** `T-26` builds the outbox dispatcher and an SMTP mailer; the file is kept in `FileStore` (+3 days).
5. **Scope:** the `T-21` export retro-fit (log, datasource) and the letterhead are in; the period due list is `T-55`; the auditor export is `T-56`.
6. **Screen logging:** one `SCREEN` row for page 0.
7. **Export cap:** 5,000 rows, 400 `EXPORT_LIMIT_EXCEEDED`, as `T-21`.
8. **Recipients:** only domains in `report.email_allowed_domains`.
