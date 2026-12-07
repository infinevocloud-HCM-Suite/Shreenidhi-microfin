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
