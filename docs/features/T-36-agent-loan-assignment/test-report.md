# T-36 Test Report

## 2026-12-16 (Review Fixes)

| Suite | Result | Details |
|---|---|---|
| Harness (`node .claude/scripts/check-harness.js`) | PASS | 0 findings |
| Backend unit (`AgentAssignmentServiceTest`, U1–U14 + closed-loan/4-case eligibility) | PASS | Exit code 0 (JDK 21) |
| Backend integration (`AgentAssignmentIntegrationTest`, I1–I19 + rule 16 DB + audit_log) | PASS | 10/10 test methods passed against MySQL 8.4 Testcontainers (JDK 21) |
| Frontend lint (`npm run lint`) | PASS | 0 errors, 0 warnings |
| Frontend build (`npm run build`, `VITE_API_BASE_URL=http://localhost:8080`) | PASS | `tsc -b && vite build` succeeded |
| Playwright (`T-36-agent-allocation.spec.ts`, P1–P10) | PASS | 3/3 test blocks passed (`ok 1`, `ok 2`, `ok 3`) |

## 2026-12-16 (Owner review, small fixes)

Full `mvnw verify` on a clean build found 4 failures the developer had not seen (full verify was cancelled earlier):
`CoreAndLedgerSchemaIntegrationTest` (sn_business table count and business/group parity now skip `agent_loan_assignment`),
`PermissionCatalogueConsistencyTest` and `GrantResolverIntegrationTest` (ADMIN deliberately does not hold
`agent_assignment.hold`, spec section 5), `EndpointSecurityTest` (`POST /assign` answered 400 before 403: `@NotNull` on the
request records replaced by service checks).

| Suite | Result | Details |
|---|---|---|
| Backend, affected classes (`AgentAssignmentIntegrationTest` 12, `AgentAssignmentServiceTest` 15, schema, grants, catalogue, endpoint security, architecture) | PASS | 64 tests, 0 failures |
| Playwright `T-36-agent-allocation.spec.ts` (P1-P10) | PASS | 3 tests; state-based mocks, menu navigation, rows asserted after each action |
| Playwright full suite (before these fixes) | PASS except T-00 P11 | 88 passed; P11 failed under load and passes alone |

Changes: worker re-reads the assignment with a locking read after the loan lock (`lockById`); audit asserted for assign,
move, remove, end-cover; view-only and OWN-scope manage give 403; I2/I3 assert the exact error; `suggestAgent` ordering
against real data.
