# T-22 Dashboard — Test Report

Branch: `feature/T-22-dashboard`
Base: `origin/develop` (`98bebb39`)
Spec: `docs/features/T-22-dashboard/spec.md` (`APPROVED`, Owner 2026-12-29)

## Harness & Final Test Suite (`node .claude/scripts/run-tests.js`)

Command: `node .claude/scripts/check-harness.js --base origin/develop`
Result: `HARNESS CHECK PASS (0 findings)`

Command: `node .claude/scripts/run-tests.js` (log dir: `.claude/results/2026-12-29T13-48-21-657Z`)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify | PASS | 684 tests, 0 failed, 0 errors, 0 skipped | 2567s |
| Frontend lint | PASS | clean | 11s |
| Frontend unit | PASS | Tests 57 passed (57) | 5s |
| Frontend build | PASS | built in 9.38s | 39s |
| Playwright e2e | FAIL | 204 passed, 1 failed (12 skipped, pre-existing project config) | 572s |

### Notes on Playwright E2E Result
- **All T-22 specs passed (`8/8`)**: `frontend/e2e/T-22-dashboard.spec.ts` (`P1`–`P8`) passed cleanly.
- **All T-00 specs passed (`12/12`)**: `frontend/e2e/T-00-shared-pieces.spec.ts` (`P1`–`P12`) passed cleanly.
- **Single failure (unrelated to T-22)**: `e2e/T-20-collection-screen.spec.ts:399` (`P3 & P4` line `597`: `expect(duesCalls).toBeGreaterThan(prevDuesCalls)` expected `> 5`, received `5`) failed due to an existing synchronous race before the async `/api/collection/dues` refresh fires under full-suite load. When run in the targeted verification batch (`T-05`, `T-20`, `T-22`, `T-49`, 23 tests), `T-20-collection-screen.spec.ts` passed all 5 tests cleanly; `T-20-collection-screen.spec.ts` was left untouched per rule 9.

## Targeted Verification Runs
- Backend T-22 suite (`ReportFilterValidationTest`, `EfficiencyTest`, `PermissionCatalogueConsistencyTest`, `EndpointSecurityTest`, `ArchitectureTest`, `DashboardIntegrationTest`): **45 passed, 0 failed, 0 errors, 0 skipped** (re-verified `DashboardIntegrationTest` after self-review fixes: **4 passed**).
- Targeted Playwright batch (`T-05`, `T-20`, `T-22`, `T-49`): **23 passed** (including all 8 `T-22` tests).

## Fix Loops
- **Fix loop 1 (`DashboardIntegrationTest` I9 fixture)**: `collectionFiguresMatchCollectionSummaryAndDailyCollectionReportAndValidatePeriod` failed on `I9` (`loansPending` `1` vs `2` from `/api/collection/summary`) because seeded `l1i1` still had `paidAmount = 0, PENDING`, whereas `CollectionQueryService` reads `loan_installment.paid_amount`. Updated `l1i1` (`1000.00`, `PAID`) to match real posting state → passed `4/4`.
- **Fix loop 2 (Self-review BLOCKING/WARNINGS fixes & rebase)**: Moved `/app/reports?tab=overdue-emi` gated link to `card-penalty-due` in `PortfolioSection.tsx`, checked multi-branch visibility across all held `dashboard.*` scopes and validated custom date range before refetch in `DashboardPage.tsx`, strengthened `I17` (`inSnapshot` + `report_download_log` checks on all 3 endpoints) and `I6` zero assertions in `DashboardIntegrationTest.java`, bumped migration `V33` → `V34` after `T-19` rebase → `DashboardIntegrationTest` passed `4/4`, Playwright `20/20`, harness `0 findings`.
- **Fix loop 3 (Full Playwright cross-suite collision & P7 route permission)**: Changed informational `<Alert severity="info">` banners in `DashboardPage.tsx` and `DashboardSectionFrame.tsx` to `role="status"` so `getByRole('alert')` in `T-05` and `T-49` only matches error snackbars; seeded parent `'report.view'` in `T-22-dashboard.spec.ts` `P7` so `/app/reports?tab=overdue-emi` passes route guard → targeted batch `23/23` passed, full `run-tests.js` Backend `684/684` + FE lint/unit/build clean + Playwright `204/205` (only unrelated `T-20:597` timing race).

## Deliberate Differences from Spec
1. **Flyway version `V34` instead of `V33`**: `V33` was claimed by `T-19` on `origin/develop`; migration uses `V34__T-22_dashboard_permissions.sql` (permitted by `spec.md` §14.6).
2. **`ReportFilterValidator.validatePeriod`**: Added `validatePeriod(LocalDate from, LocalDate to, LocalDate today)` on `ReportFilterValidator` as required by `spec.md` §2 rule 4 and §11 `U1`, delegating to `validateEfficiencyRange` with `(null, null)` defaulting to `(today, today)` and translating errors to `RuleViolationException("VALIDATION_FAILED", ...)` (whereas `spec.md` §6/§14.7 noted `ReportFilterValidator` as unchanged).
3. **Kannada i18n parity (`kn/dashboard.json`)**: Added `frontend/src/shared/i18n/kn/dashboard.json` and cleaned placeholder `shell.home.*` keys from both `en/shell.json` and `kn/shell.json` to satisfy `T-49` `i18n.test.ts` parity rules.
4. **`T-00-shared-pieces.spec.ts` (`P6`–`P8`) update**: With owner approval (Option 2), updated `T-00-shared-pieces.spec.ts` `P6`–`P8` from the removed placeholder `HomePage` test IDs (`sample-amount`, `sample-date`, `ping-button`) to verify the same formatted currency/date, `401` session clear/redirect, and `403` snackbar invariants on `DashboardPage` (`/app/home`). Note for `/docs-sync`: `spec.md` §10 line 264 stated `T-00-shared-pieces.spec.ts` did not assert on those placeholder elements.

## Owner review run (2026-12-30, commit `89f1880`)

| Suite | Result | Detail |
|---|---|---|
| Backend verify | PASS | 684 tests, 0 failed, 0 errors, 0 skipped (`.claude/results/2026-12-30T06-42-34-450Z`) |
| Frontend lint / unit / build | PASS | clean / 57 passed / built |
| Playwright e2e | 206 passed, 1 failed | T-22 P1–P10 and T-00 P1–P12 all passed; the one failure is the pre-existing `T-20-collection-screen.spec.ts:597` timing race under full-suite load |

Review fixes: V34 comments, pending-stage list covers every stage of the loan type, invalid custom range shows a notice,
home.view-only landing links use the menu label, Playwright P9/P10, spec clarifications. Reviewer agent: BLOCKING 0.
