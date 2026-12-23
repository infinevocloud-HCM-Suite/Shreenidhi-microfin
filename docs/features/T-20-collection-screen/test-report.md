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

## Owner review — 2026-12-23 (branch merged with `develop`, after T-21 review fixes and T-34)

Full `node .claude/scripts/run-tests.js` on the merged branch:

| Suite | Result | Detail |
|---|---|---|
| Backend verify | PASS | 570 tests, 0 failed, 0 errors, 0 skipped |
| Frontend lint | PASS | clean |
| Frontend unit | PASS | 48 passed (48) |
| Frontend build | PASS | `tsc -b && vite build` clean |
| Playwright e2e | PASS on re-run | 163 passed, 1 failed in the full run: `T-25-shared-ui-files.spec.ts` P9 (click on the snackbar Close button timed out); the T-25 file re-run alone passed 24 of 24. Not a T-20 test; T-20 file 5 of 5 |

Changes made in the review:

1. **I8 bound amended by the owner to `<= 12`** (spec §11 and the test): the history page issues 11 constant statements, which spec §8.3 itself requires; the old bound of 8 could not be met.
2. **Flyway `V25`**, as the spec says: T-21 took `V23` and T-34 took `V24` on `develop`.
3. **`MenuIntegrationTest`** phone-bar options now include `collection-screen` (4 options).
4. **Test fixtures** create a `loan_application` per loan (FK added by T-34 `V24`).
5. **Added assertions:** I2 summary for `ALL` / `BRANCH`; `OWN` `branchId` narrowing on dues, summary and history; I3 parity on every row; I4 waiver, closed-today, foreclosed-today figures and per-row `paidToday` for both reversal cases; I5 `q` by loan number and customer number, `sort=overdueInstalments,desc`, `NOT_DUE`; I9 system user excluded; I10 `heldBy` empty, `q` loan number only, `borrowerPhone` null, empty `OWN` summary; P1 row order; P2 `q`, Status `ALL`, `heldBy` on the Dues request; P4 summary refresh; P5 full-screen sheet and compact summary strip.
6. **Screen:** reversal figures shown (earlier receipts reversed today, net movement today); one compact summary strip on a phone; summary load error with Retry (new Playwright test); receipt status chips use `loans:receiptStatus` labels; 44 px status link on the phone card.
7. **`docs/KNOWN_GAPS.md` 54:** dues figures are loaded in chunks of 500 loan ids.
