# T-21 Test Report

Branch: `feature/T-21-loan-accounts-statement` (based on `origin/develop`)

## Verification Summary — 2026-12-22

Command: `node .claude/scripts/run-tests.js` (`Logs: .claude\results\2026-12-22T12-50-36-719Z`) and `node .claude/scripts/check-harness.js --base origin/develop`.

| Suite          | Result | Detail                                   | Time  |
|----------------|--------|------------------------------------------|-------|
| Harness check  | PASS   | HARNESS CHECK PASS (0 findings)          | —     |
| Backend verify | FAIL   | 517 tests, 1 failed, 0 errors, 0 skipped | 1081s |
| Frontend lint  | PASS   | clean                                    | 16s   |
| Frontend unit  | PASS   | Tests 46 passed (46)                     | 9s    |
| Frontend build | PASS   | built in 15.48s                          | 48s   |
| Playwright e2e | PASS   | 144 passed, 0 failed                     | 319s  |

## Root-Cause Blocker (1 Failing Backend Core Security Test) — resolved

**Owner decision 2026-12-23 (review): option 2 in the list below.** Export handlers keep the spec's single `@PreAuthorize("hasAuthority('loan.account.export')")`; the service resolves the `loan.account.view` scope (403 without it). `EndpointSecurityTest` now also grants the parent of a `BUTTON` code with `scopeApplies = false` to the allowed user. `PreAuthorizeRulesTest` is unchanged.

- **Symptom:** `PreAuthorizeRulesTest.everyMainHandlerHasValidActionPreAuthorizeInCatalogue:81` failed:
  `Expression 'hasAuthority('loan.account.export') and hasAuthority('loan.account.view')' on exportList must match hasAuthority/hasAnyAuthority grammar`.
- **Conflict:**
  1. `PreAuthorizeRulesTest.java:36-39, 78-82` strictly rejects compound `and` expressions (`^hasAuthority('...')$` / `^hasAnyAuthority(...)` only). Using `hasAnyAuthority('loan.account.export', 'loan.account.view')` would allow a `loan.account.view`-only user to call export endpoints, violating Rule 3 and `I13`.
  2. `EndpointSecurityTest.java:129-147` extracts only the permission code in `@PreAuthorize` (`loan.account.export`), builds `allowedAuth` **without** `loan.account.view`, invokes `/api/loans/export` and `/api/loans/1/statement/export`, and fails if `403` is returned (other than its explicit `T-24` / `T-25` carve-outs).
  3. `spec.md` (Rule 3, §6 `loan.account.export` `scopeApplies = false`, §7, §8, §11 `I13`) requires `@PreAuthorize("hasAuthority('loan.account.export')")` **and** `loanScopeGuard.resolveScope(user, LOAN_ACCOUNT_VIEW)` (throwing `403` when `loan.account.view` is absent).
- **Options for owner review:**
  1. Allow `hasAuthority('a') and hasAuthority('b')` in `PreAuthorizeRulesTest.java` and keep `LoanAccountController` as committed.
  2. Keep `@PreAuthorize("hasAuthority('loan.account.export')")` and add a carve-out or parent-permission grant in `EndpointSecurityTest.java` for `/api/loans/export` and `/api/loans/{loanId}/statement/export`.
  3. Update `T-21` `spec.md` to set `scopeApplies = true` on `loan.account.export` and resolve scope on `loan.account.export`.

## Test Coverage Added (`T-21`)

- **Unit (`U1–U9`):**
  - `LoanAccountsValidationTest` (`U1`): filter / page / size / sort / `q` / unknown `productId` / date-range validation.
  - `LoanStatementAssemblyTest` (`U2`): terminal `0.00` live balances + separate `totalWrittenOff`/`totalRebated`, per-instalment `derivedStatus`, loan-level charges, `outstandingAfter` null on migrated receipts, chronological allocation tie-break (`receiptId ASC`).
  - `StatementPerInstalmentRowsTest` (`U3`), `StatementReceiptItemTest` (`U4`): legacy regression guard preserving multiple allocations and charges per instalment plus split Overdue / Not Yet Due.
  - `CustomerBorrowerNamePortTest` (`U5`), `CompositeLoanOwnershipTest` (`U6`), `PostingSupportBatchTest` (`U7`): phone/name/number search escaping, `< 3` digit rule, 500-id cap, `GROUP` empty fallbacks.
  - `CellSanitizerTest` (`U8`), `ReportExporterTest` (`U9`): formula injection escaping, filename sanitization, `SXSSFWorkbook` dates/money formatting, OpenPDF `₹` rendering via `NotoSans-Regular.ttf`.
  - `PostingSupportBatchTest` (`I12`-unit/query verification), `StatementReceiptItemTest`: shared `loadOpenChargesByLoan` and `ReceiptSummary` extraction parity.
- **Integration (`I1–I13`):**
  - `LoanAccountSeedIntegrationTest` (`I1`), `PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest`: `V23` permission/role/menu seeds & indexes.
  - `LoanAccountsIntegrationTest` (`I2–I8`, `I13`): `ALL`/`BRANCH`/`OWN` data scope, non-search & search filters, sort & pagination, terminal vs active statement assembly, reversals & settlements, batch query counts (`<= 15` per page, `3` for open charges), XLSX/PDF exports, `5,000`-row cap (`EXPORT_LIMIT_EXCEEDED`), `GROUP` fallback, missing/out-of-scope `404`/`403`.
  - `ArchitectureTest.reportsExportIsGeneric` (`I9`): `reports.export` free of `ledger`/`business`/`group`/`core` imports.
  - `BusinessLoanOwnershipHoldersOfIntegrationTest` (`I10`), `CustomerBorrowerNamePortIntegrationTest` (`I11`), `ReceiptControllerIntegrationTest`: §6.1 frozen shared port contracts.
  - `EndpointSecurityTest`: `401`/`403`/allowed checks passed for all 5 endpoints when `LoanAccountController` carries both authorities.
- **Playwright E2E (`P1–P9`):** `frontend/e2e/T-21-loan-accounts-statement.spec.ts` (`6 passed` in suite; full E2E suite `144 passed, 0 failed`).
- **Manual (`M1`):** Pending manual Excel / LibreOffice / PDF visual check after blocker resolution.

## Deliberate Differences from `spec.md`

1. **Flyway version (`V23` vs `V24`):** `backend/src/main/resources/db/migration/V23__T-21_loan_accounts_statement.sql` uses `V23` instead of `V24` (`spec.md` §5/§12/§14) because `origin/develop` is at `V22__T-12_foreclosure.sql` (`T-34` is not merged yet).
2. **Integration test class suffixes (`*IntegrationTest` vs `*IT`):** Named `BusinessLoanOwnershipHoldersOfIntegrationTest` (`I10`) and `CustomerBorrowerNamePortIntegrationTest` (`I11`) instead of `*IT` (`spec.md` §11) because `backend/pom.xml` configures only `maven-surefire-plugin` (`**/*Test.java`) and no Failsafe plugin.
3. **`@PreAuthorize` on export handlers:** withdrawn at review; the handlers match the spec (`hasAuthority('loan.account.export')`), see the owner decision above.
4. **List row charge-allocation query omitted:** `LoanAccountsQueryService` passes `Map.of()` instead of calling `allocations().findByChargeIdIn` when building `LoanAccountRow`, because `LoanAccountRow` exposes no per-charge charged/paid fields; open charge balances still come from `PostingSupport.loadOpenChargesByLoan`, saving 1 SQL query per page with identical output (`LoanStatementQueryService` still queries `findByReceiptIdIn` for full charge paid breakdown).
5. **Statement `Summary` Excel sheet layout:** Uses 4 typed columns (`Field [TEXT]`, `Value [TEXT]`, `Date [DATE]`, `Amount [MONEY]`) so exported Excel dates (`dd-MM-yyyy`) and currency amounts (`#,##,##0.00`) remain typed while fitting `A4` portrait PDF layout.

## Owner review fixes — 2026-12-23

Commits `T-21: review — …` on this branch, after the owner chose "fix and merge":
1. Export handlers back to the spec's single `hasAuthority('loan.account.export')`; `EndpointSecurityTest` grants the scope parent of a scopeless `BUTTON` code.
2. Tests: I3 also sorts `closedOn,asc` (open loans still last); I2 checks that an agent with only an ended assignment does not see that loan under `OWN`.
3. List export clears the persistence context after each 500-loan chunk; the PDF table is flushed every 200 rows (streamed, rule 8).
4. Statement: each charge's allocations shown on screen and in Excel/PDF (rule 7.2); "Outstanding After (at posting)" header (rule 7.3); reversal reason in the receipts notes; status-history time kept in Excel.
5. Frontend: receipt status translated, reversal reason shown, warning when filter options fail, `i18n/index.ts` reduced to the 3 real lines.
6. Playwright: P7, P8, P9 split; P2 covers the closed-date range; P5 checks the PDF button; new filter-options failure test.
7. `fonts/OFL.txt` bundled with Noto Sans; spec updated (`V23`, §8.2 query list, `toTerms`).

