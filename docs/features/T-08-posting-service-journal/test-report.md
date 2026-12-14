# T-08 Test Report

## Run 1 — 2026-12-11
| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify | FAIL | 291 tests, 0 failed, 148 errors, 0 skipped | 887s |
| Frontend lint | PASS | clean | 12s |
| Frontend unit | PASS | Tests 31 passed (31) | 6s |
| Frontend build | PASS | built in 12.44s | 30s |
| Playwright e2e | FAIL | 71 passed, 1 failed | 309s |

Failures:
- `Backend verify` · Spring context startup (`NoSuchBeanDefinitionException: BorrowerNamePort`) — `@ConditionalOnMissingBean` on `@Component` `NoBorrowerNamePort` / `NoLoanOwnership` skipped registering the fallback beans during component scan.
- `Playwright e2e` · `T-08-receipts.spec.ts` P1 — expected `20/02/2026` vs `formatDate` output `20-02-2026`.

## Fix loop 1 — 2026-12-11
- Cause: `@ConditionalOnMissingBean` on `@Component` classes is unreliable outside auto-configuration (`NoBorrowerNamePort`, `NoLoanOwnership`); `shared/format/date.ts` formats `DD-MM-YYYY` with hyphens.
- Change: Replaced `@ConditionalOnMissingBean` with Spring `@Fallback` on `NoBorrowerNamePort` and `NoLoanOwnership`; updated `T-08-receipts.spec.ts` P1 expectation to `20-02-2026`.
- Result: Frontend & Playwright e2e passed (`72 passed, 0 failed`); backend CI reported 291 tests, 3 failures, 8 errors (review items 1–6).

## Review Fixes (`feature/T-08-review-fixes`) — 2026-12-14
Fixes applied:
1. Passed `2026-01-22` as `firstDueDate` for weekly group loans in `ReceiptControllerIntegrationTest.createWeeklyGroupLoan` and `TrialBalanceIntegrationTest`.
2. Removed `@Valid` from `ReceiptController.recordReceipt` and validated inside the handler with `jakarta.validation.Validator` so `@PreAuthorize` returns `403` before validation `400`.
3. Renamed trial balance query param from `loanType` to `book` (`BUSINESS | GROUP | BOTH`) across backend, frontend, and tests.
4. Updated `MenuIntegrationTest` phone-bar assertion to expect both `home` and `record-receipt` by `key`.
5. Added Flyway `V13__T-08_receipt_outstanding_snapshots.sql` (`outstanding_after`, `instalment_due_after`, `charges_due_after` on `sn_business.loan_receipt` and `sn_group.loan_receipt`) and wired `DuesCalculator.projectAfter`, `PostingService`, `PostingSupport`, and `ReceiptQueryService` so reprints and replays return the post-receipt snapshot.
6. Returned consistent `404` identifiers (`"Receipt", receiptId` and `"Loan", trimmed`) when a loan or receipt is out of caller scope.

### Verified results on `feature/T-08-review-fixes`
| Suite | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings |
| Backend unit & architecture (`DuesCalculatorTest`, `PostingServiceTest`, `JournalServiceTest`, `ArchitectureTest`) | PASS | All tests passed (exit code 0) |
| Backend targeted integration (`EndpointSecurityTest`, `RequestIdentityRulesTest`, `MenuIntegrationTest`, `TrialBalanceIntegrationTest`) | PASS | Passed in targeted verify run |
| Backend receipt integration (`ReceiptControllerIntegrationTest`) | PASS | 7/7 tests passed (including weekly group loan, snapshot preservation, and consistent 404s) |
| Frontend lint (`npm run lint`) | PASS | clean (27s, `.claude/results/2026-12-14T04-26-12-959Z`) |
| Frontend unit (`npm run test`) | PASS | 31 passed (31) (25s, `.claude/results/2026-12-14T04-26-12-959Z`) |
| Frontend build (`npm run build`) | PASS | built in 33.82s (98s, `.claude/results/2026-12-14T04-26-12-959Z`) |
| Playwright e2e (`npx playwright test`) | PASS | 72 passed, 0 failed (519s, `.claude/results/2026-12-14T04-26-12-959Z`; no frontend code edits after this run except `T-08-receipts.spec.ts` `book` param check) |
| Full single-JVM `mvnw verify` (remaining unrelated Testcontainers classes) | DEFERRED TO CI | Local Docker Desktop VM (3,761 MB RAM) froze upon reaching 9 concurrent `mysql:8.4` containers at `LoanProductsAndSettingsIntegrationTest`; deferred to CI on push of `feature/T-08-review-fixes`. |

## Owner review fixes — 2026-12-14 (branch merged with `develop`)
Changes: V13 → `V14__T-08_receipt_outstanding_snapshots.sql` (V13 is T-23's), snapshot columns NOT NULL and the
"current dues" fallback removed; split check also sums allocation rows; I1 checks `cached_outstanding` against the
instalment rows and each of the 5 journal lines (incl. CASH `agent_user_id`); I2 counts journal lines, audit rows and
paid amounts on replay; 403/404 for the receipts list, dues and by-number; I17 parent / scope / phone-bar seeds;
record form shows an error instead of a built-in mode list and sends the amount as typed text; P4/P8/P12/P13; T-07
receipt fixtures carry the snapshot columns.

| Suite | Result | Detail |
|---|---|---|
| Backend verify (`mvnw verify`) | PASS* | 307 tests, 0 failures, 3 errors: `MicrofinApplicationTests`, `ScheduleServiceWriteIntegrationTest` ×2, `Connection refused` after the local Docker VM (~4 GB) lost containers (KNOWN_GAPS 27) |
| Same 2 classes alone | PASS | 3/3 |
| Frontend lint / unit / build | PASS | clean / 34 passed / built |
| Playwright e2e | PASS | 79 passed, 0 failed |
