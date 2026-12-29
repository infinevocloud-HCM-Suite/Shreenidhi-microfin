# T-56 Test Report — Auditor Export (Journal, Trial Balance, Loan Statements)

| Field | Value |
|---|---|
| Branch | `feature/T-56-auditor-export` |
| Date | 2026-12-29 |
| Migration | `V34__T-56_auditor_export_seeds.sql` |

## Test Results

| Suite | Command | Result |
|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js --base origin/develop` | **PASS** (0 findings) |
| Backend unit | `AuditorExportServiceUnitTest` (`U1–U3`) | **PASS** (3/3) |
| Backend security & catalogue | `PermissionCatalogueTest`, `EndpointSecurityTest`, `ReportSeedAndMenuIntegrationTest` (`I12`) | **PASS** |
| Backend integration (Testcontainers) | `AuditorExportIntegrationTest` (`I1–I9`) | **PASS** (5/5 test methods covering I1–I9) |
| Frontend lint | `npm run lint` (`eslint .`) | **PASS** |
| Frontend build | `tsc -b && vite build` (`VITE_API_BASE_URL=http://localhost:8080/api`) | **PASS** (1,600 modules, built cleanly) |
| Playwright E2E | `npx playwright test e2e/T-56-auditor-export.spec.ts` (`P1–P3`) | **PASS** (2/2) |

## Fix loops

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
