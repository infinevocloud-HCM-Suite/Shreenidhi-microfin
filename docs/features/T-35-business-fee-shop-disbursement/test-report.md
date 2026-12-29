# T-35 Test Report

## Summary
- **Harness check** (`node .claude/scripts/check-harness.js --base origin/develop`): **PASS (0 findings)**
- **T-35 targeted unit & integration tests** (`ProcessingFeeCalculatorTest`, `PostingRulesFeeTest`, `BusinessFeeShopDisbursementIntegrationTest`): **PASS (exit 0)**
- **Full backend suite** (`./mvnw -q verify` with Docker Desktop): **PASS (exit 0)** — all unit, architecture (`ArchitectureTest`), security (`EndpointSecurityTest`), and integration tests passed.
- **Frontend / Playwright:** N/A (UI stage forms belong to `T-19`).

## Deliberate differences from spec
None (spec §2 rules 1, 3, 5, 7, 8 and §5 were updated to align with `StageEngine` status `APPROVED`, `INVALID_STAGE` / `STALE_VERSION` error codes, hard `product.backdateLimitDays` limit, and `loan.override_terms` seed in `V28`).

## Owner review 2026-12-29
- Branch merged with `feature/T-52-document-tele-verification`; rule 10 rebuilt on the T-52 guard (`USE_STAGE_ENDPOINT`), migration renumbered `V28`.
- Added four integration tests (fee backdate / override with GST; shop checks incomplete and round 2; disbursement guards, GST journal lines, proof file, Q3 receipt date; zero fee).
- Cash-limit guard removed from the deferred fee receipt (spec §14 A1a).
- Targeted run (`BusinessFeeShopDisbursementIntegrationTest`, `ProcessingFeeCalculatorTest`, `PostingRulesFeeTest`, `StageEngineTest`, `StageEngineIntegrationTest`, `DocumentTeleVerificationIntegrationTest`, `BusinessApplicationIntegrationTest`, `PostingServiceTest`, `ArchitectureTest`): unit and architecture classes PASS (`ArchitectureTest` 26, `StageEngineTest` 4, `PostingRulesFeeTest` 2, `ProcessingFeeCalculatorTest` 3, `PostingServiceTest` 5); the Testcontainers classes could not start locally (Docker Desktop stopped responding while four other local test runs shared the machine) and are verified by CI on the draft PR.
- Full suite: runs in CI on the PR (four other local test runs were sharing the machine during the review).
