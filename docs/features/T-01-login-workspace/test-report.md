# Test Report — T-01

## 2026-12-08 — Developer build (branch head `a13f0fe`)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/main`) | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 105 tests, 0 failed, 0 errors, 0 skipped | 271s |
| Frontend lint (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | clean | 8s |
| Frontend unit (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | Tests 17 passed (17) | 5s |
| Frontend build (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | built in 10.14s | 23s |
| Playwright e2e (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | 22 passed, 0 failed | 53s |

Logs:
- Backend: `.claude/results/2026-12-08T11-57-42-504Z/be.log`
- Frontend / Playwright: `.claude/results/2026-12-08T11-41-26-909Z/` (`fe-lint.log`, `fe-unit.log`, `fe-build.log`, `e2e.log`)

### Suites covered
- **Backend unit (`U1–U7`):** `PasswordPolicyTest`, `TemporaryPasswordsTest`, `AccessTokenCodecTest`, `ImplicitGrantsTest`, `WorkspacesTest`, `AccountPermissionsTest`, `LoginServiceTest`
- **ArchUnit & T-03 generic guards (`I17`):** `ArchitectureTest` (exempts `PublicEndpoints.PATHS` only), `PermissionCatalogueConsistencyTest`, `PreAuthorizeRulesTest`, `EndpointSecurityTest`, `RequestIdentityRulesTest`
- **Backend Testcontainers MySQL 8.4 (`I1–I16`, `I18–I21`):** `AuthIntegrationTest`, `FirstAdminBootstrapIntegrationTest`
- **Frontend Vitest & Playwright (`P1–P10` + `T-00` `P1–P12`):** `authSlice.test.ts`, `T-01-login-workspace.spec.ts`, `T-00-shared-pieces.spec.ts`

## 2026-12-08 — Pre-ship final check after review fixes (branch head `c5f120f`)

Fixed all 3 reviewer warnings (`AccountPage` display name + `data-testid="account-name"`, `spec.md` §12 rollback `V5` → `V4`, and `FirstAdminBootstrapIntegrationTest` existing-username/email collision case).

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/main`) | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 106 tests, 0 failed, 0 errors, 0 skipped | 376s |
| Frontend lint (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | clean | 6s |
| Frontend unit (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | Tests 17 passed (17) | 3s |
| Frontend build (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | built in 17.67s | 39s |
| Playwright e2e (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | 22 passed, 0 failed | 42s |

Logs:
- Backend: `.claude/results/2026-12-08T12-13-38-548Z/be.log`
- Frontend / Playwright: `.claude/results/2026-12-08T12-11-58-391Z/` (`fe-lint.log`, `fe-unit.log`, `fe-build.log`, `e2e.log`)

## 2026-12-08 — Post-review fixes & T-47 V5 sync (branch head `0427003`)

Merged `origin/develop` (`e5dd3f3`, including T-47 `V4`), moved T-01 migration to `V5__T-01_login_account_permissions.sql`, fixed all 8 SMALL + 3 LARGE owner review findings (fixed lockout/password settings, locked-before-disabled precedence, independent `AccountPermissions` constants, duplicate-key narrowing in `FirstAdminBootstrap`, removed leftover workspace guessing, Playwright assertions outside `page.route(...)`, spec §6 `SessionService` note, and full `I9`/`login_audit`/`user_login` assertions).

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js --base origin/develop`) | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 126 tests, 0 failed, 0 errors, 0 skipped | 639s |
| Frontend lint (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | clean | 12s |
| Frontend unit (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | Tests 17 passed (17) | 7s |
| Frontend build (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | built in 16.33s | 32s |
| Playwright e2e (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | 22 passed, 0 failed | 63s |

Logs:
- Backend: `.claude/results/2026-12-08T14-12-50-357Z/be.log`
- Frontend / Playwright: `.claude/results/2026-12-08T14-02-58-783Z/` (`fe-lint.log`, `fe-unit.log`, `fe-build.log`, `e2e.log`)
