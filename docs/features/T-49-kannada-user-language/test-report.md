# T-49 Test Report

## Summary

| Suite | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/develop`) | PASS | 0 findings |
| Backend unit tests (`LanguagePreferenceServiceTest`, `AccountPermissionsTest`, `ImplicitGrantsTest`) | PASS | 5/5 passed |
| Backend integration tests (`LanguagePreferenceIntegrationTest`, `EndpointSecurityTest`) | NOT RUN | Docker Desktop was not running in this environment (`Could not find a valid Docker environment`) |
| Frontend lint (`npm run lint`) | PASS | 0 errors |
| Frontend unit tests (`npx vitest run`) | PASS | 18 files, 50/50 tests passed (including `FE-U1` Kannada key parity & `FE-U2` `readStoredLanguage`) |
| Frontend production build (`tsc -b && vite build`) | PASS | Built cleanly (`VITE_API_BASE_URL=http://localhost:8080`) |
| Playwright E2E (`npx playwright test e2e/T-49-kannada-user-language.spec.ts`) | PASS | 3/3 passed (`E1`, `E2`, `E3`) |

## Deliberate differences from spec

1. **Migration table names (`sn_core.permission` / `sn_core.role_permission`):** Spec §5 originally drafted `sn_core.actions` / `sn_core.role_action_mapping`; updated spec §5 and `V27__T-49_user_language.sql` to use the actual `sn_core.permission` and `sn_core.role_permission` tables.
2. **Testcontainers integration suite:** `LanguagePreferenceIntegrationTest` (`I1–I4`) and `EndpointSecurityTest` compiled cleanly and passed harness check, but require Docker Desktop running (or CI) to execute.
