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

## Fix loop 2 (self-review findings) — 2026-12-29
- **Fixes:**
  1. Fixed real backend mismatch in `frontend/src/features/business/pipeline/types.ts` and `FeeStageForm.tsx`: changed `ProcessingFeeStatus` from `'UNPAID'` to `'DUE'` to match `ProcessingFeeStatus.java` (`DUE`/`PAID`/`WAIVED`). Without this, `FeeStageForm` would never be actionable against the real backend.
  2. Added editable `amountPaid` input (defaulting to `fee.totalDue`) in `FeeStageForm.tsx` when `loan.override_terms` is held so overridden `feePercent` submissions don't send the stale un-overridden total.
  3. Updated `ApplicationDetailDrawer.tsx` generic Send Back / Reject handlers to trigger `setConflict(true)` on `409` responses.
  4. Aligned `spec.md` §2.7 (`addressVerified`, `activityVerified`, `existenceVerified` matching `ShopVerificationRequest.java`) and cleaned up stale `kind = 'API'` wording in §14 / §15; refreshed `checklist.md`.
  5. Strengthened `frontend/e2e/T-19-loan-pipeline.spec.ts`: P1 uploads guarantor file, P2 opens `DocumentPreviewDialog` and verifies stage history updates + mocks `fee`/`PAYMENT_MODE` for the actionable `DUE` state, P3 transitions fee mock `DUE → PAID` and verifies `PAID` on disbursement plus shop photo upload, 3 flag checks, proof upload, and agent selection, P4 uses `DUE`.
- **Targeted checks run:**
  - `node .claude/scripts/check-harness.js`: PASS (0 findings)
  - `npm run lint`: PASS
  - `VITE_API_BASE_URL=/api npm run build`: PASS (`built in 13.88s`)
  - `npx playwright test e2e/T-19-loan-pipeline.spec.ts`: PASS (5 passed, 0 failed)
- **Note:** No backend code changed after Fix loop 1 (666 backend tests passed). Full `run-tests.js` was not re-run in this targeted fix pass.
