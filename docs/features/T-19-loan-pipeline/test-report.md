# T-19 — Test Report

## Final test run (`node .claude/scripts/run-tests.js`) — 2026-12-29

| Suite | Result | Detail | Time |
| --- | --- | --- | --- |
| Backend verify | PASS | 666 tests, 0 failed, 0 errors, 0 skipped | 2044s |
| Frontend lint | PASS | clean | 8s |
| Frontend unit | PASS | Tests 50 passed (50) | 16s |
| Frontend build | PASS | built in 5.61s | 24s |
| Playwright e2e | PASS | 183 passed, 0 failed | 424s |

Logs: `.claude\results\2026-12-29T10-05-40-018Z`
Harness check: `HARNESS CHECK PASS (0 findings).`

## Deliberate differences from spec
None (the spec itself was updated in Fix loop 1 so `pipeline.application.view` is promoted to `SCREEN` and `loan-pipeline` has `phone_bar_allowed = 0`, matching `MenuSeedIntegrationTest` and `MenuIntegrationTest`).

## Fix loop 1 — 2026-12-29
- **Failures:**
  1. `MenuSeedIntegrationTest` failed: `loan-pipeline` menu item requires `pipeline.application.view` to be `SCREEN` or `MENU`, not `API`.
  2. `MenuIntegrationTest.managesRolePhoneBarValidatesAuditsAndProtectsEndpoints` failed: `$.options.length()` expected `4` (`home`, `collection-screen`, `record-receipt`, `cash-handover`), got `5` because `loan-pipeline` had `phone_bar_allowed = 1`.
  3. `fe-build` failed on `e2e/T-19-loan-pipeline.spec.ts(136,29)` (`TS2783`: duplicate `accessToken` property).
- **Changes:**
  - Updated `V31__T-19_loan_pipeline_screen.sql` and `PipelinePermissions.java` to promote `pipeline.application.view` to `SCREEN`, and set `phone_bar_allowed = 0` on `loan-pipeline` (matching `customers`, `loan-accounts`, `members`).
  - Updated `PipelineMenuIntegrationTest.java` and `spec.md` to match `phone_bar_allowed = 0`.
  - Removed duplicate `accessToken` in `e2e/T-19-loan-pipeline.spec.ts`.
- **Result:** All 666 backend tests, 50 frontend unit tests, lint, build, and 183 Playwright E2E tests passed.
