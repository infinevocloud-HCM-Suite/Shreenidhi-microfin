# T-24 — Test Report

## 2026-12-10 (Final verified run on `feature/T-24-roles-users-screens`)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`./mvnw -B verify -DargLine=-Dspring.test.context.cache.maxSize=4`) | PASS | 227 tests, 0 failed, 0 errors, 0 skipped (unit `GrantDiffTest`, `RoleGrantGuardTest`, `RoleGrantChecksTest`, `UserAdminRulesTest`, `UsernameNormaliseTest`; ArchUnit + `PermissionCatalogueConsistencyTest` + `EndpointSecurityTest`; Testcontainers MySQL 8.4 `RoleAdminIntegrationTest` + `UserAdminIntegrationTest` + existing suites) | ~263s |
| Frontend lint (`eslint .`) | PASS | 0 errors | <5s |
| Frontend unit (`vitest run`) | PASS | 7 test files, 26 tests passed (`permissionTree.test.ts`, `menu.test.ts`, existing unit tests) | <5s |
| Frontend build (`tsc -b && vite build`) | PASS | built cleanly (`VITE_API_BASE_URL=http://localhost:8080/api`) | <10s |
| Playwright e2e (`playwright test`) | PASS | 50 passed, 0 failed (`T-24-roles-users.spec.ts` `P1`–`P14` + `T-00`, `T-01`, `T-04`, `T-05`, `T-32` specs) | ~65s |
