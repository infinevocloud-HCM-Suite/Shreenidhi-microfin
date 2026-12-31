# Test Report — T-43: Group application, documents, tele-verification with attempts

| Check | Scope | Result | Notes |
| --- | --- | --- | --- |
| Harness check | `node .claude/scripts/check-harness.js` | PASS | 0 findings |
| Backend unit | `GroupApplicationServiceTest`, `GroupDocumentServiceTest`, `GroupTeleVerificationServiceTest`, `GroupStageSubjectPortTest`, `CentreServiceTest` (U1–U5) | PASS | Exit code 0 |
| Backend integration | `GroupApplicationIntegrationTest` (I1–I8) | PASS | Testcontainers MySQL 8.4.13, Flyway V1–V40 |
| Frontend lint | `npm run lint` | PASS | 0 errors |
| Frontend unit | `npm run test` (vitest) | PASS | 21 files, 60/60 passed (includes `i18n.test.ts` FE-U1/FE-U2 parity) |
| Frontend build | `npm run build` | PASS | `VITE_API_BASE_URL=/api` |
| Playwright E2E | `npx playwright test e2e/T-43-group-application.spec.ts` (P1–P4) | PASS | 1/1 passed (22.3s) |
