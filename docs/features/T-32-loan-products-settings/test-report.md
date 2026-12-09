# T-32 — Test Report

## 2026-12-09 (Owner review: LARGE 1–3 and SMALL 1–10 fixed in the session)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify (`./mvnw -B verify`) | PASS | 167 tests, 0 failed, 0 errors, 0 skipped (adds I16 wrong-action variant, I17 ranges/documents version bump, I18 PER_DAY_SLAB round trip, I19 holiday delete + year bound; exact `sn_core` table count 29) | 482s |
| Frontend lint (`eslint .`) | PASS | clean | 3s |
| Frontend unit (`vitest run`) | PASS | 18 passed (18) | 4s |
| Frontend build (`tsc -b && vite build`) | PASS | built in 8.13s | 17s |
| Playwright e2e (`playwright test`) | PASS | 22 passed, 0 failed (`12` `T-00` + `10` `T-32` `P1`–`P10`) | 85s |

Logs: `.claude/results/2026-12-09T06-59-44-817Z`

## 2026-12-08 (Post-develop merge, V5 + review fixes L1–L4, S1–S7)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`./mvnw -B verify`) | PASS | 144 tests, 0 failed, 0 errors, 0 skipped (unit + ArchUnit + `PermissionCatalogueConsistencyTest` + `EndpointSecurityTest` + Testcontainers MySQL 8.4 `I1`–`I16`) | 305s |
| Frontend lint (`eslint .`) | PASS | clean | 5s |
| Frontend unit (`vitest run`) | PASS | 18 passed (18) | 13s |
| Frontend build (`tsc -b && vite build`) | PASS | built in 5.82s | 18s |
| Playwright e2e (`playwright test`) | PASS | 21 passed, 0 failed (`12` `T-00` + `9` `T-32` `P1`–`P9`) | 36s |

Logs: `.claude/results/2026-12-08T14-51-16-272Z`
