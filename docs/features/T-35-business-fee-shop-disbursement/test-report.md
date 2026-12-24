# T-35 Test Report

## Summary
- **Harness check** (`node .claude/scripts/check-harness.js --base origin/develop`): **PASS (0 findings)**
- **T-35 targeted unit & integration tests** (`ProcessingFeeCalculatorTest`, `PostingRulesFeeTest`, `BusinessFeeShopDisbursementIntegrationTest`): **9 / 9 passed** (0 failures, 0 errors, 0 skipped)
- **Full backend suite** (`./mvnw verify -q`): **583 / 584 passed** on the full run; the single failure (`ReceiptControllerIntegrationTest.v12SeedsLedgerAccountsPermissionsAdminGrantsAndMenuItems`, ledger account count `12 -> 13` due to `2200 GST_PAYABLE` in `V27`) was updated and re-run to **PASS (exit 0)**.
- **Frontend / Playwright:** N/A (UI stage forms belong to `T-19`).

## Deliberate differences from spec
None.
