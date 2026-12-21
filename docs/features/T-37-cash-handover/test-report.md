# Test Report — T-37

## 2026-12-17 — Developer build (`feature/T-37-cash-handover`, branch head `9b6d331`, V19)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`cd backend; .\mvnw.cmd -B verify`) | PASS | 422 tests, 0 failures, 0 errors, 0 skipped | 19m05s |
| Frontend lint (`npm run lint`) | PASS | 0 errors | <5s |
| Frontend unit (`npm run test`) | PASS | 45 tests passed, 0 failed | <10s |
| Frontend build (`npm run build`) | PASS | Vite production bundle built | 5.31s |
| Playwright E2E (`npm run test:e2e`) | PASS | 124 tests passed, 0 failed (includes T-37 `P1–P8`) | 386s |

### Suites covered
- Unit (`U1–U4`): `CashLimitGuardTest` (`U1`), `HandoverFiguresTest` (`U2`), `JournalServiceTest` (`U3` `handoverLinesBalancedAndAttributed`, `U4` `loanIdRequiredExceptForHandover`), `PostingServiceTest` (`requestIdReplay`)
- ArchUnit: `ArchitectureTest` (23 rules)
- Testcontainers MySQL 8.4 (`I1–I21`): `CashHandoverIntegrationTest` (7/7 test methods covering `V19` migration, schema/FK/permissions/grants, `/me`, `/me/declaration` + audit, `/confirm` SHORT + trial balance + audit, 409/400 validation guards, `cash.limit_per_agent` single/cross-schema/`record_for_other`/replay, `closeMigratedCash`, scope filtering & `/{id}` 404, `OWN` `/today` 403, `sn_group` isolation, concurrent confirm threads, and 403 per endpoint), plus updated seed counts in `MenuIntegrationTest`, `TrialBalanceIntegrationTest`, and `ReceiptControllerIntegrationTest`
- Playwright E2E (`P1–P8`): `frontend/e2e/T-37-cash-handover.spec.ts` (mocked API flows verifying `My cash` + phone bar/menu, declaration `OPEN`, cashier confirm SHORT + remarks guard, Shortfalls tab, History detail drawer, `Record receipt` 409 `CASH_LIMIT_EXCEEDED` pop-up, concurrent receipt `HANDOVER_EXPECTED_CHANGED` reload, and unauthorized redirect/menu hiding)

### Reviewer follow-ups / notes (non-blocking)
1. `CashHandoverAuditListener.java:73-77` has an unused `@SuppressWarnings("unused")` `keep(BigDecimal)` helper + `BigDecimal` import.
2. `CashHandoverQueryService.today` issues per-agent `CashInHand` queries in a loop (4 queries per agent, same pattern noted in `KNOWN_GAPS` #30).

## 2026-12-17 — Review fixes (`feature/T-37-cash-handover`, all 9 review items fixed locally)

Fixed in this pass (committed locally under `BirenGit`, not pushed):
1. `CashHandoverRowEnsure.insertOpenRow` + `CashHandoverService`: replaced `INSERT IGNORE` with JPA `saveAndFlush` in `REQUIRES_NEW` and narrow duplicate-key catch (`SQLException` `1062` / `23000` `uk_cash_handover_agent_date`); documented in `spec.md` §8 Locking.
2. `HandoverHistoryTable.tsx`: added `agentUserId` (`Agent`) select filter in `FilterBar` + auto page reset to `0` on filter changes.
3. `CashHandoverIntegrationTest.java`: added `GET /api/cash-handovers/{id}` `200`, filtered `GET /api/cash-handovers` + `400` bad-range check, `closeMigratedCash` negative-balance skip + 2 `HANDOVER` entries check, and direct DB/`audit_log`/`loan_receipt` count assertions for `I3`, `I4`, `I12`, `I16`.
4. `CashInHand` + `CashHandoverQueryService` (`today`, `shortfalls`): batched `byAgentMap` / `onDateByAgentMap` / `totalByAgentMap` queries to eliminate N+1 loops.
5. `CashHandoverAuditListener.java`: removed unused `BigDecimal` import and `keep()` helper.
6. `ConfirmHandoverDialog.tsx` & `MyCashCard.tsx`: enforce `/^\d+(\.\d{1,2})?$/` decimal precision check before submission.
7. `T-37-cash-handover.spec.ts`: added desktop sidebar navigation check in `P1`, branch switch in `P3`, and History `Agent` filter check (`agentUserId=10`) in `P5`.
8. `spec.md` & `docs/tracker.md`: fixed `POST /api/loans/{loanId}/receipts` and `V19` references.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| T-37 Backend suite (`CashHandoverIntegrationTest`, `CashLimitGuardTest`, `HandoverFiguresTest`, `JournalServiceTest`, `PostingServiceTest`, `ArchitectureTest`) | PASS | 43 tests, 0 failures, 0 errors, 0 skipped | 119s |
| Frontend lint (`npm run lint`) | PASS | 0 errors | <5s |
| Frontend unit (`npm run test`) | PASS | 45 tests passed, 0 failed | 4.54s |
| Frontend build (`VITE_API_BASE_URL=/api npm run build`) | PASS | `tsc -b && vite build` | 14.65s |
| T-37 Playwright E2E (`npx playwright test e2e/T-37-cash-handover.spec.ts`) | PASS | 5 tests passed, 0 failed (`P1–P8`) | 21.5s |

## 2026-12-18 — Owner review send-back fixes (`feature/T-37-cash-handover`, merged `origin/develop`, V20)

Fixed after owner review on `16d4cdd`:
1. **Must Fix #1 & #2 (`CashHandoverService.lockOrCreateOpenRow`, deleted `CashHandoverRowEnsure`):** Merged `origin/develop` (`T-33` `V19`) and restored §8 in-transaction `INSERT` (`entityManager.persist` + `flush` with narrow `1062`/`uk_cash_handover_agent_date` duplicate-key catch and `entityManager.clear()`). Replaced `findByAgentUserIdAndHandoverDate` + `entityManager.refresh` with `existsByAgentUserIdAndHandoverDate` so `lockByAgentUserIdAndHandoverDate` (`SELECT ... FOR UPDATE`) always hydrates fresh committed state without overwriting concurrent `CONFIRMED`/`SHORT` rows. Reverted `spec.md` §8 `Locking:` paragraph to approved wording.
2. **Must Fix #3 (`BusinessCashHandoverRepository`, `GroupCashHandoverRepository`):** Excluded `OPEN` rows from `latestPerAgentInternal` (`c.status <> OPEN` and `MAX(c2.handoverDate) ... WHERE c2.status <> OPEN`) so a prior `SHORT` stays listed on `/shortfalls` even after today's `OPEN` declaration.
3. **Should Fix #4 (`I19`):** Added dedicated `@Test groupWorkspaceLifecycleAndIsolation` running full `I2–I4` in `sn_group` (`GET /me`, declaration + `audit_log`, `SHORT` confirm + `sn_group.journal_entry`, and empty `sn_business` verification).
4. **Should Fix #5 (`I1`):** Added assertions that `ck_journal_entry_type` accepts `HANDOVER`, `ck_cash_handover_amounts` rejects negative `shortfall` and negative `declared_amount`, account `1030` is `ASSET`, and `cash-handover` menu parent is `collection`.
5. **Should Fix #6 (package cycle):** Removed `ledger.posting.CollectionPermissions` import from `CashHandoverQueryService`.
6. **Should Fix #7 & Notes #8–#11:** Renumbered `V19__T-37_cash_handover.sql` → `V20__T-37_cash_handover.sql` after `T-33` (`V19`) merged to `develop`, updated `CashHandoverIntegrationTest` for `TestCustomers` FK, fixed `V20` / `POST /api/loans/{loanId}/receipts` and out-of-scope `branchId` notes in `spec.md` / `tracker.md` / `checklist.md`, and passed confirmer-only `eval.remarks()` to `CashHandoverConfirmed` (`reason` stays `null` when cashier leaves remarks blank).
7. **Playwright mock note (Note #10):** `frontend/e2e/T-37-cash-handover.spec.ts` (`P1–P8`) uses mocked `/api/**` Playwright route handlers (consistent with the rest of the repo's Playwright suites) rather than live backend receipt posting or a second browser context.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| T-37 & impacted backend suite (`CashHandoverIntegrationTest` 10, `CashLimitGuardTest` 1, `HandoverFiguresTest` 1, `JournalServiceTest` 5, `PostingServiceTest` 5, `MenuIntegrationTest` 3, `TrialBalanceIntegrationTest` 1, `ReceiptControllerIntegrationTest` 7, `ArchitectureTest` 23) | PASS | 57 tests, 0 failures, 0 errors, 0 skipped (`V1..V20` on MySQL 8.4) | 7m25s |
| DB privileges, menu seed & startup (`DatabasePrivilegesIntegrationTest` 1, `MenuSeedIntegrationTest` 1, `MicrofinApplicationTests` 1) | PASS | 3 tests, 0 failures, 0 errors, 0 skipped | 2m40s |
| Frontend lint (`npm run lint`) | PASS | 0 errors | <5s |
| Frontend unit (`npm run test`) | PASS | 45 tests passed, 0 failed | 12.34s |
| Frontend build (`VITE_API_BASE_URL=/api npm run build`) | PASS | `tsc -b && vite build` | 10.05s |
| T-37 Playwright E2E (`npx playwright test e2e/T-37-cash-handover.spec.ts`) | PASS | 5 tests passed, 0 failed (`P1–P8`, mocked APIs) | 34.3s |

## 2026-12-18 — Owner review fix (`feature/T-37-cash-handover`, `f789322`, V20)

Fixed in review: today's `cash_handover` row is created with a native `INSERT … ON DUPLICATE KEY UPDATE id = id`
(`CashHandoverRepository.insertOpenIfAbsent`, per schema) instead of `persist` + catching duplicate key `1062`. A
duplicate-key flush failure marks the Hibernate transaction rollback-only, so the loser of a first-row race (double-tap
declare, or declare + confirm) failed at commit. New tests I20d, I20e.

| Suite | Result | Detail | Time |
|---|---|---|---|
| T-37 backend (`CashHandoverIntegrationTest` 12, `CashLimitGuardTest`, `HandoverFiguresTest`, `JournalServiceTest`, `PostingServiceTest`, `ArchitectureTest`, `PermissionCatalogueConsistencyTest`, `DatabasePrivilegesIntegrationTest`) | PASS | 51 tests, 0 failures, 0 errors | ~5m |
| Backend verify (full, `mvnw -B verify`) | PASS* | 447 tests, 0 failures; 42 errors, all JDBC connection loss (`Communications link failure`) in 8 `core` classes | ~16m |
| Re-run of those 8 classes alone | PASS | 42 tests, 0 failures, 0 errors | ~4m |
| Frontend lint / unit / build | PASS | clean; 45 passed; built (run on `170050a`, no FE change since) | — |
| Playwright E2E (full) | PASS | 128 passed, 0 failed, incl. T-37 and T-33 (run on `170050a`) | 1232s |

\* The same 8 `core` classes lose the Testcontainers MySQL connection in every full run (seen on `16d4cdd`, `170050a`,
`f789322`) and pass alone: an environment / test-order issue, not T-37 (KNOWN_GAPS candidate).

## 2026-12-21 — Owner review (`/review 75`), fixes in the session, V21 on top of T-33 V19 + T-38 V20

Fixed in this pass (SMALL items from the reviewer agent; no LARGE items):
1. `CashHandoverService.confirm`: confirm scope `OWN` → 403 (spec rule 9 is ALL / BRANCH only); `CashHandoverQueryService.today` `canConfirm` true only for ALL or BRANCH-with-branch.
2. `closeMigratedCash`: an agent with cash in hand but no receipt to take the branch from is skipped and counted (`CutoverResult.skippedNoReceipt`) instead of aborting the whole cut-over; the per-agent negative-balance warning removed (counts-only log, spec section 8).
3. New I22 `reversalAfterHandoverLowersCashInHand` (spec section 11, after T-38): CASH receipt → CONFIRMED → T-38 reversal approved → cash in hand −1 000.00, trial balance balanced; next day Today shows expected −1 000.00 and confirm → 409 `NOTHING_TO_HAND_OVER`.
4. I8–I11 adds OWN-scope confirm → 403; I16 adds the no-receipt skip (`skippedNoReceipt = 1`). Test cleanup deletes `receipt_reversal_request`, reversing receipts and reversal entries first.
5. `client.test.ts`: `properties` keeps non-standard problem fields (`held`, `limit`, `amount`); absent when none.
6. Stale references: `CashHandoverPermissions` "seeded in V21"; `checklist.md` migration path `V21__T-37_cash_handover.sql`.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`mvnw -B verify`, Testcontainers MySQL 8.4, V1–V21) | PASS | 470 tests, 0 failures, 0 errors, 0 skipped | 895s |
| Frontend lint | PASS | 0 errors | 7s |
| Frontend unit | PASS | 46 passed | 13s |
| Frontend build | PASS | Vite production bundle built | 23s |
| Playwright E2E | PASS | 134 passed, 0 failed (incl. T-37 P1–P8) | 714s |

Logs: `.claude/results/2026-12-21T09-59-46-918Z/`. Accepted as is: Playwright P1/P7 use mocked APIs (repo convention); the Today list's per-load journal aggregation goes to KNOWN_GAPS at docs-sync.
