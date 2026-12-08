# T-32 — Test Report

## 2026-12-08

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`./mvnw -B verify`) | PASS | 101 tests, 0 failed, 0 errors, 0 skipped (unit + ArchUnit + Testcontainers MySQL 8.4 `I1`–`I16`) | 179s |
| Frontend lint (`eslint .`) | PASS | clean | 8s |
| Frontend unit (`vitest run`) | PASS | 18 passed (18) | 12s |
| Frontend build (`tsc -b && vite build`) | PASS | built in 7.21s | 26s |
| Playwright e2e (`playwright test`) | PASS | 21 passed, 0 failed (`12` `T-00` + `9` `T-32` `P1`–`P9`) | 32s |

Logs: `.claude/results/2026-12-08T10-01-38-561Z`
