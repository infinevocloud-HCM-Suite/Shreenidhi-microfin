# T-43 Group Application — Test Report

## 2026-12-31 (after review fixes)

| Suite | Command | Result | Details |
|---|---|---|---|
| Harness check | `node .claude/scripts/check-harness.js` | PASS | 0 findings |
| Backend unit | `.\mvnw.cmd -q test -o "-Dtest=GroupApplicationServiceTest,GroupDocumentServiceTest,GroupTeleVerificationServiceTest"` | PASS | 9/9 passed (U1–U3) |
| Backend integration (Testcontainers) | `.\mvnw.cmd -q test -o "-Dtest=GroupApplicationIntegrationTest"` | NOT RUN (local Docker off) | Compiled; Docker daemon stopped after machine restart (previous run on 2026-12-30 passed I1–I5 before review expansion; CI runs `mvnw verify`) |
| Frontend lint | `npm run lint` | PASS | 0 errors, 0 warnings |
| Frontend unit (`vitest`) | `npm run test` | PASS | 20 files, 57/57 passed |
| Frontend build | `npm run build` | PASS | `tsc -b && vite build` clean |
| Playwright E2E | `npx playwright test e2e/T-43-group-application.spec.ts` | PASS | 1/1 passed (P1–P3: APPLY draft, Document verification tab + file-open popup, Tele-verification tab + attempt + COMPLETE → FEE) |
