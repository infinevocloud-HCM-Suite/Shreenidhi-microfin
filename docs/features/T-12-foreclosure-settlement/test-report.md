# T-12 Test Report

Branch: `feature/T-12-foreclosure-settlement`

## Verification Summary — 2026-12-18

| Suite | Command | Result | Detail |
|---|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js` | PASS | `HARNESS CHECK PASS (0 findings)` |
| Backend full verify | `.\mvnw.cmd -B clean verify` | PASS | `Tests run: 474, Failures: 0, Errors: 0, Skipped: 0` |
| Frontend lint | `npm run lint` | PASS | 0 ESLint errors |
| Frontend unit | `npm test` | PASS | 16 files, `45 passed (45)` |
| Frontend build | `VITE_API_BASE_URL="/api" npm run build` | PASS | `tsc -b && vite build` clean (`13.19s`) |
| Playwright E2E | `npx playwright test` (full) + `T-12-foreclosure.spec.ts` | PASS | Full suite: `133 passed, 0 failed`; T-12 spec (`P1–P8`): `4 passed` |

## Test Coverage Added

- **Unit (`U1–U11`):**
  - `ForeclosureCalculatorTest` (`U1–U7`): monthly worked example (`9066.67` / `1733.33` rebate), daily loan on previous due date (`elapsed = 0`), after end date (`U = 0`), 50% cap + override validation, pre-paid interest advance limit, highest-seq-down `withheld` distribution, penalties/fees + settlement invariant.
  - `DuesCalculatorTest.planSettlementClearsChargesAndWithholdsRebatePerInstalment` (`U8`).
  - `PostingRulesTest.rebateLinesDebitUnearnedCreditReceivable` (`U9`).
  - `LoanStatusListenerTest` (`U10`): `ReceiptPosted(settlement = true)` skips `applyAfterMoney`.
  - `ForeclosureServiceTest` (`U11`): self-approval guard & `"SELF-APPROVED: "` prefix.
- **Integration (`I1–I21`):**
  - `ForeclosureIntegrationTest` (`I1–I18`): all 9 endpoint `@PreAuthorize` checks (403 before 400), preview & request in both `sn_business` (OWN scope) and `sn_group`, stale `expectedSettlement` 409 with `current`, duplicate open request 409, BRANCH approval + override bounds & audit log, self-approval BRANCH vs ADMIN, withdraw/reject releasing `uk_fcl_open_loan`, settle end-to-end (B/G) including `REBATE` charge `FCL-<id>`, `FORECLOSED` status & `closed_on`, per-loan receivable/unearned trial balance net 0 & `INTEREST_INCOME` earned credit, `R = 0` settle, next-day expiry & re-approval, mid-approval normal receipt 409, `requestId` replay, post-foreclosure lockouts (receipt, write-off, penalty job), concurrent settle lock, scoped `/api/foreclosures` listing, receipt & status panel fields.
  - `DatabasePrivilegesIntegrationTest` (`I19`), `LoanProductsAndSettingsIntegrationTest` (`I20`), `PermissionCatalogueConsistencyTest` (`I21`), `CoreAndLedgerSchemaIntegrationTest` (V22 parity & table counts; renumbered from V21 at merge, T-37 took V21).
- **Playwright (`P1–P8`):** `frontend/e2e/T-12-foreclosure.spec.ts` (mocked API responses, following repo Playwright suite pattern).
- **Manual checks (`M1–M2`):** Pending owner verification against legacy group foreclosure preview and receipt print layout.

## Owner review — 2026-12-21

Review fixes on the branch (one commit, `T-12: review — …`). Docker running.

| Suite | Result | Detail |
|---|---|---|
| Backend full verify | PASS | `Tests run: 475, Failures: 0, Errors: 0` (`ForeclosureIntegrationTest` 9/9, re-run alone after the preview-scope change) |
| Frontend lint / unit / build | PASS | clean; `45 passed`; built |
| Playwright E2E | PASS | `133 passed, 0 failed` (T-12 spec 4/4) |

Added: FORECLOSE and INSERT audit assertions; full sn_group settle assertions (receipt, withheld instalments, REBATE, history, journal nets); I10 settle after re-approval; new test for `NOTHING_OWED`, `FORECLOSURE_NOT_PENDING`, approve-time `FORECLOSURE_AMOUNT_CHANGED`, `LOAN_NOT_OPEN` on approve and settle, override reason > 500; preview with request OR approve scope; stronger I2/I3/I5/I9/I13/I16, P2, P8.
