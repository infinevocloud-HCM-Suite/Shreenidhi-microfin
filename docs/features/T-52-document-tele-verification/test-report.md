# T-52 Test Report

## Summary

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify | PASS | 584 tests, 0 failed, 0 errors, 0 skipped | 1749s |

Logs: `.claude\results\2026-12-23T15-19-43-762Z`
Harness check (`node .claude/scripts/check-harness.js --base origin/develop`): `HARNESS CHECK PASS (0 findings)`.

## Fix loop 1 — 2026-12-23

- **Failure 1 (`LoanProductsAndSettingsIntegrationTest.flywayV5SeedsAllTablesAndPermissionsCorrectly`)**:
  - Cause: Asserted exact `sn_core.app_setting` key list without `pipeline.tele_max_attempts` added by `V27`.
  - Change: Added `"pipeline.tele_max_attempts"` in alphabetical order to the expected list.
  - Result: Pass (`52/52` in `LoanProductsAndSettingsIntegrationTest`).
- **Failure 2 (`StageEngineIntegrationTest.sendBackAndCompleteRejectBadTargetsAndLongRemarks` & `sendBackAndRejectEndpointsEnforceRulesAndValidation`)**:
  - Cause: Both tests called generic `/api/pipeline/applications/{id}/send-back` or `/reject` at `DOCUMENTS` / `TELE_VERIFICATION`, which T-52 rule 11 now disables (`400 USE_STAGE_ENDPOINT`).
  - Change: Switched those generic-endpoint tests to `FEE` (an allowed stage), while `DocumentTeleVerificationIntegrationTest` (`I17`) and `BusinessApplicationIntegrationTest` (`I18a`) test the `USE_STAGE_ENDPOINT` refusal at `DOCUMENTS` and `TELE_VERIFICATION`.
  - Result: Pass (`11/11` in `StageEngineIntegrationTest`).

## Deliberate differences from spec

1. **Flyway migration version (`V27` instead of `V26`):** `T-54` (`V26__T-54_remaining_target_tables.sql`) was already merged on `origin/develop`, so T-52's setting-only migration uses `V27__T-52_pipeline_tele_max_attempts.sql`.
2. **Frontend / Playwright:** N/A per spec §9 (forms and Playwright tests belong to `T-19`).
