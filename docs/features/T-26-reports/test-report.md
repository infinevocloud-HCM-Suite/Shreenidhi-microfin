# T-26 Test Report

- **Branch**: `feature/T-26-reports` (rebased onto `origin/develop` `84bb7d9`)
- **Spec**: [docs/features/T-26-reports/spec.md](spec.md) (`APPROVED`, Owner 2026-12-24)
- **Checklist**: [docs/features/T-26-reports/checklist.md](checklist.md)
- **Harness check**: `node .claude/scripts/check-harness.js --base origin/develop` -> `HARNESS CHECK PASS (0 findings).`

## Full Test Suite Results (`node .claude/scripts/run-tests.js`)

| Suite          | Result | Detail                                   | Time  |
|----------------|--------|------------------------------------------|-------|
| Backend verify | PASS   | 614 tests, 0 failed, 0 errors, 0 skipped | 2966s |
| Frontend lint  | PASS   | clean                                    | 14s   |
| Frontend unit  | PASS   | Tests 48 passed (48)                     | 8s    |
| Frontend build | PASS   | built in 12.91s                          | 45s   |
| Playwright e2e | PASS   | 169 passed, 0 failed                     | 552s  |

Logs: `.claude/results/2026-12-24T15-23-18-988Z`

### T-26 Coverage Summary
- **Backend Unit Tests (`U1`–`U6`)**: `ReportFilterValidationTest`, `NextRunCalculatorTest`, `EfficiencyTest`, `SchedulePeriodTest`, `RecipientRulesTest`, `OutboxMailPayloadTest`, `ReportExporterTest`.
- **Backend Integration & Architecture (`I1`–`I15`)**: `ReportSeedAndMenuIntegrationTest`, `ReportQueryIntegrationTest` (Loan, Daily Collection incl. `OLDER` >24 unpaid months & 5-sheet XLSX <= 14 statements, Overdue EMI BL/GL + `BRANCH` scope, Agent Efficiency holder-on-day + `total` row, Download Log `ALL`/`BRANCH`/`OWN` + page-0 `SCREEN`), `ReportExportIntegrationTest` (all 15 endpoints auth/workspace checks, XLSX/PDF letterhead & 5,000-row cap), `ReportScheduleAndMailIntegrationTest` (CRUD/scope/optimistic lock/audit, dispatch lock/retries/`EXPORT_LIMIT_EXCEEDED`/run-now, outbox concurrent claim/retries/cleanup), `SmtpMailerIntegrationTest` (GreenMail STARTTLS), `ProdProfileIntegrationTest#i12*` + `ProdStartupCheckTest` (`sn_report` `performance_schema` read routing & write rejection, mandatory `REPORT_DB_HOST` in `prod`), `LoanAccountsIntegrationTest` (`T-21` letterhead + `report_download_log` + `sn_report` routing), `PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest`, `EndpointSecurityTest`, `ArchitectureTest`.
- **Playwright E2E (`P1`–`P5`)**: `frontend/e2e/T-26-reports.spec.ts` (`5 passed`).

## Deliberate Differences from Spec

1. **Migration Version Number**: `spec.md` §5/§12 initially drafted `V29`; renumbered to `V27__T-26_reports_seeds.sql` (the next free version after `V26__T-54_remaining_target_tables.sql` on `origin/develop`), as permitted by `spec.md` §5.
2. **Additive Display Fields in Report DTOs (UI labels)**:
   - `MonthlyDuesSheet` includes `penaltyDueTotal` and `grandTotal` so the Daily Collection monthly footer displays server-computed penalty and grand totals alongside `totals`.
   - `AgentEfficiencyResponse.DailyPoint` / `MissedRow` / `ReceiptRow` include `agentName`, `creditedAgentName`, and `collectedByName` alongside the spec user IDs so the sub-tables render staff names directly without additional frontend lookups.
3. **Existing Global Seed/Startup Tests Updated for `T-26` Requirements**:
   - `LoanProductsAndSettingsIntegrationTest.flywayV5SeedsAllTablesAndPermissionsCorrectly`: added the 3 new `V27` `sn_core.app_setting` keys (`report.email_alert_recipients`, `report.email_allowed_domains`, `report.email_max_retries`) to the sorted `containsExactly` list.
   - `MigrateProfileIntegrationTest.i4ProdToleratesFutureMigrationRow`: supplied `REPORT_DB_HOST`, `REPORT_DB_USER`, and `REPORT_DB_PASSWORD` for the full `prod` profile startup check required by Rule 18 (`ProdStartupCheck`).
