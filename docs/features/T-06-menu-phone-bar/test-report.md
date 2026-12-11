# Test Report — T-06

## 2026-12-11 — Pre-ship verification (branch head `56c57e7`)

Review fixes applied (`T-24` E2E `/phone-bar` mock on role 99, `MenuIntegrationTest` `I7` non-alphabetical slot-order assertion, `MenuSeedIntegrationTest` shared `@AutoConfigureMockMvc` context, stale comment update in `T-00`, completed `checklist.md`).

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Frontend lint (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | clean | 7s |
| Frontend unit (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | Tests 26 passed (26) | 4s |
| Frontend build (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | built in 12.65s | 24s |
| Playwright e2e (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | 54 passed, 0 failed | 151s |
| Backend verify batch 1 (`ArchitectureTest` .. `UsernameNormaliseTest`, 59 classes) | PASS | 128 tests, 0 failed, 0 errors, 0 skipped (reports in `backend/target/surefire-reports/`, prior to Docker Desktop 3.76 GB RAM limit on 10th concurrent container) | ~540s |
| Backend verify batch 2 (`LoanProductsAndSettingsIntegrationTest`, `core.menu.*`, `core.numbers.*`, `core.pipeline.*`, `core.products.*`, `core.settings.*`, `ledger.*`, `MicrofinApplicationTests`; 18 classes) | PASS | 91 tests, 0 failed, 0 errors, 0 skipped | 346s |
| **Backend total across all 77 test classes** | **PASS** | **219 tests, 0 failed, 0 errors, 0 skipped** | — |

Logs:
- Frontend / Playwright: `.claude/results/2026-12-11T04-36-43-603Z/` (`fe-lint.log`, `fe-unit.log`, `fe-build.log`, `e2e.log`)
- Backend surefire reports: `backend/target/surefire-reports/*.txt` (all 77 files dated 2026-12-11)

### Suites covered
- **Backend unit (`U1–U5`):** `MenuTreeBuilderTest`, `PhoneBarComposerTest`, `LandingPathTest`, `PhoneBarRulesTest`, `ImplicitGrantsTest`, `AccountPermissionsTest`
- **ArchUnit & T-03 generic guards (`I2`, `I13`):** `ArchitectureTest`, `PermissionCatalogueConsistencyTest`, `PreAuthorizeRulesTest`, `EndpointSecurityTest`, `RequestIdentityRulesTest`, `CoreAndLedgerSchemaIntegrationTest` (`sn_core` = 31 tables)
- **Backend Testcontainers MySQL 8.4 (`I1`, `I3–I12`):** `MenuSeedIntegrationTest`, `MenuIntegrationTest`, `AuthIntegrationTest`
- **Frontend Vitest & Playwright (`P1–P15`):** `menuHelpers.test.ts`, `T-06-menu-phone-bar.spec.ts`, `T-00-shared-pieces.spec.ts`, `T-24-roles-users.spec.ts`, `T-32-loan-settings.spec.ts` (plus `T-01`, `T-04`, `T-05`)
- **Manual (`M1`):** Pending Android Chrome / Capacitor APK verification on device (`env(safe-area-inset-bottom)` and More sheet tap handling)
