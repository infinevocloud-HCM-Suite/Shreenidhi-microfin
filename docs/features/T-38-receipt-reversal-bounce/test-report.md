# T-38 Test Report

Branch: `feature/T-38-receipt-reversal-bounce`
Date: 2026-12-18
Logs: `.claude\results\2026-12-18T07-58-20-518Z`

## Full Suite Results (`node .claude/scripts/run-tests.js`)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify | PASS | 452 tests, 0 failed, 0 errors, 0 skipped | 1294s |
| Frontend lint | PASS | clean | 9s |
| Frontend unit | PASS | Tests 45 passed (45) | 6s |
| Frontend build | PASS | built in 6.55s | 19s |
| Playwright e2e | PASS | 129 passed, 0 failed | 413s |

## Harness Check (`node .claude/scripts/check-harness.js --base origin/develop`)

- `HARNESS CHECK PASS (0 findings).`

## Fix Loop 1 — 2026-12-17

- **Cause 1**: `ReferenceResolver` threw `PostingException` (400) instead of `ConflictException` (409) for `REFERENCE_ALREADY_USED`.
  - **Change**: Updated `ReferenceResolver` to throw `ConflictException("REFERENCE_ALREADY_USED", ...)` and updated `ReferenceResolverTest`.
- **Cause 2**: `@Valid` on `ReversalController` `@RequestBody` parameters ran before `@PreAuthorize`, causing `EndpointSecurityTest` to receive 400 instead of 403.
  - **Change**: Replaced `@Valid` with explicit `Validator` call inside controller methods after `@PreAuthorize`.
- **Cause 3**: Existing V5/V16 seed assertions in `CoreAndLedgerSchemaIntegrationTest` and `LoanProductsAndSettingsIntegrationTest` did not yet include V19's `receipt_reversal_request` tables and 3 `receipt.*` settings.
  - **Change**: Updated table count and `app_setting` key list assertions to include V19 seeds.
- **Result**: All 422 backend tests, 45 frontend unit tests, and 125 Playwright E2E tests passed.

## Deliberate Differences from Spec

- `ReceiptQueryService.receiptByNumber(LoanType, String, CurrentUser)`: named `receiptByNumber` instead of `byNumber` because `ReceiptQueryService.byNumber(LoanType, String loanNumber, CurrentUser)` already exists with the same parameter erasure (`LoanLookup` vs `ReceiptResponse`).

## Owner review fixes — 2026-12-18

Migration is **V20** (T-33 took V19, PR #68); the "V19" lines in Fix Loop 1 above refer to the number at that time.

- `ReversalPostingService.replay` re-checks rule 4 under the loan lock (`RECEIPT_IS_REVERSAL`, `RECEIPT_ALREADY_REVERSED`), so a replay never posts a second mirror; unit test `replayRefusesAReversedReceiptOrAReversingReceipt`.
- I12: the cancel half now asserts no new receipt, allocation, journal or charge rows and one `UPDATE` audit row, as the reject half does.
- I17: the 3 permissions are checked by kind, parent and `scope_applies`, not only counted; test renamed `groupLoanBounceAndV20SeedsAndGrants`.
- Spec §6 lists the added `ReceiptResponse` fields (`reversedByReceiptDate`, `reversedByReason`, `reversedByUserId`, `reversedByUserName`, `reversal.bounceWindowEndsOn`) and `receiptByNumber`.
- `KNOWN_GAPS.md` #38: per-row ownership query on the reversals list for OWN approvers.
