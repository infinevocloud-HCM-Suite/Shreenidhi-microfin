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
