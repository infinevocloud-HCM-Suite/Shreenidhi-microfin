# T-55 — Period Due List Test Report

Branch: `feature/T-55-period-due-list`
Date: `2026-12-29`

## Results

| Layer | Command / Suite | Result |
|---|---|---|
| Harness | `node .claude/scripts/check-harness.js --base origin/develop` | PASS (0 findings) |
| Backend unit | `ReportFilterValidationTest` (U1, U2), `ReportCodeTest` (U3) | PASS |
| Backend integration | `ReportSeedAndMenuIntegrationTest` (V33 permission & ADMIN grant = 10) | PASS |
| Backend integration | `PeriodDueReportIntegrationTest` (I1–I10, Testcontainers MySQL 8.4) | PASS (all 9 methods, exit 0) |
| Frontend lint | `npm run lint` (`eslint .`) | PASS |
| Frontend build | `VITE_API_BASE_URL=http://localhost:8080/api npm run build` | PASS (1588 modules, 5.21s) |
| Playwright E2E | `npx playwright test e2e/T-55-period-due-list.spec.ts` (E1–E3) | PASS (3 passed, 26.2s) |

## Fix loop 1 — 2026-12-29
1. **Frontend build env var:** `vite build` required `VITE_API_BASE_URL` → re-ran with `VITE_API_BASE_URL=http://localhost:8080/api` → PASS.
2. **Test fixture helpers:** `PeriodDueReportIntegrationTest` had mismatched helper signatures (`setLoginId`, `setPrimaryBranch`, `insertCustomer` columns, `TestBusinessApplications.insert`, `AssignmentKind.PERMANENT`, `Branch.setLoanType(RoleLoanType.BOTH)`, `statusChangedAt`, `cachedOutstanding`) → aligned with `ReportQueryIntegrationTest` → PASS.
3. **Stale compiled migration:** `backend/target/classes/db/migration/V33__T-19_loan_pipeline_screen.sql` from a prior local build caused Flyway duplicate-version error → deleted stale file from `target/classes` (not in `src/`) → PASS.

## Deliberate differences from spec
- `ReportFilterValidator` unit tests (`U1`, `U2`) were added to the existing `ReportFilterValidationTest.java` rather than creating a duplicate `ReportFilterValidatorTest.java`.
- `ReportSeedAndMenuIntegrationTest.java` was updated to expect `report.period_due.view` and 10 `ADMIN` grants under `report.%`.
- Borrower `q` search reuses the existing `BorrowerNamePort.matchingIds(loanType, q)` helper (already implemented for T-26) rather than custom SQL per schema.
- Full repository suite (`node .claude/scripts/run-tests.js`) and `self-review` in a new conversation should be run before final PR merge / rebase onto `origin/develop` once `spec/T-55-period-due-list` merges.
