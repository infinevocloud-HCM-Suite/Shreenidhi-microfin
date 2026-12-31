# T-56 — Auditor Export (Journal, Trial Balance, Loan Statements)

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans (`docs/order-of-work.md`; moved out of T-26 by owner 2026-12-24) |
| Loan type | Both (`BUSINESS` and `GROUP`) |
| Branch | `feature/T-56-auditor-export` (from `develop`) |
| PR | #133 (merged to `develop` 2026-12-30, on `main` the same day) |
| Depends on | `T-26` (MERGED #117), `T-08` (MERGED #50), `T-21` (MERGED #91); decisions `A1`, `A3`, `A6` (**DECIDED**) |
| Approved by / date | Owner, 2026-12-29 |

## 1. Requirement

Under **decision A6** (regulatory hygiene: RBI Digital Lending Directions 2025, NBFC directions), external and
internal auditors need a repeatable, read-only export pack directly from the reporting datasource (`sn_report`):

1. **General Ledger Journal export** — every posted `journal_entry` and `journal_line` in a date range, with
   account code/name, direction, amount, loan number, source reference, reversal link, and entry type.
2. **Trial Balance export** — account-level debits, credits, and natural balance as of a date, proving the
   double-entry book nets to zero.
3. **Loan Statements pack export** — a structured three-sheet export covering loan summaries, receipts (with
   allocation splits and reversal links), and charges (fees, penalties, waivers, rebates, write-offs, bounces) for
   an audit period.

All three exports are:
- Read from the **read-only datasource** (`sn_report` pool via `ReportJdbc`, single `REPEATABLE READ` snapshot,
  30 s timeout; decision `A3`, T-26 rule 18).
- Guarded by a dedicated permission (`report.auditor.export`), seeded to `ADMIN` only.
- Logged immutably in `sn_core.report_download_log` (J9, T-26 rule 12).
- Branded with the Shreenidhi Finance letterhead (L5, T-26 rule 11) via `ReportExporter` (`XLSX` and `PDF`).

**Users:** admins and external/internal auditors granted `report.auditor.export`.

**Out of scope:**
- Combined `BOTH`-book export in one file (each export uses the active workspace `CurrentUser.loanType()`).
- CSV format (`sn_core.report_download_log.format` has `CHECK (format IN ('SCREEN','XLSX','PDF','EMAIL'))`).
- Scheduled emailing of auditor packs (auditors pull on demand).
- Legal sign-off on retention clauses (handled by the owner with a compliance adviser per decision `A6`).
- Modifying existing `T-08` `GET /api/ledger/trial-balance` screen/API or `T-21` single-loan statement export.

## 2. Business rules

Money is `BigDecimal` (scale 2, `HALF_UP`); DB `DECIMAL(15,2)`. Dates and times are IST through the injected
`Clock` (`AppTime.today(clock)`, `AppTime.now(clock)`). `reports` never writes to ledger tables.

1. **Permission.** Every endpoint requires `@PreAuthorize("hasAuthority('" + ReportPermissions.AUDITOR_EXPORT + "')")`.
   | Code | Kind | Parent | Loan type | Sort | Scope applies |
   |---|---|---|---|---|---|
   | `report.auditor.export` | `SCREEN` | `report.view` | `BOTH` | `710` | `false` (`ALL`-only; seeded to `ADMIN`) |
   - Why `scopeApplies = false`: `journal_entry.loan_id` is nullable for `HANDOVER` entries (`V21__T-37_cash_handover.sql:29`), and a trial balance must cover the whole book to balance to zero. Granting a branch-scoped auditor partial journal lines would break debit = credit reconciliation.
2. **Workspace.** `CurrentUser.loanType()` selects the schema (`sn_business` or `sn_group`) via `ReportJdbc.schemaOf(loanType)`. It is never read from request parameters or headers. Missing workspace → `403 FORBIDDEN`.
3. **Read-only snapshot datasource.** All SQL queries in `T-56` execute through `ReportJdbc.inSnapshot(...)` (single `REPEATABLE READ` read-only transaction, 30 s timeout, `sn_report` pool in production). No JPA repositories are used in `reports.query` (preserves T-26 rule 18 and ArchUnit boundaries).
4. **Formats.** `XLSX` (Apache POI `SXSSFWorkbook`) and `PDF` (OpenPDF) via `ReportExporter` and `ExportResponses.prepare(...)`. Invalid/missing format → `400 INVALID_FILTER`.
5. **Export row caps.** Count first inside the snapshot before streaming a single byte:
   - `PDF`: max **5,000** rows per sheet (`ReportJdbc.MAX_EXPORT_ROWS`). Exceeded → `400 EXPORT_LIMIT_EXCEEDED`.
   - `XLSX`: max **50,000** rows per sheet (`AUDITOR_MAX_XLSX_ROWS`), safe under `SXSSFWorkbook` streaming. Exceeded → `400 EXPORT_LIMIT_EXCEEDED`.
6. **Journal export (`AUDITOR_JOURNAL`).**
   - Filters: `from`, `to` (required; `from <= to`; `to <= today`; span ≤ 366 days), `entryType?` (valid `JournalEntryType`), `accountCode?` (valid `sn_core.ledger_account.code`).
   - Query joins `{schema}.journal_entry je` → `{schema}.journal_line jl` → `sn_core.ledger_account la` (+ `LEFT JOIN {schema}.loan_account l ON l.id = je.loan_id`).
   - Order: `je.entry_date ASC, je.id ASC, jl.line_no ASC`.
   - Columns: Entry ID, Entry Date, Entry Type, Loan No (`—` for `HANDOVER`), Source Table, Source ID, Account Code, Account Name, Account Type, Direction, Debit (`amount` if `DEBIT` else `0.00`), Credit (`amount` if `CREDIT` else `0.00`), Agent User ID (for `CASH_IN_HAND` lines, blank otherwise), Reversal Of Entry ID, Description, Memo, Posted At (IST).
   - Footer row: Totals of `Debit` and `Credit` over all exported rows (proves every entry balances when unfiltered by account/type).
7. **Trial balance export (`AUDITOR_TRIAL_BALANCE`).**
   - Filters: `asOf` (optional, default today; `asOf <= today`).
   - Aggregates `{schema}.journal_line jl` joined to `{schema}.journal_entry je` where `je.entry_date <= asOf`, grouped by `jl.account_id, jl.direction`.
   - Lists **every** account in `sn_core.ledger_account` ordered by `code ASC` (zero-activity accounts shown with `0.00`).
   - Natural balance rule (same as `JournalService.trialBalance`):
     - `ASSET` or `EXPENSE`: `debit - credit`
     - `LIABILITY` or `INCOME`: `credit - debit`
   - Columns: Account Code, Account Name, Account Type, Debit, Credit, Balance.
   - Footer row: Totals of `Debit` and `Credit`, and a second summary line/memo showing `Difference = Total Debit - Total Credit` (`0.00` when balanced).
8. **Loan statements pack export (`AUDITOR_LOAN_STATEMENTS`).**
   - Filters: `from`, `to` (required; `from <= to`; `to <= today`; span ≤ 366 days), `status?` (valid `LoanStatus`, matched on status as of `to`).
   - Fixed number of SQL queries in one snapshot (no N+1).
   - **Sheet 1 (`Loan Summary`)** — loans with `disbursed_on <= to` (filtered by optional `status` at `to`), ordered by `loan_number ASC`:
     - Loan No, Borrower (via `BorrowerNamePort.detailsOf`), Branch, Product, Disbursed On, Closed On, Principal, Schedule Total (sum of `loan_installment.amount_due`), Paid Principal (`from..to`), Paid Interest (`from..to`), Paid Penalty (`from..to`), Paid Fees (`from..to`), Outstanding (`to`, using T-26 rule 4), Penalty Due (`to`), Status (`to`), Migrated (`Yes` / `No`).
     - Footer row: Totals of Principal, Schedule Total, Paid Principal, Paid Interest, Paid Penalty, Paid Fees, Outstanding, Penalty Due.
   - **Sheet 2 (`Receipts`)** — every `loan_receipt` with `receipt_date BETWEEN from AND to` for the matching loans, ordered by `receipt_date ASC, id ASC`:
     - Receipt No, Loan No, Receipt Date, Mode, Status, Amount, Principal Paid, Interest Paid, Penalty Paid, Fees Paid, Other Paid, EMI Only (`Yes`/`No`), Collected By, Reversal Of Receipt ID, Reference.
     - Reversals appear as negative mirror receipts dated on the reversal date (same T-38 / T-26 rule 4 semantics).
   - **Sheet 3 (`Charges`)** — every `loan_charge` with `charged_on BETWEEN from AND to` for the matching loans, ordered by `charged_on ASC, id ASC`:
     - Charge ID, Loan No, Charged On, Charge Type, Amount, Reverses Charge ID, Reason.
9. **Download log (`sn_core.report_download_log`).**
   - Every export writes one insert-only row via `DownloadLogService.record(...)` on the primary datasource in `REQUIRES_NEW` (T-26 rule 12):
     - `report_code`: `AUDITOR_JOURNAL`, `AUDITOR_TRIAL_BALANCE`, or `AUDITOR_LOAN_STATEMENTS`.
     - `loan_type`: active workspace (`BUSINESS` or `GROUP`).
     - `format`: `XLSX` or `PDF`.
     - `branch_id`: `null` (book-wide export).
     - `row_count`: total exported data rows (for Loan Statements pack: sum of rows across the 3 sheets).
     - `filters_json`: normalized non-PII filter map (`from`, `to`, `asOf`, `entryType`, `accountCode`, `status`).
   - If writing the download log fails, the export fails before streaming.
10. **Letterhead (L5).** Every export includes `Shreenidhi Finance`, the report title, workspace label (`Business Loans` / `Group Loans`), filter line (dates and optional filters), IST generation timestamp, and PDF `Page x of y`.
11. **Preview counts endpoint.** `GET /api/reports/auditor/summary` returns row counts and the trial balance `balanced` flag for the chosen filters so the screen can preview export size before download. It does not write a download-log row.
12. **No PII in logs.** Application logs record only report code, format, workspace, date bounds, and row count — never borrower names, phone numbers, Aadhaar, or PAN.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | No general ledger / journal or auditor export exists in legacy | `docs/base/features.md` ("Not in legacy") | New (decision `A6`) |
| 2 | Group/Business loan statements exist only one loan at a time | `be-gl/src/main/java/sreenidhi/microfinanceSystem/controller/groupLoans/LoanCollectionSheetController.java:15` | Kept in `T-21`; `T-56` adds the period-wide auditor pack |
| 3 | Download log written on export, failing the download if log write fails | `be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/efficiency/AgentEfficiencyServiceImpl.java:195-203` | Kept (T-26 rule 12) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | No journal or trial balance export | Journal, Trial Balance, and 3-sheet Loan Statements exports from `sn_report` | Decision `A1`, `A3`, `A6` |
| D2 | No dedicated auditor permission | `report.auditor.export` (`ADMIN`-only seed, `ALL` scope) | CLAUDE.md rule 5 |
| D3 | Download log only for Agent Efficiency | Immutable log row in `sn_core.report_download_log` for every auditor export | J9 / T-26 rule 12 |
| D4 | Spec: Flyway `V34`, permission sort `709` | Shipped as `V36__T-56_auditor_export_seeds.sql`, sort `710` | T-42 and T-55 merged first and took `V34` / `V35` and sort `709`; the seed test orders `report.*` by `sort_order` (owner review 2026-12-30) |
| D5 | Spec §9: Account filter as a select | Free-text account code field; unknown code → `400 INVALID_FILTER` | Build choice, accepted at review |
| D6 | Spec §6: no shared-component change | `ReportExportButtons` gained optional `action` / `testIdPrefix` props (defaults keep T-21 / T-26 behaviour) | Lets the page reuse the export buttons under `report.auditor.export` |

## 5. Database

No new tables and no table `ALTER`s. `sn_core.report_download_log.report_code` is already `VARCHAR(40)` with no
CHECK constraint (`V26__T-54_remaining_target_tables.sql:46`).

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | New row | `report.auditor.export` (`SCREEN`, parent `report.view`, `BOTH`, sort `710`, `scope_applies = 0`) |
| `sn_core.role_permission` | New row | Granted to `ADMIN` with scope `ALL` |
| `sn_core.menu_item` | New row | `auditor-export` under `reports` group (`path = '/app/reports/auditor-export'`, sort `540`, `phone_bar_allowed = 0`) |

**File number:** `V33` is `T-19` on `main`, so the next free number is **`V36__T-56_auditor_export_seeds.sql`**.

```sql
-- backend/src/main/resources/db/migration/V36__T-56_auditor_export_seeds.sql
-- T-56: auditor export permission, ADMIN grant, and Reports menu item (decision A6).
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

SET @report_view = (SELECT id FROM sn_core.permission WHERE code = 'report.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'report.auditor.export', 'SCREEN', @report_view,
       'Reports: auditor export (journal, trial balance, loan statements)',
       'BOTH', 710, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'report.auditor.export');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'report.auditor.export'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

SET @g_reports = (SELECT id FROM sn_core.menu_item WHERE item_key = 'reports');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'auditor-export', 'ITEM', @g_reports, 'menu.auditor-export', 'Auditor Export',
       '/app/reports/auditor-export', 'download', p.id, 'BOTH', 540, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'report.auditor.export'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'auditor-export');
```

Data from legacy: N/A — new read-only export over the new platform's journal and ledger tables.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `ReportPermissions` | `reports` | Changed | Add `AUDITOR_EXPORT = "report.auditor.export"` (`@PermissionDef`, `SCREEN`, parent `REPORT_VIEW`, `BOTH`, sort `710`, `scopeApplies = false`) |
| `ReportCode` | `reports` | Changed | Add `AUDITOR_JOURNAL(false, "Auditor Journal Export", "auditor-journal")`, `AUDITOR_TRIAL_BALANCE(false, "Auditor Trial Balance Export", "auditor-trial-balance")`, `AUDITOR_LOAN_STATEMENTS(false, "Auditor Loan Statements Export", "auditor-loan-statements")` |
| `AuditorExportSummary` | `reports.api` | New | `from`, `to`, `asOf`, `journalLineCount`, `trialBalanceAccountCount`, `trialBalanceBalanced`, `trialBalanceDifference`, `loanCount`, `receiptCount`, `chargeCount` |
| `AuditorExportController` | `reports.api` | New | REST controller under `/api/reports/auditor` |
| `AuditorExportService` | `reports.query` | New | Read-only SQL via `ReportJdbc`, row-cap check, download log, streaming via `ReportExporter` |
| `AuditorExportQueries` | `reports.query` | New | Parameterized SQL builders using `ReportJdbc.schemaOf(loanType)` and `FigureSql` |

## 7. Endpoints

All endpoints require `hasAuthority('report.auditor.export')` and resolve the workspace from `CurrentUsers.require().loanType()`. Acting user is always from the security context.

| Method | Path | Action (`hasAuthority`) | Query params | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/reports/auditor/summary` | `report.auditor.export` | `from`, `to`, `asOf?`, `entryType?`, `accountCode?`, `status?` | `200 AuditorExportSummary` | `400 INVALID_FILTER`, `401`, `403 FORBIDDEN` |
| `GET` | `/api/reports/auditor/journal/export` | `report.auditor.export` | `format` (`XLSX`\|`PDF`), `from`, `to`, `entryType?`, `accountCode?` | Binary stream (`application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` or `application/pdf`) | `400 INVALID_FILTER`, `400 EXPORT_LIMIT_EXCEEDED`, `401`, `403 FORBIDDEN` |
| `GET` | `/api/reports/auditor/trial-balance/export` | `report.auditor.export` | `format` (`XLSX`\|`PDF`), `asOf?` | Binary stream | `400 INVALID_FILTER`, `401`, `403 FORBIDDEN` |
| `GET` | `/api/reports/auditor/loan-statements/export` | `report.auditor.export` | `format` (`XLSX`\|`PDF`), `from`, `to`, `status?` | Binary stream (3 sheets) | `400 INVALID_FILTER`, `400 EXPORT_LIMIT_EXCEEDED`, `401`, `403 FORBIDDEN` |

## 8. Service logic

1. Validate `CurrentUser.loanType()` is non-null (`403 FORBIDDEN` otherwise).
2. Validate `format` (`ExportFormat.parse`), date bounds (`ReportFilterValidator.validateLoanReportRange` / `validateAsOf`), and optional enums (`JournalEntryType`, `LoanStatus`, `accountCode` existence in `sn_core.ledger_account`).
   - Action guard runs first (`@PreAuthorize`) before parameter validation (CLAUDE.md / `EndpointSecurityTest` convention).
3. Inside `ReportJdbc.inSnapshot(...)` (one `REPEATABLE READ`, read-only transaction, 30 s timeout):
   - **Journal:** count matching lines → enforce cap (`5,000` PDF / `50,000` XLSX) → fetch lines ordered by `entry_date, entry_id, line_no` → compute Debit/Credit footer totals.
   - **Trial balance:** fetch all `sn_core.ledger_account` rows and aggregated `(account_id, direction)` totals for `entry_date <= asOf` → compute natural balance per account type, total debit, total credit, and difference.
   - **Loan statements pack:** resolve matching loan ids (`disbursed_on <= to`, optional `status` at `to`) → count summary rows, receipts (`from..to`), charges (`from..to`) → enforce per-sheet cap → load summary aggregates (reusing `FigureSql` rules), receipts with allocation pivot (`PRINCIPAL`, `INTEREST`, `PENALTY`, `FEE`, `ADVANCE`), and charges in a fixed number of queries → resolve borrower names (`BorrowerNamePort.detailsOf`), branch names (`BranchReadService.namesOf`), and product names (`ProductCatalog`).
4. Write `sn_core.report_download_log` via `DownloadLogService.record(...)` (`REQUIRES_NEW` on primary pool). If this fails, abort without writing response bytes.
5. Prepare headers with `ExportResponses.prepare(response, format, baseName)` (e.g. `auditor-journal-business-2026-12-01-to-2026-12-31`) and stream via `ReportExporter.write(format, doc, response.getOutputStream())`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/reports/AuditorExportPage.tsx` |
| Route + required action | `/app/reports/auditor-export` (`report.auditor.export`) |
| Menu entry | Reports → **Auditor Export** (`item_key = 'auditor-export'`, `sort_order = 540`) |
| Replaces legacy screens | None (new capability) |

Layout:
- Page header with workspace badge (`Business Loans` / `Group Loans`).
- Three cards:
  1. **Journal Export**: `From`, `To`, optional `Entry Type` select, optional `Account` select, `Excel` / `PDF` download buttons.
  2. **Trial Balance Export**: `As Of` date picker, balanced status chip (from summary), `Excel` / `PDF` download buttons.
  3. **Loan Statements Pack**: `From`, `To`, optional `Status` select, `Excel` / `PDF` download buttons.
- Shared `Check counts` action (or debounced summary call) showing row counts and whether the trial balance balances (`₹0.00` difference).
- Translations added to `frontend/src/shared/i18n/en/reports.json`, `kn/reports.json`, `en/shell.json`, `kn/shell.json`.
- API hooks added to `frontend/src/features/reports/reportsApi.ts`.

## 10. Edge cases

- **Empty period** (0 journal lines, 0 loans, 0 receipts): exports still succeed with headers and `0.00` totals; download log records `row_count = 0`.
- **`HANDOVER` journal entries** (`loan_id IS NULL`): included in Journal export with `Loan No = "—"` and included in Trial Balance export.
- **Reversals & bounces**: mirror receipts appear in `Receipts` sheet with negative amounts dated on the reversal date; reversal journal entries appear in `Journal` export with `reversal_of_entry_id` populated.
- **Future dates** (`to > today` or `asOf > today`): rejected with `400 INVALID_FILTER`.
- **Span > 366 days**: rejected with `400 INVALID_FILTER`.
- **Unknown `entryType` / `accountCode` / `status`**: rejected with `400 INVALID_FILTER`.
- **Exceeding row cap** (`> 5,000` PDF or `> 50,000` XLSX): rejected with `400 EXPORT_LIMIT_EXCEEDED` before any response byte or download-log row is written.
- **GROUP workspace**: uses `sn_group` schema cleanly with zero cross-schema leakage into `sn_business`.
- **Excel formula injection**: all text cells pass through `CellSanitizer` (already handled by `ExcelDocumentWriter`).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `AuditorExportService` | Invalid `format`, `from > to`, `to > today`, span > 366 days, unknown `entryType` / `accountCode` / `status` → throws `RuleViolationException("INVALID_FILTER")` |
| U2 | `AuditorExportService` | Trial balance calculation: `ASSET`/`EXPENSE` balance = `debit - credit`; `LIABILITY`/`INCOME` balance = `credit - debit`; zero-activity accounts retained |
| U3 | `AuditorExportService` | Row-cap check: 5,001 rows with `PDF` throws `EXPORT_LIMIT_EXCEEDED`; 5,001 rows with `XLSX` succeeds; 50,001 rows with `XLSX` throws `EXPORT_LIMIT_EXCEEDED` |

**Backend integration (Testcontainers)** — `AuditorExportIntegrationTest`
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | All 4 endpoints | Unauthenticated | `401` |
| I2 | All 4 endpoints | User without `report.auditor.export` (including user with only `report.view`) | `403` |
| I3 | `GET /api/reports/auditor/summary` | `ADMIN` (`BUSINESS`) with seeded disbursement, receipt, penalty, reversal, handover | Returns exact counts and `trialBalanceBalanced = true` |
| I4 | `GET /api/reports/auditor/journal/export?format=XLSX` | `ADMIN` (`BUSINESS`) | `200`, valid XLSX workbook, letterhead present, `HANDOVER` row shows `—`, debit total == credit total, `report_download_log` row written (`AUDITOR_JOURNAL`, `XLSX`) |
| I5 | `GET /api/reports/auditor/journal/export?format=PDF` | `ADMIN` (`BUSINESS`) | `200`, valid `%PDF` bytes, `report_download_log` row written (`AUDITOR_JOURNAL`, `PDF`) |
| I6 | `GET /api/reports/auditor/journal/export?format=XLSX&entryType=RECEIPT` | `ADMIN` (`BUSINESS`) | Contains only `RECEIPT` entries |
| I7 | `GET /api/reports/auditor/trial-balance/export?format=XLSX` | `ADMIN` (`BUSINESS`) | `200`, all `sn_core.ledger_account` rows present, total debit == total credit, log row written (`AUDITOR_TRIAL_BALANCE`) |
| I8 | `GET /api/reports/auditor/loan-statements/export?format=XLSX` | `ADMIN` (`BUSINESS`) | `200`, 3 sheets (`Loan Summary`, `Receipts`, `Charges`), reversal receipt appears negative, log row written (`AUDITOR_LOAN_STATEMENTS`) |
| I9 | `GET /api/reports/auditor/trial-balance/export?format=XLSX` | `ADMIN` (`GROUP`) | Reads `sn_group` only; business entries do not appear |
| I10 | `GET /api/reports/auditor/journal/export?format=PDF` (5,001 lines or mocked count) | `ADMIN` | `400 EXPORT_LIMIT_EXCEEDED`, no download-log row written |
| I11 | `ReportJdbc` datasource check | `ADMIN` | Runs in read-only snapshot transaction (and respects `sn_report` pool rules) |
| I12 | `PermissionCatalogueTest` / `EndpointSecurityTest` / `MenuIntegrationTest` | Existing suites | Pass with `report.auditor.export` and `auditor-export` menu item |

**Playwright (`frontend/e2e/T-56-auditor-export.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `ADMIN` (`BUSINESS`) | Open Reports → Auditor Export from menu | Page renders with 3 cards and balanced Trial Balance chip |
| P2 | `ADMIN` (`BUSINESS`) | Click Excel / PDF download on Journal, Trial Balance, Loan Statements | Requests succeed with `200` and attachment headers; Download Log shows the entries |
| P3 | Non-admin without `report.auditor.export` | Navigate directly to `/app/reports/auditor-export` | Menu item hidden; direct access shows Forbidden |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | Open exported XLSX and PDF in Excel and a PDF viewer | Letterhead, columns, Indian number formatting, and totals are crisp and readable |

## 12. Rollback

- **Code:** revert the PR.
- **DB:** Flyway has no automatic undo; manual rollback SQL:
  ```sql
  DELETE FROM sn_core.menu_item WHERE item_key = 'auditor-export';
  DELETE rp FROM sn_core.role_permission rp
    JOIN sn_core.permission p ON p.id = rp.permission_id
   WHERE p.code = 'report.auditor.export';
  DELETE FROM sn_core.permission WHERE code = 'report.auditor.export';
  ```
- **Data impact:** none; existing `report_download_log` rows with `AUDITOR_*` codes remain valid historical audit records.

## 13. Docs to update (docs-sync)

- [x] `docs/base/database.md` (new `V36` permission/menu seed notes)
- [x] `docs/base/api.md` (4 new `/api/reports/auditor/*` endpoints)
- [x] `docs/base/screens.md` (`/app/reports/auditor-export`)
- [x] `docs/architecture.md` (note `T-56` completes decision `A6` auditor export)
- [x] `docs/KNOWN_GAPS.md` (no change expected)

## 14. Assumptions

1. `report.auditor.export` is `ALL`-only (`scopeApplies = false`) because branch-filtering journal/trial balance rows breaks debit = credit balance when `HANDOVER` entries have `loan_id IS NULL`.
2. Each export runs for the active workspace (`BUSINESS` or `GROUP`), matching `T-26`.
3. `XLSX` auditor exports allow up to **50,000** rows per sheet (streaming `SXSSFWorkbook`), while `PDF` stays capped at **5,000** rows (`ReportJdbc.MAX_EXPORT_ROWS`).
4. No CSV format is added so `ck_report_download_format` (`V26`) remains unchanged.
5. `T-56` reuses the existing `ReportExporter`, `ExportResponses`, `DownloadLogService`, `ReportJdbc`, and `FigureSql` from `T-21` / `T-26`.
6. Next free Flyway version at approval was **`V34`** (shipped as **`V36`**: `V34` taken by T-42 and T-55 during review) (after `V33__T-19_loan_pipeline_screen.sql` on `main`). Note that `T-22` (SPEC-DRAFT) mentions `V31` in tracker, which `T-49` already took — whichever of `T-22` / `T-56` builds first takes `V34`.

## 15. Open questions

1. **Row caps:** Is **50,000** rows for `XLSX` and **5,000** rows for `PDF` acceptable for auditor exports, or should both stay at `5,000`?
2. **CSV format:** Do auditors require plain CSV in addition to Excel and PDF (which would need an `ALTER` on `ck_report_download_format`)?
3. **Combined `BOTH` book export:** Should `ADMIN` users with both workspaces be able to download one combined Trial Balance / Journal file, or is one file per workspace sufficient?
4. **Access scope:** Confirm `report.auditor.export` should be `ADMIN`-only and `ALL`-only (`scopeApplies = false`), with no branch-scoped auditor variant.
