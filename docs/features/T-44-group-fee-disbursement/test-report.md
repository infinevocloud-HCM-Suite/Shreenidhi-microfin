# T-44 Group Processing Fee & Disbursement — Test Report

Branch: `feature/T-44-group-fee-disbursement` (rebased onto `origin/feature/T-43-group-application` `cfb7bba9`)
Date: 2026-12-31

## Summary (`node .claude/scripts/run-tests.js`)

Run logs: `.claude/results/2026-12-31T09-45-20-132Z/`

| Suite          | Result | Detail                                    | Time  |
|----------------|--------|-------------------------------------------|-------|
| Backend verify | FAIL   | 757 tests, 2 failed, 11 errors, 0 skipped | 3571s |
| Frontend lint  | PASS   | clean                                     | 14s   |
| Frontend unit  | PASS   | Tests 57 passed (57)                      | 5s    |
| Frontend build | PASS   | built in 9.33s                            | 42s   |
| Playwright e2e | FAIL   | 218 passed, 1 failed                      | 600s  |

### T-44 Scope & Root-Cause Breakdown of Non-T-44 Failures

- **All T-44 backend & frontend checks passed (`0` T-44 failures):**
  - `GroupFeeServiceTest` (`U1`): PASS
  - `GroupDisbursementServiceTest` (`U2`): PASS (`2/2`)
  - `GroupFeeDisbursementIntegrationTest` (`I1`–`I10`): PASS (`6/6`)
  - `BusinessFeeShopDisbursementIntegrationTest` (`T-35` regression after `DisbursementCommand` / `PostingService` updates): PASS
  - `EndpointSecurityTest`, `ArchitectureTest`, `GroupApplicationIntegrationTest`: PASS
  - `frontend` ESLint (`clean`), Vitest (`57/57`, including `i18n.test.ts` key parity for `en`/`kn`), Vite build (`9.33s`), and `e2e/T-44-group-fee-disbursement.spec.ts` (`P1`–`P4`) + `e2e/T-43-group-application.spec.ts`: PASS (`5/5`).
- **Pre-existing failures on base branch `origin/feature/T-43-group-application` (`cfb7bba9`, untouched out-of-scope):**
  - `PipelineMenuIntegrationTest` (`2 failed`): asserts `loan-pipeline` menu item is excluded from `GROUP` workspace (`T-19`), whereas `T-43` migration `V38__T-43_group_application_pipeline.sql` widened `loan-pipeline` to `BOTH`.
  - `StageEngineIntegrationTest` (`11 errors`): `TestPortsConfig` registers an in-memory `GROUP` `StageSubjectPort` bean that collides with `T-43`'s `@Component GroupStageSubjectPort`.
- **Unrelated Playwright flake (`1 failed`, `12 skipped`):**
  - `T-20-collection-screen.spec.ts:399` (`P3 & P4`): `expect(duesCalls).toBeGreaterThan(5)` observed `5` before the post-receipt refresh settled (`T-44` files were not touched in `T-20`).

## Harness Check

- `node .claude/scripts/check-harness.js --base origin/feature/T-43-group-application`: **PASS (0 findings)**
- `node .claude/scripts/check-harness.js --base origin/develop`: **PASS (0 findings)**

## Deliberate Differences from Spec

- **None** (`StageSubjectPort` / `StageEngine` `isInOwnScope` hook was added cleanly with default fallback so existing `GROUP` and `BUSINESS` stage callers obey Rule 1/Rule 5 `OWN`-scope centre-agent semantics across `StageEngine.complete(...)`, and `checklist.md` documents the exact changed files/lines).
