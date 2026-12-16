# T-36 Test Report

## 2026-12-16

| Suite | Result | Details |
|---|---|---|
| Harness (`node .claude/scripts/check-harness.js`) | PASS | 0 findings |
| Backend unit (`AgentAssignmentServiceTest`, U1–U14) | PASS | Exit code 0 (JDK 21) |
| Backend integration (`AgentAssignmentIntegrationTest`, I1–I19) | PASS | 10/10 test methods passed against MySQL 8.4 Testcontainers (JDK 21) |
| Frontend lint (`npm run lint`) | PASS | 0 errors, 0 warnings |
| Frontend build (`npm run build`, `VITE_API_BASE_URL=http://localhost:8080`) | PASS | `tsc -b && vite build` succeeded |
| Playwright (`T-36-agent-allocation.spec.ts`, P1–P10) | PASS | 3/3 test blocks passed (`ok 1`, `ok 2`, `ok 3`) |
| Full backend `./mvnw -q verify` | CANCELLED | Timed out/cancelled while running all 28 Testcontainers suites sequentially (~1 min/container); CI will run full `verify` on the PR |
