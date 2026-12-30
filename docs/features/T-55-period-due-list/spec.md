# T-55 — Period Due List (H12)

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans |
| Loan type | Both |
| Branch | `feature/T-55-period-due-list` (from `develop`) |
| PR | #134 (merged 2026-12-30) |
| Depends on | T-26 (MERGED), T-20 (MERGED) |
| Approved by / date | Owner, 2026-12-29 |

## 1. Requirement
Staff (branch managers, accountants, admins, and agents within their own scope) need to view and export **all loan instalments due within a chosen date range** (`from` .. `to`), including upcoming windows such as "next 7 days" or "next month", to plan field collections and cash flow.

`T-20` covers **today's** operational dues only (differs D13). The period-window half of feature `H12` (`docs/base/features.md:120`) was split out of `T-26` into `T-55` (owner decision 2026-12-24).

## 2. Business rules
All money values use `BigDecimal` (scale 2, `HALF_UP`), DB `DECIMAL(15,2)`. Read-only: this feature never writes to ledger tables. No interest calculation is performed (it reads scheduled `loan_installment` rows directly).

1. **Permission & workspace.**
   - Viewing requires action `report.period_due.view` (`SCREEN`, child of `report.view`, `loan_type = 'BOTH'`, `sort_order = 709`, `scope_applies = 1`).
   - Exporting Excel/PDF requires `report.export` (`BUTTON`, scopeless, seeded by T-26 V29) **and** applies the caller's data scope from `report.period_due.view` (same pattern as `ReportController` in T-26).
   - Active workspace (`user.loanType()`) selects the schema (`BUSINESS` → `sn_business`, `GROUP` → `sn_group`). Missing workspace → `403 FORBIDDEN`.
2. **Data scope (T-26 rules 2–3).**
   - `ALL`: all loans in the active workspace; optional `branchId` and `agentId` filters narrow the result.
   - `BRANCH`: restricted to the caller's assigned branches. Passing a `branchId` outside assigned branches → `403 SCOPE_NOT_ALLOWED`. Empty branch list returns zero rows and zero totals.
   - `OWN`: restricted to loans currently held by the caller as of server `today` (`loanOwnership.heldLoanIds(loanType, user.userId(), today)`). Passing an `agentId` other than `user.userId()` → `403 SCOPE_NOT_ALLOWED`. Empty held list returns zero rows and zero totals.
3. **Date range (`from`, `to`).**
   - Defaults when omitted: `from = today` (`AppTime.today(clock)`), `to = today.plusDays(6)` (7-day window inclusive).
   - Both `from` and `to` **may be in the future** (unlike `T-26` reports which cap at `today`), because period due lists are used for upcoming collections.
   - Validation: `from <= to`, and inclusive span `DAYS.between(from, to) + 1 <= 366` (`ReportFilterValidator.MAX_SPAN_DAYS`). Violations → `400 INVALID_FILTER`.
4. **Included loans & instalments.**
   - Reads `loan_installment i` joined to `loan_account la` in the active schema where:
     - `i.due_date BETWEEN :from AND :to` (inclusive).
     - `la.status IN ('ACTIVE', 'OVERDUE', 'NPA')` (excludes `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`).
   - Balances are **live current balances** from the `loan_installment` cache columns (`paid_amount`, `amount_due`), which are maintained exclusively by `PostingService` (`T-08`):
     - `principalDue = i.principal_due`
     - `interestDue = i.interest_due`
     - `amountDue = i.amount_due`
     - `paidAmount = i.paid_amount`
     - `balanceDue = GREATEST(0, i.amount_due - i.paid_amount)`
5. **Derived instalment status & filter.**
   - Optional `status` query parameter (default `ALL`):
     - `ALL`: all matching instalments.
     - `UNPAID`: `balanceDue > 0` (covers `PENDING`, `PARTLY_PAID`, `OVERDUE`).
     - `OVERDUE`: `balanceDue > 0 AND i.due_date < :today`.
     - `PAID`: `balanceDue = 0`.
   - Any other value → `400 INVALID_FILTER`.
   - Returned row `status` is computed consistently:
     - `PAID` if `balanceDue == 0`
     - `OVERDUE` if `balanceDue > 0` and `dueDate < today`
     - `PARTLY_PAID` if `balanceDue > 0` and `paidAmount > 0`
     - `PENDING` otherwise
6. **Optional filters.**
   - `branchId`: exact branch match (validated against caller scope per rule 2).
   - `agentId`: matches loans whose current holder (via `LoanOwnership` as of `today`) equals `agentId` (validated against `OWN` scope per rule 2).
   - `q`: optional case-insensitive substring match against `la.loan_number` or borrower name/phone (minimum 2 characters after trim; shorter non-blank values → `400 INVALID_FILTER`).
7. **Ordering & pagination.**
   - Ordered by `i.due_date ASC, la.loan_number ASC, i.seq_no ASC`.
   - `page >= 0` (default `0`), `1 <= size <= 100` (default `20`). Violations → `400 INVALID_FILTER`.
8. **Totals.**
   - Computed over **all** matching rows (not just the current page) inside the same read-only snapshot transaction:
     - `instalments`: total matching instalment rows (`long`)
     - `loans`: distinct matching loan accounts (`long`)
     - `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balanceDue`: `SUM` scaled to 2 decimals (`HALF_UP`).
9. **Export (Excel & PDF).**
   - Supports `format=XLSX` and `format=PDF` via the existing `ReportExporter` (branded letterhead, `CellSanitizer`, chunked streaming in batches of `ReportJdbc.CHUNK_SIZE = 500`).
   - Hard cap of `ReportJdbc.MAX_EXPORT_ROWS` (`5_000`) instalment rows; exceeding it throws `EXPORT_LIMIT_EXCEEDED`.
   - Filename slug: `period-due`.
   - Includes a Totals footer row matching rule 8.
10. **Download log.**
    - Records to `sn_core.report_download_log` via `DownloadLogPort` with `reportCode = 'PERIOD_DUE'`:
      - Format `'SCREEN'` on `page == 0` only (not on subsequent pages).
      - Format `'XLSX'` or `'PDF'` on every export.
    - Stores `branchId`, `rowCount` (total matching rows), and filter map (`from`, `to`, `status`, `branchId`, `agentId`, `q` if present).
11. **Snapshot isolation.**
    - Every query and export runs inside `reportJdbc.inSnapshot(...)` (`REPEATABLE READ`, read-only, 30 s timeout, `sn-report` pool with primary fallback).

## 3. Legacy behaviour (reference)
> **Note:** Local legacy reference worktrees (`D:\shreenidhi-legacy-ref\`) are not present on this machine, so the rows below reflect the already-recorded references in `docs/base/features.md:120` and `docs/features/T-20-collection-screen/spec.md:50,140`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Due list returns instalments due today or within a date window | `be-gl C/groupLoans/LoanEmiController.java:17` (cited in `docs/base/features.md:120`) | Split: today-only in `T-20`; period window in `T-55` |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Combined today + period due list | `T-20` is today-only operational dues; `T-55` is the period due list inside Reports | Owner decision 2026-12-22 (`T-20` D13) & 2026-12-24 (`T-26` split) |
| 2 | Unscoped / role-name checks | Action `report.period_due.view` with `ALL` / `BRANCH` / `OWN` scope and workspace isolation | `CLAUDE.md` rule 5; `T-03` / `T-26` pattern |
| 3 | No branded export or download audit log | Excel/PDF via `ReportExporter` (5,000-row cap) logged to `sn_core.report_download_log` | `T-26` export & audit standard |
| 4 | Group-only controller | Works identically for both `BUSINESS` (`sn_business`) and `GROUP` (`sn_group`) workspaces | Unified reporting across loan types |

## 5. Database
No schema/table changes. All required tables (`loan_account`, `loan_installment`, `report_download_log`) already exist.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (seed row) | Adds `report.period_due.view` (`SCREEN`, parent `report.view`, `sort_order = 709`, `scope_applies = 1`) |
| `sn_core.role_permission` | Changed (seed row) | Grants `report.period_due.view` with scope `ALL` to `ADMIN` |

```sql
-- backend/src/main/resources/db/migration/V35__T-55_period_due_permissions.sql
-- T-55: Period Due List report permission and ADMIN grant.
-- Next free version after V33__T-19_loan_pipeline_screen.sql. created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);
SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.period_due.view', 'SCREEN', @report_view, 'Reports: view Period Due List', 'BOTH', 709, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.period_due.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'report.period_due.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

Data from legacy: N/A — read-only report over already-migrated `loan_account` and `loan_installment` rows (`T-45` / `T-14`).

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ReportPermissions` | `com.shreenidhi.microfin.reports` | Changed | Add `PERIOD_DUE_VIEW = "report.period_due.view"` with `@PermissionDef` |
| `ReportCode` | `com.shreenidhi.microfin.reports` | Changed | Add `PERIOD_DUE(false, "Period Due List", "period-due")` |
| `PeriodDueRow` | `com.shreenidhi.microfin.reports.api` | New | `installmentId`, `loanId`, `loanNumber`, `seqNo`, `dueDate`, `borrowerName`, `mobile`, `branchName`, `agentName`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balanceDue`, `status`, `migrated` |
| `PeriodDueResponse` | `com.shreenidhi.microfin.reports.api` | New | `from`, `to`, `rows`, `page`, `size`, `totalRows`, `totals` (`instalments`, `loans`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balanceDue`) |
| `ReportFilterValidator` | `com.shreenidhi.microfin.reports.query` | Changed | Add `validatePeriodDueRange(from, to, today)` (allows future dates, enforces `from <= to`, max 366 days) and `parsePeriodDueStatus(raw)` |
| `PeriodDueReportService` | `com.shreenidhi.microfin.reports.query` | New | `run(...)` and `export(...)` |
| `ReportController` | `com.shreenidhi.microfin.reports.api` | Changed | Add `/period-due` and `/period-due/export` |

## 7. Endpoints
Acting user comes from `CurrentUsers.require()`, never from request parameters.

| Method | Path | Action (`hasAuthority`) | Request params | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/reports/period-due` | `report.period_due.view` | `from?` (ISO date), `to?` (ISO date), `branchId?`, `agentId?`, `status?` (`ALL`\|`UNPAID`\|`OVERDUE`\|`PAID`), `q?`, `page=0`, `size=20` | `200 PeriodDueResponse` | `400 INVALID_FILTER`, `403 FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| `GET` | `/api/reports/period-due/export` | `report.export` (+ scope check on `report.period_due.view`) | `format` (`XLSX`\|`PDF`), `from?`, `to?`, `branchId?`, `agentId?`, `status?`, `q?` | `200` file stream (`Content-Disposition: attachment; filename="period-due.<ext>"`) | `400 INVALID_FILTER` / `EXPORT_LIMIT_EXCEEDED`, `403 FORBIDDEN` / `SCOPE_NOT_ALLOWED` |

## 8. Service logic
`PeriodDueReportService.run(...)`:
1. Resolve `today = AppTime.today(clock)`.
2. Validate `from`/`to` via `ReportFilterValidator.validatePeriodDueRange(from, to, today)` (defaults: `today`, `today.plusDays(6)`).
3. Parse `status` (`ALL`, `UNPAID`, `OVERDUE`, `PAID`; default `ALL`).
4. Normalize `q` via `ReportFilterValidator.normalizeSearch(q)`.
5. Validate `page`/`size` via `ReportFilterValidator.validatePage(page, size)`.
6. Resolve workspace and scope via `scopeSupport.resolveLoanLevel(user, ReportPermissions.PERIOD_DUE_VIEW, branchId, today)`.
   - If `scope.isOwn()` and `agentId != null && !agentId.equals(user.userId())`, throw `ForbiddenException("SCOPE_NOT_ALLOWED", ...)`.
7. If `scope.empty()`, return empty `PeriodDueResponse` with zero totals (still log `SCREEN` when `page == 0`).
8. If `agentId != null`, resolve `agentLoanIds = loanOwnership.heldLoanIds(loanType, agentId, today)`; if empty, return empty response (and log `SCREEN` when `page == 0`).
9. Inside `reportJdbc.inSnapshot(...)`:
   - Execute count + totals query over `loan_installment i JOIN loan_account la ON la.id = i.loan_id` with predicates for `due_date`, `la.status IN ('ACTIVE','OVERDUE','NPA')`, scope branches/held loans, optional `agentLoanIds`, optional `status`, and optional `q`.
   - If `totals.instalments() > 0`, fetch paginated rows ordered by `i.due_date ASC, la.loan_number ASC, i.seq_no ASC LIMIT :limit OFFSET :offset`.
   - Hydrate borrower name/mobile (`borrowerNamePort.detailsOf`), branch name (`branchReadService.namesOf`), and current agent name (`loanOwnership.holdersOf`) in chunks of 500.
   - Compute derived row `status` (rule 5).
10. If `page == 0`, call `downloadLogPort.record(ReportCode.PERIOD_DUE.name(), scope.loanType(), "SCREEN", branchId, (int) totals.instalments(), filters)`.

`PeriodDueReportService.export(...)`:
- Same validation and scope steps 1–8 (minus `page`/`size`), plus `ExportFormat.parse(rawFormat)`.
- Count total rows inside `reportJdbc.inSnapshot(...)`; if `> 5_000`, throw `RuleViolationException("EXPORT_LIMIT_EXCEEDED", ...)`.
- Record download log with `format.name()`.
- Prepare HTTP response via `ExportResponses.prepare(response, format, ReportCode.PERIOD_DUE.fileSlug())`.
- Stream rows in chunks of `500` inside `reportJdbc.inSnapshot(...)` through `reportExporter.write(...)` with header (`From dd-MM-yyyy to dd-MM-yyyy · Branch: ... · Status: ...`) and totals footer row.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/reports/PeriodDueTab.tsx` (new tab in `ReportsPage.tsx`, `?tab=period-due`) |
| Route + required action | `/app/reports?tab=period-due` — tab shown only when `useCan('report.period_due.view')` is true |
| Menu entry | Reuses existing `Reports` menu item (`/app/reports`, no new menu row) |
| Replaces legacy screens | Period due window previously inside group EMI list (`H12`) |

UI elements:
- Filter bar: `From` date, `To` date (defaults: today .. today+6), `Branch` dropdown (hidden for `OWN` scope, using `useMyBranches('report.period_due.view', true)`), `Status` dropdown (`All`, `Unpaid`, `Overdue`, `Paid`), optional search input `q`, and `ReportExportButtons` (`XLSX` / `PDF`).
- Table columns: Due Date, Loan No, Seq #, Borrower, Mobile, Branch, Agent, Principal, Interest, Amount Due, Paid, Balance Due, Status, Migrated.
- Footer row showing total instalments, distinct loans, and summed money columns.
- Pagination (`TablePagination`, 20/50/100 rows per page).
- Translations in both English and Kannada report locale files.

## 10. Edge cases
- `from == to` (single-day window) → valid (1-day span).
- `from` and `to` both in the future (e.g., next month) → valid; all unpaid rows show `PENDING` (never `OVERDUE`).
- `from > to` → `400 INVALID_FILTER`.
- Span of 366 days → valid; 367 days → `400 INVALID_FILTER`.
- `q` with 1 character (e.g. `"a"`) → `400 INVALID_FILTER`.
- `q` matching borrower name/phone across `sn_core` or schema customer table (note: borrower names live in `sn_business.customer` / `sn_group.group_member`, so search SQL uses the active schema's borrower table via a clean helper without cross-importing `business` and `group`).
- Over-paid/adjusted instalment where `paid_amount > amount_due` → `balanceDue` clamped to `0.00` via `GREATEST(0, ...)`.
- `CLOSED`, `FORECLOSED`, `WRITTEN_OFF` loans with future scheduled instalments → excluded by `la.status IN ('ACTIVE', 'OVERDUE', 'NPA')`.
- Export exceeding `5,000` rows → rejected before streaming with `EXPORT_LIMIT_EXCEEDED`.
- `OWN` user with zero held loans → `200` with empty rows and zero totals (no SQL `IN ()` syntax error).
- `BRANCH` user with zero assigned branches → `200` with empty rows and zero totals.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ReportFilterValidationTest` | `validatePeriodDueRange`: defaults to `[today, today+6]`; allows future dates; accepts 366-day span; rejects `from > to` and 367-day span with `INVALID_FILTER`. |
| U2 | `ReportFilterValidationTest` | `parsePeriodDueStatus`: null/blank → `ALL`; accepts `UNPAID`/`OVERDUE`/`PAID` case-insensitively; rejects unknown value with `INVALID_FILTER`. |
| U3 | `ReportCodeTest` | `PERIOD_DUE` parses cleanly via `parseAny`, rejected by `parseSchedulable`. |

**Backend integration (Testcontainers)** — `PeriodDueReportIntegrationTest`
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `GET /api/reports/period-due` | User without `report.period_due.view` | `403 FORBIDDEN` |
| I2 | `GET /api/reports/period-due/export?format=XLSX` | User without `report.export` | `403 FORBIDDEN` |
| I3 | `GET /api/reports/period-due` | `ADMIN` (`ALL`), future 7-day window | `200`, returns only matching active-loan instalments ordered by `due_date, loan_number, seq_no`; excludes `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` loans; exact `BigDecimal` totals; `SCREEN` row recorded in `report_download_log`. |
| I4 | `GET /api/reports/period-due?page=1` | `ADMIN` (`ALL`) | `200`, second page returned, **no** extra `SCREEN` row written to `report_download_log`. |
| I5 | `GET /api/reports/period-due?status=OVERDUE` / `UNPAID` / `PAID` | `ADMIN` (`ALL`) | Each status filter returns the exact expected subset and matching totals. |
| I6 | `GET /api/reports/period-due?branchId=<other>` | `BRANCH` user | `403 SCOPE_NOT_ALLOWED`; allowed branch returns only that branch's instalments. |
| I7 | `GET /api/reports/period-due` & `?agentId=<other>` | `OWN` user | Without `agentId`: only held loans returned; with another `agentId`: `403 SCOPE_NOT_ALLOWED`. |
| I8 | `GET /api/reports/period-due` | `GROUP` workspace user | Queries `sn_group` only; never leaks `sn_business` rows. |
| I9 | `GET /api/reports/period-due/export?format=XLSX` and `PDF` | `ADMIN` (`report.export` + `report.period_due.view`) | `200`, non-empty valid XLSX/PDF stream with `filename="period-due.xlsx"` / `.pdf`, download log recorded with format `XLSX`/`PDF`. |
| I10 | `GET /api/reports/period-due?from=2026-12-10&to=2026-12-01` | `ADMIN` | `400 INVALID_FILTER`. |

**Playwright (`frontend/e2e/T-55-period-due-list.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| E1 | `ADMIN` | Open `/app/reports?tab=period-due`, set `From`/`To`, filter by `Status`, verify rows & totals footer, click Excel export | Table renders rows and totals; export returns `200`; no console errors or 5xx. |
| E2 | User without `report.period_due.view` | Open `/app/reports` | `Period Due List` tab is hidden. |
| E3 | `OWN`-scoped user | Open `/app/reports?tab=period-due` | Branch selector is hidden; scoped rows render cleanly. |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Visually inspect exported XLSX and PDF letterhead & column widths | Columns fit cleanly without clipping; totals row matches screen. |

## 12. Rollback
- **Code:** revert the PR.
- **DB:**
```sql
DELETE rp FROM sn_core.role_permission rp
  JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code = 'report.period_due.view';
DELETE FROM sn_core.permission WHERE code = 'report.period_due.view';
```
- **Data impact:** None (read-only feature; existing `report_download_log` rows with `report_code = 'PERIOD_DUE'` remain harmless audit history).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/api.md`
- [ ] `docs/base/screens.md`
- [ ] `docs/base/features.md` (`H12` period due list → `T-55`)
- [ ] `docs/tracker.md`

## 14. Assumptions
- `D:\shreenidhi-legacy-ref\` is not mounted on this machine, so legacy rule citations rely on `docs/base/features.md:120` and `docs/features/T-20-collection-screen/spec.md:50,140`.
- Reuses `report.export` (from T-26) for Excel/PDF download rather than introducing a separate `report.period_due.export` permission.
- Period due list is **not** schedulable via `report_schedule` in T-55 (`ReportCode.PERIOD_DUE.isSchedulable() == false`).
- Uses live `loan_installment.paid_amount` and `amount_due` rather than historical `asOf` snapshots (matching T-20 D13).
- Borrower search (`q`) will resolve borrower names inside the active schema (`sn_business.customer` / `sn_group.group_member`) or via `BorrowerNamePort` without any cross-import between `business` and `group`.
- Flyway version `V35` (renumbered from V34 on 2026-12-30: T-42 merged V34 minutes earlier, PR #132).

## 15. Open questions
1. **Default date window:** Should the default range be `today` to `today + 6` (next 7 days), or `today` to end of current month?
2. **Schedulable?** Should `PERIOD_DUE` be added to `ReportSchedule` (schedulable emails via T-26), or kept screen + manual export only?
3. **Include `NPA` loans?** Should `NPA` loans appear in the Period Due List alongside `ACTIVE` and `OVERDUE`, or be excluded?
4. **Search `q`:** Should `q` search loan number only, or loan number + borrower name + mobile?
