# T-42 Centres — Test Report

## 2026-12-29 (after review fixes & `origin/develop` merge)

| Suite | Command | Result | Details |
|---|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js` | PASS | 0 findings |
| Backend unit | `.\mvnw -q test "-Dtest=CentreServiceTest"` | PASS | 3/3 passed |
| Backend integration (Testcontainers) | `.\mvnw -q test "-Dtest=CentreIntegrationTest"` | PASS | 4/4 passed (Flyway V1–V33, MySQL 8.4; migration renumbered to V34 at owner review, verified by PR #132 CI 2026-12-30: full backend 686 tests, frontend lint/unit/build, Playwright) |
| Frontend lint | `npm run lint` | PASS | 0 errors, 0 warnings |
| Frontend unit (`vitest`) | `npm run test` | PASS | 20 files, 57/57 passed (incl. `i18n.test.ts` FE-U1/FE-U2 Kannada parity) |
| Frontend build | `npm run build` | PASS | `tsc -b && vite build` clean |
| Playwright E2E | `npx playwright test e2e/T-42-centres.spec.ts` | PASS | 2/2 passed (P1–P4 + unauthorized redirect) |
