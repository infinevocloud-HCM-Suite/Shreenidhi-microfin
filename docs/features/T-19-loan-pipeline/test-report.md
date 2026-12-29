# T-19 — Test Report

## Fix loop 1 — 2026-12-29
- **Failures:**
  1. `MenuSeedIntegrationTest` failed: `loan-pipeline` menu item requires `pipeline.application.view` to be `SCREEN` or `MENU`, not `API`.
  2. `MenuIntegrationTest.managesRolePhoneBarValidatesAuditsAndProtectsEndpoints` failed: `$.options.length()` expected `4` (`home`, `collection-screen`, `record-receipt`, `cash-handover`), got `5` because `loan-pipeline` had `phone_bar_allowed = 1`.
  3. `fe-build` failed on `e2e/T-19-loan-pipeline.spec.ts(136,29)` (`TS2783`: duplicate `accessToken` property).
- **Changes:**
  - Updated `V31__T-19_loan_pipeline_screen.sql` and `PipelinePermissions.java` to promote `pipeline.application.view` to `SCREEN`, and set `phone_bar_allowed = 0` on `loan-pipeline` (matching `customers`, `loan-accounts`, `members`).
  - Updated `PipelineMenuIntegrationTest.java` and `spec.md` to match `phone_bar_allowed = 0`.
  - Removed duplicate `accessToken` in `e2e/T-19-loan-pipeline.spec.ts`.
