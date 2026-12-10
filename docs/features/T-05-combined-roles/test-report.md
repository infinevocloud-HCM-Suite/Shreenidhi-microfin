# T-05 — Test Report

## 2026-12-10 (owner review run, after merge of `develop` (T-04) and review fixes)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify (`./mvnw -B verify`) | PASS | 212 tests, 0 failed, 0 errors, 0 skipped (`U1`–`U5`, `DefaultWorkspaceIntegrationTest` `I1`, `I3`–`I11` incl. `refresh_token.workspace`, `EndpointSecurityTest` + `RequestIdentityRulesTest` for `I14`; run with `JAVA_TOOL_OPTIONS="-Dspring.test.context.cache.maxSize=2"`) | 465s |
| Backend `I2`, `I12`, `I13` (`RoleGrantConsistencyIntegrationTest`, `RoleRulesIntegrationTest`, `UserAccessRulesIntegrationTest`) | PASS | 3 tests, 0 failed. Run separately after the rename from `*IT` (surefire never ran the `*IT` names); they are part of `verify` from now on | 36s |
| Frontend lint (`eslint .`) | PASS | clean | 4s |
| Frontend unit (`vitest run`) | PASS | 21 passed | 7s |
| Frontend build (`tsc -b && vite build`) | PASS | built | 11s |
| Playwright e2e (`playwright test`) | PASS | 47 passed, 0 failed (`T-05-combined-roles.spec.ts` `P1`–`P6` included) | 184s |

Logs: `.claude/results/2026-12-10T05-36-12-657Z`

## Fix loop 1 — 2026-12-10 (owner review)

Run before fixes (branch at `459180b`): backend 201 tests, 1 failed, 3 errors; frontend and Playwright green.

| Failure | Cause | Change |
|---|---|---|
| `DefaultWorkspaceIntegrationTest` ×2: "no auditor: write outside a request or a job" | Test wrong: fixture writes through the JPA repository after a login call; `LoginService` clears the thread-local `JobActor` | Fixture writes go through JDBC (`setDefaultWorkspaceByJdbc`) |
| `EndpointSecurityTest`: `PUT /api/auth/default-workspace` answered 403 for a synthetic user | Code wrong: missing user row was `ForbiddenException` | `NotFoundException` (404) as in `ProfileService.me`; inactive user still 403 |
| `MicrofinApplicationTests`: communications link failure | Environment (container dropped after a 55-minute run) | none; passes on rerun |
| `RoleGrantConsistencyIT`, `RoleRulesIT`, `UserAccessRulesIT` never ran | Test wrong: surefire includes `*Test`, not `*IT`; no failsafe in the pom | Renamed to `*IntegrationTest` |

Also in this loop: merge of `origin/develop` (T-04), migration renumbered `V7` → `V8`, `SessionService` carries the T-04 session context and the T-05 default/roles together, `I3` asserts `refresh_token.workspace`, Playwright `P4` asserts after the snackbar, `SelectWorkspacePage` writes the default only when the checkbox changed (rule 10).
