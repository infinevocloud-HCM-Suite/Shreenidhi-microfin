# T-21 Checklist — Loan Accounts List and Loan Statement

| item | spec line | code file:line | test file:line | done |
| --- | --- | --- | --- | --- |
| Rule 1: Workspace from `CurrentUser.loanType()` only (null -> `403`, no `loanType`/`roleName`/`userId` param) | spec.md#L30 | — | — | pending |
| Rule 2: Data scope (`loan.account.view`: `ALL`, `BRANCH`, `OWN` held loans via `loanOwnership`, `branchId` check, statement `404` out-of-scope) | spec.md#L31-L37 | — | — | pending |
| Rule 3: Export permission (`loan.account.export` + `loan.account.view` scope; missing view -> `403`, wrong branch -> `403`, out-of-scope loan -> `404`) | spec.md#L38 | — | — | pending |
| Rule 4: Disbursed loans only (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`; default = all six) | spec.md#L39 | — | — | pending |
| Rule 5: Live figures on `AppTime.today(clock)` (outstanding, overdue/not-yet-due split, `dueTodayAmount`, penalty/bounce/fee/charges, `totalCollected`, terminal `0.00` + `totalWrittenOff`/`totalRebated`, never `cached_outstanding`, `ReceiptSummary.migratedFrom`) | spec.md#L40-L60 | — | — | pending |
| Rule 6: List filters, search (`q` loan/name/phone>=3/cust no., 500-cap, wildcard escape, `GROUP` loan number only), sort (default `disbursedOn,desc`, `closedOn` `NULLS LAST`), pagination (`size` 1..100 default 20) | spec.md#L61-L68 | — | — | pending |
| Rule 7: Loan Statement per-instalment allocations & linked charges, loan-level charges, mirror negative reversal allocations, receipts + `settlement`, status history | spec.md#L69-L77 | — | — | pending |
| Rule 8: Excel (SXSSFStreaming, numeric money `#,##,##0.00`, `dd-MM-yyyy`, indented sub-rows, totals row) & PDF (OpenPDF A4 portrait/landscape, NotoSans Unicode `₹`, IST header) exports + headers + `5,000` row limit (`EXPORT_LIMIT_EXCEEDED`) | spec.md#L78-L86 | — | — | pending |
| Migration V23: seed `loan.account.view` (530, SCREEN) and `loan.account.export` (531, BUTTON) | spec.md#L140-L149 | — | — | pending |
| Migration V23: grant both permissions to `ADMIN` (`ALL`) | spec.md#L151-L157 | — | — | pending |
| Migration V23: seed `menu_item` `'loan-accounts'` (`/app/loans`, icon `document`, `BOTH`, `sort_order=350`, `phone_bar_allowed=0`) | spec.md#L159-L163 | — | — | pending |
| Migration V23: create `(branch_id, disbursed_on)` and `(branch_id, closed_on)` indexes on `sn_business.loan_account` and `sn_group.loan_account` | spec.md#L165-L170 | — | — | pending |
| Domain: `LoanAccountPermissions` (`LOAN_ACCOUNT_VIEW`, `LOAN_ACCOUNT_EXPORT` `@PermissionDef`) | spec.md#L182 | — | — | pending |
| Core: `ProductCatalog.productsFor(LoanType)` (`LoanProductRepository.findByLoanTypeOrderByNameAsc`) | spec.md#L187 | — | — | pending |
| Shared §6.1 A: `BorrowerNamePort.detailsOf`/`matchingIds`, `CustomerRepository` search/cap, `CustomerBorrowerNamePort`, `NoBorrowerNamePort` | spec.md#L183,L197-L220 | — | — | pending |
| Shared §6.1 B: `LoanOwnership`/`LoanTypeOwnership.holdersOf`, `CompositeLoanOwnership`, `BusinessLoanOwnership`, `AgentLoanAssignmentRepository.findCoveringByLoanIdIn` | spec.md#L184,L222-L246 | — | — | pending |
| Shared §6.1 C/D: `PostingSupport.loadOpenChargesByLoan`/`paymentModeLabels`/`toAllocationItems`/`buildReceiptSummary`, `ReceiptQueryService` reuse | spec.md#L185,L248-L273 | — | — | pending |
| Repos: `LoanAccountRepository` (`JpaSpecificationExecutor`), `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` batch queries | spec.md#L186 | — | — | pending |
| Shared §6.2: `reports.export` (`ExportFormat`, `ColumnKind`, `ExportColumn`, `ExportRow`, `RowSource`, `ExportSheet`, `ExportDocument`, `ReportExporter`, `CellSanitizer`, `ExportResponses`) | spec.md#L193,L275-L308 | — | — | pending |
| Services: `LoanAccountsQueryService`, `LoanStatementQueryService`, `LoanAccountExportService`, DTOs | spec.md#L188-L192,L327-L335 | — | — | pending |
| Endpoint: `GET /api/loans` (`loan.account.view`) | spec.md#L315 | — | — | pending |
| Endpoint: `GET /api/loans/filter-options` (`loan.account.view`) | spec.md#L316 | — | — | pending |
| Endpoint: `GET /api/loans/export` (`loan.account.export` + `loan.account.view` scope) | spec.md#L317 | — | — | pending |
| Endpoint: `GET /api/loans/{loanId}/statement` (`loan.account.view`) | spec.md#L318 | — | — | pending |
| Endpoint: `GET /api/loans/{loanId}/statement/export` (`loan.account.export` + `loan.account.view` scope) | spec.md#L319 | — | — | pending |
| Frontend: `loans.json` + `i18n/index.ts`, `appRoutes.ts` (route order `/app/loans/:loanId` after `/app/loans/status`), `routes.tsx` | spec.md#L341-L342 | — | — | pending |
| Frontend: `loanAccountsApi.ts`, `LoanAccountsPage`, `LoanAccountsTable`, `LoanAccountCard` | spec.md#L341 | — | — | pending |
| Frontend: `LoanStatementPage`, `StatementScheduleTab`, `StatementReceiptsTab`, `StatementChargesTab`, `StatementStatusTab` | spec.md#L341 | — | — | pending |
| Frontend: `RecordReceiptPage.tsx` `?loanNumber=` prefill on mount | spec.md#L343 | — | — | pending |
| U1: `LoanAccountsValidationTest` | spec.md#L369 | — | — | pending |
| U2: `LoanStatementAssemblyTest` | spec.md#L370 | — | — | pending |
| U3: `StatementPerInstalmentRowsTest` | spec.md#L371 | — | — | pending |
| U4: `StatementReceiptItemTest` | spec.md#L372 | — | — | pending |
| U5: `CustomerBorrowerNamePortTest` | spec.md#L373 | — | — | pending |
| U6: `CompositeLoanOwnershipTest` | spec.md#L374 | — | — | pending |
| U7: `PostingSupportBatchTest` | spec.md#L375 | — | — | pending |
| U8: `CellSanitizerTest` | spec.md#L376 | — | — | pending |
| U9: `ReportExporterTest` | spec.md#L377 | — | — | pending |
| I1: Flyway on empty DB + permissions + menu + indexes + `MenuSeedIntegrationTest` + `PermissionCatalogueConsistencyTest` | spec.md#L382 | — | — | pending |
| I2: `GET /api/loans` scopes (`BUSINESS`: `ALL` / `BRANCH` / empty / `OWN`) | spec.md#L383 | — | — | pending |
| I3: `GET /api/loans` math, filters, sort (`closedOn` nulls last), SQL query count (`<= 15`) | spec.md#L384 | — | — | pending |
| I4: `GET /api/loans/filter-options` (`BUSINESS` and `GROUP`, active + inactive products, 6 statuses) | spec.md#L385 | — | — | pending |
| I5: `GET /api/loans/{id}/statement` (`ACTIVE`, `WRITTEN_OFF`, `FORECLOSED`, `CLOSED`) | spec.md#L386 | — | — | pending |
| I6: Statement + statement export scope (`BRANCH`, `OWN` out/in-branch, workspace isolation, list vs statement parity) | spec.md#L387 | — | — | pending |
| I7: `GET /api/loans/export` + `/statement/export` (`XLSX` & `PDF`, headers, totals row, 5 sheets, sub-rows, formula escape, 5,001 limit) | spec.md#L388 | — | — | pending |
| I8: `GROUP` workspace (`BRANCH` lists/opens, null borrower/agent, `q` loan number only, `OWN` empty/`404`) | spec.md#L389 | — | — | pending |
| I9: `ArchitectureTest` + new rule `reportsExportIsGeneric` | spec.md#L390 | — | — | pending |
| I10: `BusinessLoanOwnershipHoldersOfIntegrationTest` (Note: `IntegrationTest` suffix for Surefire) | spec.md#L391 | — | — | pending |
| I11: `CustomerBorrowerNamePortIntegrationTest` (Note: `IntegrationTest` suffix for Surefire) | spec.md#L392 | — | — | pending |
| I12: `ReceiptQueryService.list` regression | spec.md#L393 | — | — | pending |
| I13: Security on all 5 endpoints (`401`, `403`, wrong `branchId`, non-numeric `loanId` -> `400`) | spec.md#L394 | — | — | pending |
| P1: Loan Accounts desktop view (`1280x800`), filter bar, table formatting, `loans` i18n | spec.md#L399 | — | — | pending |
| P2: Filters, filter-options, URL state sync, reset | spec.md#L400 | — | — | pending |
| P3: List Excel/PDF export download + mocked `400 EXPORT_LIMIT_EXCEEDED` alert | spec.md#L401 | — | — | pending |
| P4: Statement flow: expand instalment, tabs, Collect prefill, receipt link, PDF export, `/app/loans/status` route order | spec.md#L402 | — | — | pending |
| P5: View-only permissions hide Export/Collect/Penalties/Loan Status and make receipt numbers plain text | spec.md#L403 | — | — | pending |
| P6: `OWN` phone `390x844` cards, branch filter hidden, statement & expandable rows readable | spec.md#L404 | — | — | pending |
| P7: Unauthorized redirect to `/unauthorized` on `/app/loans` and `/app/loans/1` | spec.md#L405 | — | — | pending |
| P8: Non-numeric `/app/loans/abc` -> `/not-found` without API call | spec.md#L406 | — | — | pending |
| P9: Mocked `WRITTEN_OFF` loan statement (`₹0.00` outstanding, Written off badge + rows) | spec.md#L407 | — | — | pending |
