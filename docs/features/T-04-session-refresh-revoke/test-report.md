# T-04 — Test Report

## 2026-12-09 (Final verified run after reviewer fixes on `c25a687`)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`./mvnw -B verify`) | PASS | 196 tests, 0 failed, 0 errors, 0 skipped (`U1`–`U6`, ArchUnit, `PermissionCatalogueConsistencyTest`, `EndpointSecurityTest`, `TestcontainersConfiguration` MySQL 8.4 `I1`–`I27` incl. review assertions `I11`, `I13`, `I19`, `I21`, `I25`, `I27`; run with `JAVA_TOOL_OPTIONS="-Dspring.test.context.cache.maxSize=2"`) | 358s |
| Frontend lint (`eslint .`) | PASS | clean | 5s |
| Frontend unit (`vitest run`) | PASS | Tests 21 passed (21) | 9s |
| Frontend build (`tsc -b && vite build`) | PASS | built in 5.75s | 17s |
| Playwright e2e (`playwright test`) | PASS | 41 passed, 0 failed (`12` `T-00` + `10` `T-01` + `10` `T-32` + `9` merged `T-04` specs covering `P1`–`P10`) | 55s |

Logs: `.claude/results/2026-12-09T14-50-17-804Z`
