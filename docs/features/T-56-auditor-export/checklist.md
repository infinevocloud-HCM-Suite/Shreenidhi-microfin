# T-56 Checklist — Auditor Export (Journal, Trial Balance, Loan Statements)

Spec: [spec.md](spec.md) (`APPROVED`, Owner 2026-12-29) · Branch: `feature/T-56-auditor-export` · Migration: `V36__T-56_auditor_export_seeds.sql`

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Migration & Seeds** | | | | |
| `V36__T-56_auditor_export_seeds.sql`: insert `report.auditor.export` (`SCREEN`, parent `report.view`, `BOTH`, sort `710`, `scope_applies = 0`) | §5 | `V36__T-56_auditor_export_seeds.sql:9-13` | `ReportSeedAndMenuIntegrationTest.java:48` | Yes |
| `V36__T-56_auditor_export_seeds.sql`: grant `report.auditor.export` to `ADMIN` with scope `ALL` | §5 | `V36__T-56_auditor_export_seeds.sql:15-22` | `ReportSeedAndMenuIntegrationTest.java:59` | Yes |
| `V36__T-56_auditor_export_seeds.sql`: insert `auditor-export` menu item under `reports` (`/app/reports/auditor-export`, sort `540`, `phone_bar_allowed = 0`) | §5 | `V36__T-56_auditor_export_seeds.sql:26-31` | `ReportSeedAndMenuIntegrationTest.java:61` | Yes |
| **Permissions & Codes** | | | | |
| `ReportPermissions.AUDITOR_EXPORT = "report.auditor.export"` (`@PermissionDef` matching V36 exactly) | §2.1, §6 | `ReportPermissions.java:99-107` | `PermissionCatalogueTest` (I12) | Yes |
| `ReportCode.AUDITOR_JOURNAL`, `AUDITOR_TRIAL_BALANCE`, `AUDITOR_LOAN_STATEMENTS` (`schedulable = false`) | §2.9, §6 | `ReportCode.java:14-16` | `AuditorExportIntegrationTest.java:295-298` | Yes |
| **Business Rules** | | | | |
| Rule 1: Every endpoint guarded by `@PreAuthorize("hasAuthority('report.auditor.export')")`; `scopeApplies = false` (`ALL`-only) | §2.1 | `AuditorExportController.java:26,40,54,64` | `AuditorExportIntegrationTest.java:172-206` | Yes |
| Rule 2: Workspace from `CurrentUser.loanType()` via `ReportJdbc.schemaOf(...)`; never from request; missing → `403 FORBIDDEN` | §2.2 | `AuditorExportService.java:166,210,304,352` | `AuditorExportIntegrationTest.java:339-361` | Yes |
| Rule 3: All queries run inside `ReportJdbc.inSnapshot(...)` (read-only `REPEATABLE READ`, 30 s timeout, `sn_report` pool in prod); no JPA in `reports.query` | §2.3 | `AuditorExportService.java:173,216,309,359` | `AuditorExportIntegrationTest.java:400-411` | Yes |
| Rule 4: Supports `XLSX` and `PDF` via `ReportExporter` + `ExportResponses.prepare(...)`; invalid/missing → `400 INVALID_FILTER` | §2.4 | `AuditorExportService.java:211,291-292,305,340-341,353,517-518` | `AuditorExportServiceUnitTest.java:24-26` | Yes |
| Rule 5: Count-first row caps: `PDF` ≤ `5,000` (`ReportJdbc.MAX_EXPORT_ROWS`), `XLSX` ≤ `50,000` (`AUDITOR_MAX_XLSX_ROWS`); exceeded → `400 EXPORT_LIMIT_EXCEEDED` before streaming or logging | §2.5 | `AuditorExportService.java:63-64,220,365-367,550-557` | `AuditorExportServiceUnitTest.java:83-98`, `AuditorExportIntegrationTest.java:371-397` | Yes |
| Rule 6: Journal export (`AUDITOR_JOURNAL`): `from`, `to` required (≤ today, span ≤ 366 days), optional `entryType`, `accountCode`; joins `journal_entry`, `journal_line`, `ledger_account`, LEFT JOIN `loan_account`; ordered `entry_date, entry_id, line_no`; `HANDOVER` shows `—`; Debit/Credit footer totals | §2.6 | `AuditorExportQueries.java:53-97`, `AuditorExportService.java:200-295` | `AuditorExportIntegrationTest.java:225-298` | Yes |
| Rule 7: Trial balance export (`AUDITOR_TRIAL_BALANCE`): `asOf` optional (default today, ≤ today); all `sn_core.ledger_account` rows ordered by `code ASC` (zero-activity shown); `ASSET`/`EXPENSE` = `debit - credit`, `LIABILITY`/`INCOME` = `credit - debit`; Debit/Credit totals + Difference | §2.7 | `AuditorExportQueries.java:99-112`, `AuditorExportService.java:297-345,523-548` | `AuditorExportServiceUnitTest.java:54-81`, `AuditorExportIntegrationTest.java:301-368` | Yes |
| Rule 8: Loan statements pack (`AUDITOR_LOAN_STATEMENTS`): `from`, `to` required (≤ today, span ≤ 366 days), optional `status` at `to`; 3 sheets (`Loan Summary`, `Receipts` incl. negative mirror reversals, `Charges`); fixed query count (no N+1) | §2.8 | `AuditorExportQueries.java:114-339`, `AuditorExportService.java:347-521` | `AuditorExportIntegrationTest.java:414-447` | Yes |
| Rule 9: Immutable `sn_core.report_download_log` row via `DownloadLogService.record(...)` (`REQUIRES_NEW` on primary, `branch_id = null`, non-PII `filters_json`, total `row_count`); log failure aborts export | §2.9 | `AuditorExportService.java:271-272,316-317,498-499` | `AuditorExportIntegrationTest.java:295-298,362-368,440-446` | Yes |
| Rule 10: Shreenidhi Finance letterhead (L5), workspace label, filter line, IST timestamp, PDF `Page x of y` | §2.10 | `AuditorExportService.java:283-287,333-337,505-513` | `AuditorExportIntegrationTest.java:244` | Yes |
| Rule 11: Preview summary endpoint returns counts + trial balance `balanced` flag + difference; does not write download log | §2.11 | `AuditorExportService.java:156-198` | `AuditorExportIntegrationTest.java:209-222` | Yes |
| Rule 12: No PII in application logs (only report code, format, workspace, dates, row count) | §2.12 | `AuditorExportService.java:293-294,342-343,519-520` | Manual code review | Yes |
| **Endpoints** | | | | |
| `GET /api/reports/auditor/summary` (`report.auditor.export`) → `200 AuditorExportSummary` | §7 | `AuditorExportController.java:25-37` | `AuditorExportIntegrationTest.java:209-222` | Yes |
| `GET /api/reports/auditor/journal/export` (`report.auditor.export`) → `XLSX`/`PDF` binary stream | §7 | `AuditorExportController.java:39-51` | `AuditorExportIntegrationTest.java:225-298` | Yes |
| `GET /api/reports/auditor/trial-balance/export` (`report.auditor.export`) → `XLSX`/`PDF` binary stream | §7 | `AuditorExportController.java:53-61` | `AuditorExportIntegrationTest.java:301-368` | Yes |
| `GET /api/reports/auditor/loan-statements/export` (`report.auditor.export`) → 3-sheet `XLSX`/`PDF` binary stream | §7 | `AuditorExportController.java:63-74` | `AuditorExportIntegrationTest.java:414-447` | Yes |
| **Screen & Frontend** | | | | |
| `AuditorExportPage.tsx` with 3 cards (Journal, Trial Balance, Loan Statements), filters, Excel/PDF buttons, count check & balanced chip | §9 | `AuditorExportPage.tsx:1-319` | `T-56-auditor-export.spec.ts:100-239` | Yes |
| Route `/app/reports/auditor-export` in `appRoutes.ts` & `routes.tsx` guarded by `report.auditor.export` | §9 | `appRoutes.ts:43`, `routes.tsx:31,84` | `T-56-auditor-export.spec.ts:241-253` | Yes |
| API methods & types in `reportsApi.ts` (shared axios client) | §9 | `reportsApi.ts:12-26,437-455` | `T-56-auditor-export.spec.ts:216-229` | Yes |
| i18n keys in `en/reports.json`, `kn/reports.json`, `en/shell.json`, `kn/shell.json` | §9 | `en/reports.json:220-237`, `kn/reports.json:220-237`, `en/shell.json:30`, `kn/shell.json:30` | `npm run build` | Yes |
| **Tests — Backend Unit** | | | | |
| U1: Invalid `format`, `from > to`, `to > today`, span > 366 days, unknown `entryType` / `accountCode` / `status` → `RuleViolationException("INVALID_FILTER")` | §11 | `AuditorExportService.java:559-592` | `AuditorExportServiceUnitTest.java:20-52` | Yes |
| U2: Trial balance natural balance math (`ASSET`/`EXPENSE` vs `LIABILITY`/`INCOME`) + zero-activity accounts retained | §11 | `AuditorExportService.java:523-548` | `AuditorExportServiceUnitTest.java:54-81` | Yes |
| U3: Row cap: 5,001 `PDF` → `EXPORT_LIMIT_EXCEEDED`; 5,001 `XLSX` ok; 50,001 `XLSX` → `EXPORT_LIMIT_EXCEEDED` | §11 | `AuditorExportService.java:550-557` | `AuditorExportServiceUnitTest.java:83-98` | Yes |
| **Tests — Backend Integration (`AuditorExportIntegrationTest`)** | | | | |
| I1: All 4 endpoints unauthenticated → `401` | §11 | `AuditorExportController.java:25-74` | `AuditorExportIntegrationTest.java:172-186` | Yes |
| I2: All 4 endpoints without `report.auditor.export` (incl. user with only `report.view`) → `403` | §11 | `AuditorExportController.java:25-74` | `AuditorExportIntegrationTest.java:188-206` | Yes |
| I3: `GET /summary` (`ADMIN`, `BUSINESS`) returns exact counts + `trialBalanceBalanced = true` | §11 | `AuditorExportService.java:156-198` | `AuditorExportIntegrationTest.java:209-222` | Yes |
| I4: `GET /journal/export?format=XLSX` (`ADMIN`, `BUSINESS`): valid XLSX, letterhead, `HANDOVER` shows `—`, debit == credit, log row `AUDITOR_JOURNAL` / `XLSX` | §11 | `AuditorExportService.java:200-295` | `AuditorExportIntegrationTest.java:225-298` | Yes |
| I5: `GET /journal/export?format=PDF` (`ADMIN`, `BUSINESS`): valid `%PDF`, log row `AUDITOR_JOURNAL` / `PDF` | §11 | `AuditorExportService.java:200-295` | `AuditorExportIntegrationTest.java:264-272` | Yes |
| I6: `GET /journal/export?format=XLSX&entryType=RECEIPT`: contains only `RECEIPT` entries | §11 | `AuditorExportQueries.java:64-67` | `AuditorExportIntegrationTest.java:274-294` | Yes |
| I7: `GET /trial-balance/export?format=XLSX` (`ADMIN`, `BUSINESS`): all `sn_core.ledger_account` rows, total debit == total credit, log row `AUDITOR_TRIAL_BALANCE` | §11 | `AuditorExportService.java:297-345` | `AuditorExportIntegrationTest.java:301-368` | Yes |
| I8: `GET /loan-statements/export?format=XLSX` (`ADMIN`, `BUSINESS`): 3 sheets (`Loan Summary`, `Receipts`, `Charges`), reversal receipt negative, log row `AUDITOR_LOAN_STATEMENTS` | §11 | `AuditorExportService.java:347-521` | `AuditorExportIntegrationTest.java:414-447` | Yes |
| I9: `GET /trial-balance/export?format=XLSX` (`ADMIN`, `GROUP`): `sn_group` only, no `sn_business` leakage | §11 | `AuditorExportService.java:304` | `AuditorExportIntegrationTest.java:339-361` | Yes |
| I10: `GET /journal/export?format=PDF` exceeding 5,000 lines → `400 EXPORT_LIMIT_EXCEEDED`, no log row written | §11 | `AuditorExportService.java:220,550-557` | `AuditorExportIntegrationTest.java:371-397` | Yes |
| I11: `ReportJdbc` executes in read-only snapshot transaction | §11 | `ReportSnapshotSupport.java:22-35` | `AuditorExportIntegrationTest.java:400-411` | Yes |
| I12: `PermissionCatalogueTest`, `EndpointSecurityTest`, `MenuIntegrationTest` pass | §11 | `ReportPermissions.java:99-107`, `V36__T-56_auditor_export_seeds.sql:9-31` | `ReportSeedAndMenuIntegrationTest.java` | Yes |
| **Tests — Playwright (`frontend/e2e/T-56-auditor-export.spec.ts`)** | | | | |
| P1: `ADMIN` (`BUSINESS`) opens Reports → Auditor Export; 3 cards + balanced chip render | §11 | `AuditorExportPage.tsx:1-319` | `T-56-auditor-export.spec.ts:197-214` | Yes |
| P2: `ADMIN` (`BUSINESS`) downloads Excel/PDF on Journal, Trial Balance, Loan Statements (`200` + attachment headers); Download Log shows entries | §11 | `AuditorExportPage.tsx:86-107`, `ReportExportButtons.tsx:12-67` | `T-56-auditor-export.spec.ts:216-237` | Yes |
| P3: Non-admin without `report.auditor.export` — menu item hidden; direct route shows Forbidden | §11 | `appRoutes.ts:43` | `T-56-auditor-export.spec.ts:241-253` | Yes |
