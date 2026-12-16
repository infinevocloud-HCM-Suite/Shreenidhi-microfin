# T-36 Test Report

## 2026-12-16

| Suite | Result | Details |
|---|---|---|
| Harness (`node .claude/scripts/check-harness.js`) | PASS | 0 findings |
| Backend unit (`AgentAssignmentServiceTest`, U1–U14) | PASS | Exit code 0 (JDK 21) |
| Backend integration (`AgentAssignmentIntegrationTest`, I1–I19) | SKIP / BLOCKED | Docker not running (`DOCKER_HOST npipe:////./pipe/docker_engine is not listening`) — Testcontainers could not start MySQL |
| Frontend lint (`npm run lint`) | PASS | 0 errors, 0 warnings |
| Frontend build (`npm run build`, `VITE_API_BASE_URL=http://localhost:8080`) | PASS | `tsc -b && vite build` succeeded |
| Playwright (`T-36-agent-allocation.spec.ts`, P1–P10) | PASS | 3/3 test blocks passed (`ok 1`, `ok 2`, `ok 3`) |
