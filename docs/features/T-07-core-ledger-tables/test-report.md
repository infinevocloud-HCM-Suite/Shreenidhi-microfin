# Test Report — T-07

## 2026-12-07 — Backend verify (Testcontainers + Unit + ArchUnit)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Backend verify | PASS | 65 tests, 0 failed, 0 errors, 0 skipped | 128s |

Command: `node .claude/scripts/run-tests.js --be` (JDK `21.0.13.1`, Docker Server `29.10.1`, Testcontainers `mysql:8.4`)
Log: `.claude/results/2026-12-07T11-46-00-853Z/be.log`

### Suites covered
- Unit tests (`U1–U4`): `FinancialYearsTest`, `NumberGeneratorImplTest`, `AuditLogServiceTest`, `LedgerRepositoriesTest` (+ all `T-00` unit suites)
- ArchUnit (`U5`): `ArchitectureTest` (including `entitiesDeclareNonEmptyCatalog`, `ledgerBaseClassesDoNotReferenceConcreteSchemas`, and `MissingCatalogEntityFixture`)
- Testcontainers MySQL 8.4 integration tests (`I1–I15`): `CoreAndLedgerSchemaIntegrationTest`, `DatabasePrivilegesIntegrationTest` (+ `MicrofinApplicationTests`, `JobRunnerIntegrationTest`, `JobRunLogCatalogValidationTest`, `WebSecurityAndProblemTest`)
- Frontend / Playwright: N/A (no frontend changes in T-07)

## Fix loop 1 — 2026-12-07 (post-review fixes 1–10, Option A approved)

Cause → change → result:
- Addressed owner review findings 1–10: env-driven `02-users.sh` (with `REVOKE ALL PRIVILEGES` + no committed passwords), fail-closed explicit allowlists & config-driven grantee in `AppGrantsFlywayCallback` (excluding `sn_core.flyway_schema_history` from `INSERT`/`UPDATE`/`DELETE`), required `FLYWAY_USER`/`FLYWAY_PASSWORD` in `application.yml` + `docs/developer-setup.md` + empty `.env.example` vars, real `sn_migrate`/`sn_app` split in `TestcontainersConfiguration`, uniform branch-first lock order in `NumberGeneratorImpl` + spec update, array PII masking in `AuditLogService` + `U3`, stage seed code/order assertions in `I4`, positive + rollback audit assertions in `I11`, reverse-FK standalone cleanup + full 7-immutable-table + `flyway_schema_history` assertions in `I15`, and spec rule 4 / `I2` count corrections.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Standalone `DatabasePrivilegesIntegrationTest` | PASS | 1 test, 0 failed, 0 errors, 0 skipped | 53s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 65 tests, 0 failed, 0 errors, 0 skipped | 184s |

Log: `.claude/results/2026-12-07T13-58-32-921Z/be.log`

## 2026-12-08 — Owner review fixes (PR #24)

Fixed in the session: fail-closed `AppGrantsFlywayCallback` when runtime user equals migration user (`app.db.allow-same-user` opt-in for local only); `JobRunLogCatalogValidationTest` sets its Flyway user explicitly (test yml fallback removed); harness checks `infra/mysql-init/*.sh` for `WITH GRANT OPTION` (owner-approved marker) and ignores env-expanded passwords; `> CHANGED during build` markers in the spec.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 65 tests, 0 failed, 0 errors, 0 skipped | 112s |

Log: `.claude/results/2026-12-08T05-40-36-487Z/be.log`
