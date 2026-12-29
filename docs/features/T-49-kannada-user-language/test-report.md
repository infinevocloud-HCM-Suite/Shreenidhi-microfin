# T-49 Test Report

## Summary

| Suite | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/develop`) | PASS | 0 findings |
| Backend unit & Testcontainers integration (`LanguagePreferenceServiceTest`, `AccountPermissionsTest`, `ImplicitGrantsTest`, `LanguagePreferenceIntegrationTest`, `EndpointSecurityTest`, `DefaultWorkspaceIntegrationTest`) | PASS | 16/16 passed against MySQL 8.4 (Docker) |
| Frontend lint (`npm run lint`) | PASS | 0 errors |
| Frontend unit tests (`npx vitest run`) | PASS | 18 files, 50/50 tests passed (including `FE-U1` Kannada key parity & `FE-U2` `readStoredLanguage`) |
| Frontend production build (`tsc -b && vite build`) | PASS | Built cleanly (`VITE_API_BASE_URL=http://localhost:8080`) |
| Playwright E2E (`npx playwright test e2e/T-49-kannada-user-language.spec.ts`) | PASS | 3/3 passed (`E1`, `E2`, `E3`) |

## Deliberate differences from spec

0. **Review 2026-12-29:** migration renumbered `V27` → `V31` (V27 taken by T-52, V29 by T-26, V30 by T-41 on develop); `SupportedLanguage` recorded in spec §4 as living in `common`; spec §12 rollback corrected to `permission` / `role_permission`; E4 (revert on failed PUT, 375px overflow) and `kn/app.json` landing keys (from T-57) added. Results below re-run on the merged branch — see bottom.

1. **Migration table names (`sn_core.permission` / `sn_core.role_permission`):** Spec §5 originally drafted `sn_core.actions` / `sn_core.role_action_mapping`; updated spec §5 and `V31__T-49_user_language.sql` to use the actual `sn_core.permission` and `sn_core.role_permission` tables.
