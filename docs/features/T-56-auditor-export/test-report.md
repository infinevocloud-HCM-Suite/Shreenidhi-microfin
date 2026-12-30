# T-56 Test Report — Auditor Export (Journal, Trial Balance, Loan Statements)

| Field | Value |
|---|---|
| Branch | `feature/T-56-auditor-export` |
| Date | 2026-12-29 |
| Migration | `V36__T-56_auditor_export_seeds.sql` |

## Test Results

| Suite | Command | Result |
|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js --base origin/develop` | **PASS** (0 findings) |
| Backend unit | `AuditorExportServiceUnitTest` (`U1–U3`, incl. unknown `accountCode`) | **PASS** (3/3) |
| Backend security & catalogue | `PermissionCatalogueTest`, `EndpointSecurityTest`, `ReportSeedAndMenuIntegrationTest` (`I12`) | **PASS** |
| Backend integration (Testcontainers) | `AuditorExportIntegrationTest` (`I1–I11`) | **PASS** (7/7 test methods covering I1–I11) |
| Frontend lint | `npm run lint` (`eslint .`) | **PASS** |
| Frontend build | `tsc -b && vite build` (`VITE_API_BASE_URL=http://localhost:8080/api`) | **PASS** (1,600 modules, built cleanly) |
| Playwright E2E | `npx playwright test e2e/T-56-auditor-export.spec.ts` (`P1–P3`) | **PASS** (2/2) |

## Fix loops

### Fix loop 2 — 2026-12-29 (self-review findings)
- **Journal XLSX footer label bug:** `AuditorExportService.exportJournal` placed `"Totals"` in column 0 (`Entry ID`, `ColumnKind.INTEGER`), which `ExcelDocumentWriter` silently drops for non-numeric values. Moved `"Totals"` to column 2 (`Entry Type`, `ColumnKind.TEXT`).
- **Unit test `U1`:** made `validateAccountCodeExists` package-private `static` and added unknown `accountCode` (`"9999"`) assertion.
- **Integration tests `I4`, `I7`, `I9`, `I10`, `I11`:**
  - `I4`: asserted Journal XLSX footer totals (`11000.00` debit == `11000.00` credit).
  - `I7`: replaced `>=` with exact row count (`totalAccounts + 6`), asserted all `sn_core.ledger_account` codes present, asserted footer debit/credit/difference, and verified `AUDITOR_TRIAL_BALANCE` download log rows.
  - `I9`: switched from `/summary` to `GET /api/reports/auditor/trial-balance/export?format=XLSX` as `ADMIN (GROUP)` asserting all zero amounts.
  - `I10`: added `rejectsJournalPdfWhenRowCountExceedsCap` (batch-inserts 5,001 lines, asserts `400 EXPORT_LIMIT_EXCEEDED` and 0 download-log rows).
  - `I11`: added `reportJdbcRunsInReadOnlyRepeatableReadSnapshot` asserting `isActualTransactionActive()`, `isCurrentTransactionReadOnly()`, `REPEATABLE-READ`, and `@@transaction_read_only = 1`.
- **Playwright `P1–P3`:** `P1` navigates via Reports → **Auditor Export** menu buttons; `P2` clicks all 6 export buttons and checks `/app/reports/downloads` displays the auditor entries; `P3` expands Reports menu to confirm `Auditor Export` is hidden before asserting `Access denied`.
- **Checklist:** filled in all `code file:line`, `test file:line`, and `done` cells in `checklist.md`.

### Fix loop 1 — 2026-12-29
- **Test fixture `AuditorExportIntegrationTest.saveLoan`:** updated setter names to match `BusinessLoanAccount` (`interestRate`, `tenureMonths`, `totalReceivable`, `instalmentAmount`, `instalmentCount`, `startDate`, `endDate`, `statusChangedAt`), and added required `loan_receipt` columns (`recorded_at`, `outstanding_after`, `instalment_due_after`, `charges_due_after` from `V14`).
- **Stale build artifact:** ran `mvnw clean` to clear leftover `target/classes/db/migration/V34__T-55_period_due_permissions.sql` from a previous local branch.
- **Playwright mock shape:** updated `sn.session` localStorage payload in `T-56-auditor-export.spec.ts` to match the app's `{ status: 'authenticated', user: { ..., displayName, workspaces, branchIds }, workspace, actions }` shape.
- **Result:** All targeted backend tests, frontend lint/build, and Playwright E2E passed.

## Deliberate differences from spec

- `ReportExportButtons.tsx` gained optional `action` and `testIdPrefix` props (defaulting to `'report.export'` and existing test IDs) so `AuditorExportPage` reuses the shared component with `report.auditor.export` without duplicating export button logic.
- Column name `loan_receipt.reverses_receipt_id` used (matching actual `V2` DDL; spec prose wrote `reversal_of_receipt_id`).

## Remaining notes

- Full repository-wide CI (`mvnw verify` + all Playwright specs) will run on the PR once opened.
- `feature/T-56-auditor-export` was branched from `spec/T-56-auditor-export` (`6a7f782`) because `gh pr create` is blocked by the environment hook; rebase onto `origin/develop` once the spec PR is merged.
