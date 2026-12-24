# T-35 Test Report

## Summary
- **Harness check** (`node .claude/scripts/check-harness.js --base origin/develop`): **PASS (0 findings)**
- **T-35 targeted unit & integration tests** (`ProcessingFeeCalculatorTest`, `PostingRulesFeeTest`, `BusinessFeeShopDisbursementIntegrationTest`): **PASS (exit 0)**
- **Full backend suite** (`./mvnw -q verify` with Docker Desktop): **PASS (exit 0)** — all unit, architecture (`ArchitectureTest`), security (`EndpointSecurityTest`), and integration tests passed.
- **Frontend / Playwright:** N/A (UI stage forms belong to `T-19`).

## Deliberate differences from spec
None (spec §2 rules 1, 3, 5, 7, 8 and §5 were updated to align with `StageEngine` status `APPROVED`, `INVALID_STAGE` / `STALE_VERSION` error codes, hard `product.backdateLimitDays` limit, and `loan.override_terms` seed in `V27`).
