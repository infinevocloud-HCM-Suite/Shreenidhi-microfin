# T-20 Test Report

Branch: `feature/T-20-collection-screen` (stacked on `feature/T-21-loan-accounts-statement` per manager review plan)

## Verification Summary — 2026-12-22

| Suite | Command | Result | Detail |
|---|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js --base origin/develop` | PASS | `HARNESS CHECK PASS (0 findings)` |
| Backend unit + ArchUnit | `.\mvnw.cmd test -Dtest=ArchitectureTest,CollectionDueStatusTest,CollectionQueryValidationTest,CollectionScopeTest,BusinessLoanOwnershipHeldPeriodsTest` | PASS | `Tests run: 33, Failures: 0, Errors: 0` (`ArchitectureTest` 27/27, `U1–U4`) |
| Backend seeds + catalogue | `.\mvnw.cmd test -Dtest=CollectionSeedAndMenuIntegrationTest,MenuSeedIntegrationTest,PermissionCatalogueConsistencyTest` | PASS | `Tests run: 4, Failures: 0, Errors: 0` (`I1`) |
| Endpoint security | `.\mvnw.cmd test -Dtest=EndpointSecurityTest` | PASS | `Tests run: 2, Failures: 0, Errors: 0` |
| Backend Collection IT (`I2–I11`) | `.\mvnw.cmd test -Dtest=CollectionControllerIntegrationTest` | FAIL (1 assertion) | `Tests run: 4, Failures: 1, Errors: 0` — `I2–I7`, `I9–I11`, `I8` entityLoadCount pass; `I8` statement count `11L > 8L` |
| Frontend lint | `npm run lint` | PASS | 0 ESLint errors |
| Frontend unit | `npm test` | PASS | 16 files, `46 passed (46)` |
| Frontend build | `VITE_API_BASE_URL=/api npm run build` | PASS | `tsc -b && vite build` clean (`16.77s`) |
| Playwright E2E (`T-20`) | `npx playwright test e2e/T-20-collection-screen.spec.ts` | PASS | `4 passed (29.0s)` (`P1–P8`) |

Full `node .claude/scripts/run-tests.js` has not yet been re-run on `feature/T-20-collection-screen` pending owner decision on the two blockers below.

## Open Spec Blockers (Awaiting Owner Decision)

1. **`T-20` `I8` statement count (`11L` actual vs `<= 8L` in `spec.md` §11):**
   - `CollectionControllerIntegrationTest.filtersHistoryByExactOwnHeldPeriodsAndBoundsStatementCountOn5000Receipts:492` fails `Expecting actual: 11L to be less than or equal to: 8L` (its `LoanReceipt` entity-load assertion `<= 20` passes).
   - Executing `spec.md` §8.3 issues **11 constant SQL statements** per page regardless of the 5,000 branch receipts: `1` `heldPeriods` + `2` `findAll(spec, pageable)` (SELECT + COUNT) + `1` `loan_account` + `1` `loan_allocation` + `1` `findReversedReceiptIds` + `1` `BorrowerNamePort.detailsOf` + `1` `BranchReadService.namesOf` + `1` `StaffReadService.displayNames` + `2` `LookupService.values("PAYMENT_MODE")`. Because `ledger` cannot join `business` (`ArchitectureTest`) and `Specification` + `PostingSupport.buildReceiptSummary` require these lookups, 11 statements cannot fit into `<= 8` without adjusting `I8`'s bound in `spec.md` (e.g., to `<= 12` like `I3`).
2. **Inherited from stacked `T-21` base:** `PreAuthorizeRulesTest` failure on `LoanAccountController` export handlers (`T-21/test-report.md`).

## Deliberate Differences from `spec.md`

1. **Flyway version (`V24` vs `V25`):** `backend/src/main/resources/db/migration/V24__T-20_collection_menu.sql` uses `V24` instead of `V25` (`spec.md` §5/§12/§14) because `feature/T-21-loan-accounts-statement` uses `V23` on this stacked base and `T-34` is not merged yet.
