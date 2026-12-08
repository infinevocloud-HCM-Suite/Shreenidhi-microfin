# T-47 Test Report

## 2026-12-08 (Initial run)
| Suite | Result | Detail | Log |
|---|---|---|---|
| Backend verify | FAIL | 105 tests, 4 failures, 2 errors, 0 skipped (`CoreAndLedgerSchemaIntegrationTest`, `GrantResolverIntegrationTest` cleanup, `PermissionCatalogueConsistencyTest`, `EndpointSecurityTest` `@Valid` before `@PreAuthorize`, `StageEngineIntegrationTest` I9 auth & I14 conflict order) | `.claude/results/T-47-be.log` |

## Fix loop 1 — 2026-12-08
- **Cause:**
  1. `GrantResolverIntegrationTest.cleanFixtures()` deleted all permissions except `home.view` and `permission.view`, hitting `fk_stage_permission` and wiping `ADMIN` grants for `pipeline.*`.
  2. `CoreAndLedgerSchemaIntegrationTest` asserted pre-T-47 `sn_core` table count (`18`) and `null` `stage.permission_code`.
  3. `PipelineController` `@Valid` ran during MVC argument binding before `@PreAuthorize` AOP, returning 400 instead of 403 on empty `{}` bodies.
  4. `StageEngine` checked current stage's permission before `expectedStage` mismatch on concurrent `I14` calls.
  5. `StageEngineIntegrationTest` I9 needed `setAuth` re-applied after `MockMvc` cleared `SecurityContextHolder`.
- **Change:** Updated `GrantResolverIntegrationTest` cleanup to `code LIKE 'test.%'`, updated `CoreAndLedgerSchemaIntegrationTest` to expect 19 tables and `pipeline.<stage>.act` codes, validated DTOs inside `PipelineController` after `@PreAuthorize`, authorized `expectedStage` before throwing `409 ConflictException`, and re-authenticated in `I9`.
- **Result:** Re-ran `./mvnw.cmd -B verify`: **PASS (105 tests, 0 failures, 0 errors, 0 skipped)** (`.claude/results/T-47-be-fix1.log`).

## 2026-12-08 (Post-review verification)
| Suite | Result | Detail | Log |
|---|---|---|---|
| Backend verify | PASS | 105 tests, 0 failures, 0 errors, 0 skipped (added 403/I11, reverse-FK cleanup, and `ADMIN` `DataScope.ALL` assertions) | `.claude/results/T-47-be-final.log` |
| Harness check | PASS | `node .claude/scripts/check-harness.js` (0 findings) | — |
| Reviewer agent | PASS | `BLOCKING 0 · WARNINGS 0` | — |

## 2026-12-08 (Owner review fixes, branch `feature/T-47-review-fixes`)
Biren pushed T-47 straight to `develop` (`a8dcd91..5a85d48`); the owner review fixes go through a PR.
- **Fixed:** current stage's permission checked before the stale-screen 409 (rule 11 before rule 10) and the 409 no
  longer names the current stage; I14 uses two users with both stage codes; U6 reads the real seed (V2 + T-47
  migration); tests for `STAGE_NOT_EARLIER`, `STAGE_UNKNOWN` (inactive target, other loan type), stale-screen 403,
  501-character remarks; audit before-state taken from the locked row (`StageMoved.fromApplicationStatus`); I12
  checks the full stage order; migration renumbered V12 → V4; spec CHANGED notes; `database.md` grant row.

| Suite | Result | Detail | Log |
|---|---|---|---|
| Backend verify | PASS | 108 tests, 0 failures, 0 errors, 0 skipped | `.claude/results/2026-12-08T12-06-25-925Z/be.log` |
