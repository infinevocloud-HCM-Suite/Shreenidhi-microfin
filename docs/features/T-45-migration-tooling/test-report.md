# Test Report — T-45 (Part B: business loans replay)

Part A (PR #99, 2026-12-23) was tested in the owner's review session; this report covers Part B on
`feature/T-45-part-b-loans-replay` (developer head `5d6d229`, merged through the integration PR #117 together with
T-26 and T-41 on 2026-12-29).

## What was run

Local Docker on the owner's 8 GB laptop could not hold three Testcontainers suites, so the owner merged the three
reviewed branches into `feature/T-26-T-41-T-45b-integration` and let GitHub CI run everything once
(run 52472033644 on commit `422df98`, then the docs-only merge from `develop`).

| Suite | Where | Result |
|---|---|---|
| Backend `mvn verify` (JUnit, ArchUnit, Testcontainers MySQL 8.4) | CI `backend` job | PASS, 664 tests, 0 failures, 0 errors |
| `BusinessLoanMigrationIntegrationTest` (replay, rule-9 skip + list, foreclosure from last payment, penalty replay) | part of the above | PASS |
| `tools/migration` Node tests (`node --test test/migration.test.js`) | CI `migration-tooling` job | PASS |
| Frontend lint, unit, build + Playwright | CI `frontend` job | PASS (Part B has no frontend change) |
| Container readiness under `prod` and `prod,migrate` profiles | CI `docker-image` job | PASS |
| `migrations-frozen`, `secret-scan`, `release-scripts`, `bicep` | CI | PASS |

Part B adds no Flyway file and no endpoint. `application-migration.yml` (profile `migration`) turns off the web
server, scheduling and Flyway for the replay run; `MigrateProfileIntegrationTest` and `ProdProfileIntegrationTest`
cover the profile wiring.

## Owner review 2026-12-29 (SMALL, fixed in session)

- Foreclosure date and amount derived from the last legacy payment instead of the legacy flag alone.
- Rule 9: a loan the ledger rejects is skipped and listed in `migration_diff`; the run goes on.
- `SchedulingConfig` excluded under the `migration` profile so no job touches the target during a replay.
- `origin/develop` merged twice (after T-52 and T-35) with no conflicts.

## Not covered

- A rehearsal against a full legacy dump (`/migrate` with the `migration-runner` agent) is the owner's local
  activity (decision N7) and is not part of CI.
- Open owner choices stay in `KNOWN_GAPS.md` 55 and 56.
