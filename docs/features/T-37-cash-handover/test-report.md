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
