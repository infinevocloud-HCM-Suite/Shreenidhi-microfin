# T-21 — Loan Accounts List and Loan Statement

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans |
| Loan type | Both (`BUSINESS`, `GROUP`) |
| Branch | `feature/T-21-loan-accounts-statement` (from `develop`) |
| PR | — |
| Depends on | `T-08` (#50, MERGED), `T-25` (#61, MERGED) · decisions: `D-01`–`D-03`, `D-06`, `D-12`, `A1`, `A2`, `A6`, `Q8a` (all DECIDED) |
| Approved by / date | |

## 1. Requirement

Staff across office roles (Admin, Branch Manager, Back Office) and field agents need one shared **Loan Accounts** screen and **Loan Statement** view across both `BUSINESS` and `GROUP` workspaces:
- **Loan Accounts list (`/app/loans`):** searchable, filterable, sortable, paged table (with responsive phone cards) of all disbursed loan accounts (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`) showing live outstanding, overdue, penalty due, DPD, closed date, and status — plus **Excel (`.xlsx`)** and **PDF (`.pdf`)** export of the filtered list.
- **Loan Statement (`/app/loans/:loanId`):** full statement for a single loan showing header/account terms, money summary, full repayment schedule (`loan_installment`), every posted receipt & reversal with allocation splits (`loan_receipt`, `loan_allocation`), every charge/penalty/waiver/rebate/write-off (`loan_charge`), and status history (`loan_status_history`), plus one-click **Excel** and **PDF** download and contextual links to Record Receipt (`T-08`), Penalties (`T-10`), Receipt detail (`T-08`/`T-38`), and Loan Status / Write-off (`T-11`).

Users: office staff (desktop web) and field agents (browser / Capacitor APK) holding `loan.account.view`, gated per role data scope (`ALL` / `BRANCH` / `OWN`). Export buttons are gated by `loan.account.export`.

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP`; interest is flat 30/360 (`360`-day year); balances change only via the ledger posting service (`T-08`, `T-10`, `T-11`, `T-38`).

1. **Workspace isolation from login only (`CurrentUser.loanType()`).** Queries read either `sn_business` or `sn_group` strictly from `CurrentUser.loanType()` (`LedgerRepositories.forType(loanType)`). No endpoint accepts a `loanType` or `roleName` parameter.
2. **Data scope (`loan.account.view`).** Resolved via `LoanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW)`:
   - `ALL`: all disbursed loans in the active workspace schema; optional `branchId` narrows results.
   - `BRANCH`: only loans whose `branch_id` is in `CurrentUser.branchIds()` (empty `branchIds()` → empty result). Passing a `branchId` outside `branchIds()` → 403 `FORBIDDEN`.
   - `OWN`: only loans held by `CurrentUser.userId()` on `today = AppTime.today(clock)` via `LoanOwnership.heldLoanIds(loanType, userId, today)`, intersected with `CurrentUser.branchIds()`. Passing `branchId` outside `branchIds()` → 403 `FORBIDDEN`. In `GROUP` workspace before `T-42` centres exist, `LoanOwnership.heldLoanIds(...)` returns empty (`Set.of()`, failing closed). On `/api/loans/{loanId}/statement`, any loan outside caller scope returns `404 NOT_FOUND` (consistent with `T-08`, `T-10`, `T-11`, `LoanScopeGuard`).
3. **Export permission (`loan.account.export`).** `GET /api/loans/export` and `GET /api/loans/{loanId}/statement/export` require `loan.account.export` (`@PreAuthorize`) **and** apply the caller's `loan.account.view` `DataScope` via `LoanScopeGuard.resolveScope(user, LOAN_ACCOUNT_VIEW)` (if a user lacks `loan.account.view`, the service returns `403 FORBIDDEN`; a caller can never export a branch or loan outside their `loan.account.view` scope).
4. **Disbursed loans only.** `loan_account` contains only disbursed loans (`LoanStatus`: `ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`). Un-disbursed pipeline applications (`IN_PROGRESS`, `APPROVED`, `REJECTED`) belong in Loan Pipeline (`T-19`) and are never queried here. Default status filter = all 6 `LoanStatus` values.
5. **Authoritative live figures (today = `AppTime.today(clock)`).** `cached_outstanding` is used **only** when sorting by `cachedOutstanding`; all displayed and exported monetary figures are derived from the authoritative ledger tables (`DuesCalculator` + `ChargeBalanceSupport`):
   - `instalmentPaid` = sum of `paid_amount` across all `loan_installment` rows of the loan.
   - `instalmentOutstanding` = sum of `(amount_due - paid_amount)` across all non-`PAID` `loan_installment` rows (past, today, and future).
   - `overdueAmount` = sum of `(amount_due - paid_amount)` for non-`PAID` `loan_installment` rows with `due_date < today` (`DPD > 0` base, matching `LoanStatusEvaluator`).
   - `dueTodayAmount` = sum of `(amount_due - paid_amount)` for non-`PAID` `loan_installment` rows with `due_date = today`.
   - `dpd` = `LoanStatusEvaluator.dpd(openInstallments, today)` (`0` when `loan.status` is `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` or when no unpaid instalment has `due_date < today`).
   - Open charge balances (`ChargeBalanceSupport` logic, eliminating `T-38` reversals and `WAIVER`/`REBATE`/`WRITE_OFF` offsets):
     - For each positive `loan_charge` (`amount > 0`, `id NOT IN reversedChargeIds`): `chargePaid = SUM(loan_allocation.amount)` for `charge_id = c.id` (net of negative `T-38` reversal allocations); `chargeBalance = max(0, amount - chargePaid)`.
     - `penaltyOutstanding` = sum of open balances for `charge_type = PENALTY`.
     - `feeAndBounceOutstanding` = sum of open balances for `charge_type IN (PROCESSING_FEE, OTHER_FEE, BOUNCE)`.
     - `chargesOutstanding` = `penaltyOutstanding + feeAndBounceOutstanding`.
   - `totalOutstanding` = `instalmentOutstanding + chargesOutstanding` (`= Dues.maxCollectible()`). For closed/written-off/foreclosed loans where negative `WRITE_OFF` or `REBATE` closed the account (and `loan.status IN (CLOSED, FORECLOSED, WRITTEN_OFF)` with balance reconciled to zero), if a `WRITE_OFF` / `REBATE` charge closed the loan without `reverses_charge_id`, open unpaid instalment/charge residuals on `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` loans clamp or reflect `0.00` via checking `status`: specifically, `instalmentOutstanding` on `loan_installment` is already zeroed by posting (`Receipt` / `WriteOff` / `Foreclosure`), and `chargesOutstanding` reads open positive non-reversed charges; on `WRITTEN_OFF`/`FORECLOSED`/`CLOSED` loans, `totalOutstanding = instalmentOutstanding + chargesOutstanding` (0.00 once settled).
   - `totalCollected` = `SUM(r.amount)` across all `POSTED` `loan_receipt` rows of the loan (negative `T-38` reversal receipts reduce `totalCollected` automatically so net cash/bank collected equals the ledger).
6. **Loan Accounts list filters, search (`q`), and sort (`GET /api/loans`).**
   - `statuses`: optional comma-separated or repeatable `LoanStatus` values; invalid enum → `400 INVALID_FILTER`.
   - `branchId`: optional `Long`; checked via `scope.assertBranch(branchId)` → `403 FORBIDDEN`.
   - `productId`: optional `Long`; validates product exists in caller's workspace or returns empty if unknown? Wait: if provided and not belonging to caller's `loanType` → `400 INVALID_FILTER`.
   - `disbursedFrom`, `disbursedTo`: optional `LocalDate` on `disbursed_on`; `disbursedFrom > disbursedTo` → `400 INVALID_FILTER`.
   - `closedFrom`, `closedTo`: optional `LocalDate` on `closed_on`; `closedFrom > closedTo` → `400 INVALID_FILTER`.
   - `q`: optional search text, trimmed; length `1` or `> 60` → `400 INVALID_FILTER`; length `>= 2` matches `loan_number` (case-insensitive substring) **OR** `borrower_id IN BorrowerDirectoryPort.matchingIds(loanType, q)` (`BUSINESS`: matches `customer.name`, `customer.phone`, `customer.customer_number`; `GROUP` before `T-41`: returns `Set.of()`, matching `loan_number` only).
   - `page` (default `0`, `>= 0`) and `size` (default `20`, `1..100`, else `400 INVALID_PAGE_SIZE`).
   - `sort`: allowlisted fields `disbursedOn,desc` (default, tie-break `id,desc`), `loanNumber,asc|desc`, `principal,desc|asc`, `cachedOutstanding,desc|asc`, `endDate,asc|desc`, `closedOn,desc|asc`. Unsupported sort property → `400 INVALID_FILTER`.
7. **Loan Statement completeness (`GET /api/loans/{loanId}/statement`) — fixes legacy collapsed rows.**
   - Unlike legacy `CollectionSheetRowDTO` (which hid earlier receipts and `MONTHLY_FLAT` / unlinked penalties), `T-21` returns four distinct, complete ledger views for the loan:
     1. **Summary (`LoanStatementSummary`):** account terms (`principal`, `interestRate`, `rateBasis`, `interestMethod`, `tenureMonths`, `repaymentFrequency`, `totalInterest`, `totalReceivable`, `instalmentAmount`, `instalmentCount`, `disbursedOn`, `startDate`, `endDate`, `closedOn`, `pastTenure`, `dpd`, `status`, `statusChangedAt`), borrower details (`borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `null` in `GROUP` before `T-41`), branch (`branchId`, `branchName`), product (`productId`, `productName`), current collection agent (`agentUserId`, `agentName` via `LoanHolderPort`, `null` if unassigned or `GROUP` before `T-42`), and aggregated totals (`instalmentPaid`, `instalmentOutstanding`, `overdueAmount`, `dueTodayAmount`, `penaltyCharged`, `penaltyPaid`, `penaltyWaived`, `penaltyOutstanding`, `feeCharged`, `feePaid`, `feeOutstanding`, `bounceCharged`, `totalRebated`, `totalWrittenOff`, `totalCollected`, `totalOutstanding`).
     2. **Schedule (`schedule[]`):** all `loan_installment` rows ordered `seqNo ASC` (`installmentId`, `seqNo`, `dueDate`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balance`, `status`, `derivedStatus`, `paidOn`, `linkedReceiptNumbers[]`). Here `derivedStatus` distinguishes `PAID`, `PARTLY_PAID`, `OVERDUE` (`balance > 0 && dueDate < today`), `DUE` (`balance > 0 && dueDate == today`), and `PENDING` (`balance > 0 && dueDate > today`).
     3. **Receipts (`receipts[]`):** all `loan_receipt` rows for the loan ordered `receiptDate DESC, id DESC`, marking original receipts reversed by a `T-38` row as `REVERSED` and keeping reversing entries (`reversal = true`, negative `amount`), each with its `PaymentMode` label, `collectorName`, `recordedByName`, split totals (`penaltyApplied`, `feeApplied`, `interestApplied`, `principalApplied`, `advanceApplied`), `outstandingAfter`, and child `allocations[]` (target kind `INSTALLMENT` + `seqNo` or `CHARGE` + `chargeType`, allocation `kind`, `amount`).
     4. **Charges & Adjustments (`charges[]`):** all `loan_charge` rows ordered `chargedOn ASC, id ASC` (`chargeId`, `chargeType`, `chargedOn`, `installmentId`, `installmentSeqNo`, `periodKey`, `amount`, `paidAmount`, `balance`, `status` (`UNPAID` | `PARTLY_PAID` | `PAID` | `WAIVED` | `CREDIT`), `reason`, `approvedByName`, `reversesChargeId`), preserving unlinked charges (`MONTHLY_FLAT`, `BOUNCE`, `PROCESSING_FEE`, `WRITE_OFF`, `REBATE`, `WAIVER`).
     5. **Status History (`statusHistory[]`):** all `loan_status_history` rows ordered `changedAt DESC, id DESC` (`fromStatus`, `toStatus`, `changedAt`, `changedByName`, `reason`).
8. **Excel (`.xlsx`) and PDF (`.pdf`) export rules (`GET /api/loans/export`, `GET /api/loans/{loanId}/statement/export`).**
   - `format`: `XLSX` or `PDF` (case-insensitive; any other value → `400 INVALID_FILTER`).
   - **List export guardrail:** `GET /api/loans/export` applies the exact same filter/scope rules as `GET /api/loans`, capped at **`5,000` matching loans** (`MAX_LIST_EXPORT_ROWS = 5000`); exceeding `5,000` rows returns `400 EXPORT_LIMIT_EXCEEDED` instructing the user to narrow filters. Data is processed in batches of `500` loan IDs (`IN :loanIds`).
   - **Excel rules (`.xlsx` via Apache POI `XSSFWorkbook`):** numeric `BigDecimal` values scaled to 2 decimals with accounting format `#,##,##0.00` (no `float`/`double` fields on Java classes); dates formatted `dd-MM-yyyy`; header rows frozen; string cells guarded against spreadsheet formula injection (prefix `'` when trimmed string starts with `=`, `+`, `-`, or `@`); Loan Statement workbook creates **3 tabs**: `Summary & Schedule`, `Receipts`, and `Charges & History`.
   - **PDF rules (`A4` via OpenPDF `com.github.librepdf:openpdf`):** "Shreenidhi Finance" header, workspace label (`Business` / `Group`), generated timestamp in IST (`dd-MM-yyyy HH:mm IST`), Indian number grouping, portrait `A4` for Loan Statement (header summary box + Schedule + Receipts + Charges + Status History tables) and landscape `A4.rotate()` for Loan Accounts list. Bundles a Unicode TTF font (or `DejaVuSans`) in `src/main/resources/fonts/` so `₹` renders cleanly without `?` boxes.
   - **Filename & headers:** Loan numbers containing `/` (`BR01/26-27/000012`) are sanitised (`/`, `\`, spaces → `-`) in `Content-Disposition: attachment; filename="..."`; `Cache-Control: no-store`.

## 3. Legacy behaviour (reference)

`B` = `D:/Microfinance Project/shreenidhi-microfin-Bend/src/main/java/sreenidhi/microfinanceSystem`, `FE` = `D:/Microfinance Project/shreenidhi-microfin-fend/src`. *(Group legacy code in `be-gl`/`fe-gl` is untested in legacy; no BL Loan Accounts list or statement existed in `be-main`.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Group Loan Summary lists loans across statuses (`loanStatus` filter, default excludes `APPLIED`), geo/date/keyword filters, paged DESC by `appliedDate` | `B/controller/groupLoans/MemberLoanController.java:105-145`; `B/serviceimpl/groupLoans/MemberLoanServiceImpl.java:464-603`; `FE/.../LoanSummary/LoanSummaryPage.jsx:40-294` | Yes, moved onto `loan_account` (disbursed statuses only) for both `BUSINESS` and `GROUP`, with live outstanding/overdue/DPD |
| 2 | Scope resolved by passing `roleName` and `loanType` as query parameters from Redux store (`allowedMemberIds`) | `B/controller/groupLoans/MemberLoanController.java:122-123`; `B/serviceimpl/groupLoans/MemberLoanServiceImpl.java:484-520`; `FE/.../LoanSummaryPage.jsx:70-71` | No: workspace and data scope come solely from `CurrentUser` (`T-03`) |
| 3 | Group Loan Summary has a `closedStartDate` / `closedEndDate` filter modal, plus geo cascade filter | `FE/.../LoanSummary/LoanSummaryFilterModal.jsx:43-58,155-302` | Kept `closedFrom`/`closedTo` + `disbursedFrom`/`disbursedTo` + `status` + `branchId` (`T-25` `FilterBar`, no cascade per `KNOWN_GAPS #2`) + added `closedOn` column to table |
| 4 | Group Full Loan Details view + paginated Collection Sheet (`sheet/{id}`) + summary (`Loan Amount`, `Total Payable`, `Total Due`, `Total Collected`, `Outstanding Penalty`) | `B/controller/groupLoans/LoanCollectionSheetController.java:21-67`; `B/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:64-275`; `FE/.../ViewFullLoanDetailsModal.jsx:815-1133` | Yes, unified as `/app/loans/:loanId` Loan Statement with separate Schedule, Receipts, Charges, and Status History sections |
| 5 | Collection Sheet groups receipts & penalties onto each EMI row (`max(collectionDate)` and `findFirst()` penalty) | `B/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:229-273` | No: separated Schedule, Receipts (with allocations), and Charges so split receipts, unlinked `MONTHLY_FLAT` penalties, waivers, reversals, and bounces are never hidden |
| 6 | Excel (`.xlsx`) via Apache POI (`XSSFWorkbook`) and PDF via OpenPDF/iText on Collection Sheet | `B/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:283-815`; `FE/.../ViewFullLoanDetailsModal.jsx:307-341` | Kept Apache POI + OpenPDF (without AGPL iText), fixed `safeDouble()` float loss & frontend `/sheet/{id}/pdf` bug (`ViewFullLoanDetailsModal.jsx:328`), and added Excel/PDF export to Loan Accounts list too |
| 7 | Business schedule controller only supported single-row `LoanScheduleDTO` per application (`be-main` had no per-instalment statement) | `B/controller/collection/LoanScheduleController.java:38-93` | Replaced: both `BUSINESS` and `GROUP` use the identical `loan_installment` ledger statement |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Group-only `LoanSummary` & `LoanCollectionSheet`; zero business loan list or statement | Shared `/app/loans` and `/app/loans/:loanId` for both `BUSINESS` and `GROUP` | `architecture.md` §2 & §6, `review/05-reports.md`: identical 5 money tables in both schemas |
| D2 | `MemberLoanController.summary` accepted `roleName` and `loanType` in query params; `LoanCollectionSheetController` had no `@PreAuthorize` | Every endpoint checks `@PreAuthorize("hasAuthority('loan.account.view'|'loan.account.export')")` and derives workspace + scope from `CurrentUser` | `T-03`, `CLAUDE.md` rule 5 |
| D3 | `LoanSummary` mixed pipeline `REJECTED` loans, omitted outstanding/overdue/DPD/`closedOn`, and had no export | Queries disbursed `loan_account` rows with live `instalmentOutstanding`, `overdueAmount`, `penaltyOutstanding`, `totalOutstanding`, `dpd`, `closedOn`, plus Excel & PDF list export | `features.md` J1, `review/05-reports.md` |
| D4 | Collection Sheet summed future EMIs into `Total Due` and dropped multiple receipts / unlinked penalties per EMI | Separates `overdueAmount`, `dueTodayAmount`, `instalmentOutstanding`, `chargesOutstanding`, and `totalOutstanding`, and exposes full `schedule[]`, `receipts[]` + `allocations[]`, `charges[]`, and `statusHistory[]` | `review/05-reports.md` #6 ("An instalment with several payments or penalties shows only the latest…") |
| D5 | Legacy Excel converted `BigDecimal` to `double` (`safeDouble`) and PDF had broken frontend URL (`ViewFullLoanDetailsModal.jsx:328`) + unbundled `₹` glyph | Stores exact 2-decimal `BigDecimal` numeric formatting (`#,##,##0.00`), OpenPDF Unicode TTF font, formula-injection sanitization, and authenticated blob downloads | `CLAUDE.md` rule 2, `decisions.md` A6/D-12 |

## 5. Database

No new domain or money tables are created (`AppGrantsFlywayCallback` requires no change). `T-21` adds:
1. Two permissions (`loan.account.view`, `loan.account.export`) and `ADMIN` grants in `sn_core`;
2. One `sn_core.menu_item` row `'loan-accounts'` (`/app/loans`, top level, `BOTH`, `sort_order = 350`, `phone_bar_allowed = 0`);
3. Two non-unique covering indexes on `loan_account` in both `sn_business` and `sn_group` (`disbursed_on` and `closed_on` paired with `branch_id`).

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (seed) | Insert `'loan.account.view'` (`SCREEN`, `BOTH`, sort `530`, `scope_applies = 1`) and `'loan.account.export'` (`BUTTON`, parent `loan.account.view`, `BOTH`, sort `531`, `scope_applies = 0`) |
| `sn_core.role_permission` | Changed (seed) | Grant `'loan.account.view'` & `'loan.account.export'` to `ADMIN` (`scope = 'ALL'`) |
| `sn_core.menu_item` | Changed (seed) | Insert `'loan-accounts'` (`ITEM`, `parent_id = NULL`, path `'/app/loans'`, icon `'document'`, `loan_type = 'BOTH'`, `sort_order = 350`, `phone_bar_allowed = 0`) |
| `sn_business.loan_account` | Changed (index) | Add `KEY ix_loan_account_branch_disbursed (branch_id, disbursed_on)` and `KEY ix_loan_account_branch_closed (branch_id, closed_on)` |
| `sn_group.loan_account` | Changed (index) | Add `KEY ix_loan_account_branch_disbursed (branch_id, disbursed_on)` and `KEY ix_loan_account_branch_closed (branch_id, closed_on)` |

> **Flyway version note:** Drafted as `V21` (latest on `develop` is `V20__T-38_receipt_reversal_request.sql`). Unmerged branches `T-37`, `T-12`, `T-34`, and `T-20` may claim earlier versions — renumber to the next free `V<n>` at `/build` time.

```sql
-- backend/src/main/resources/db/migration/V21__T-21_loan_accounts_statement.sql
-- T-21: Loan Accounts list and statement permissions, ADMIN grants, menu item, and date-range indexes.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'loan.account.view', 'SCREEN', NULL, 'Loan Accounts: list loans and view loan statement', 'BOTH', 530, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'loan.account.view');

SET @loan_account_view = (SELECT id FROM sn_core.permission WHERE code = 'loan.account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'loan.account.export', 'BUTTON', @loan_account_view, 'Loan Accounts: export list and loan statement (Excel / PDF)', 'BOTH', 531, 0, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'loan.account.export');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('loan.account.view', 'loan.account.export')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'loan-accounts', 'ITEM', NULL, 'menu.loan-accounts', 'Loan Accounts', '/app/loans', 'document', p.id, 'BOTH', 350, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'loan.account.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'loan-accounts');

CREATE INDEX ix_loan_account_branch_disbursed ON sn_business.loan_account (branch_id, disbursed_on);
CREATE INDEX ix_loan_account_branch_closed    ON sn_business.loan_account (branch_id, closed_on);

CREATE INDEX ix_loan_account_branch_disbursed ON sn_group.loan_account (branch_id, disbursed_on);
CREATE INDEX ix_loan_account_branch_closed    ON sn_group.loan_account (branch_id, closed_on);
```

Action seeds (`sn_core.permission`, `sn_core.role_permission`): `loan.account.view`, `loan.account.export`, both seeded in `V21` above and registered in `LoanAccountPermissions`.

Data from legacy: N/A — `T-21` is a read-only query and export screen over the existing ledger tables (`loan_account`, `loan_installment`, `loan_charge`, `loan_receipt`, `loan_allocation`, `loan_status_history`), which are populated at cut-over by `T-13` / `T-14`.

## 6. Domain / DTOs

No new JPA entities. Cross-module read ports stay inside `ledger` (`sharedModulesDoNotUseLoanTypes` ArchUnit rule).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `LoanAccountPermissions` | `ledger.accounts` | New | `@PermissionDef` constants `LOAN_ACCOUNT_VIEW = "loan.account.view"` (`SCREEN`, `BOTH`, 530, `scopeApplies = true`), `LOAN_ACCOUNT_EXPORT = "loan.account.export"` (`BUTTON`, parent `LOAN_ACCOUNT_VIEW`, `BOTH`, 531, `scopeApplies = false`) |
| `BorrowerDirectoryPort`, `BorrowerInfo` | `ledger.posting` | New | SPI port resolving rich borrower fields (`BorrowerInfo(id, customerNumber, name, phone)`) and `Set<Long> matchingIds(LoanType, String q)` |
| `CustomerBorrowerDirectoryAdapter` | `business.customers` | New | Implements `BorrowerDirectoryPort` for `LoanType.BUSINESS` via `sn_business.customer`; returns empty map/set for `GROUP` until `T-41` |
| `LoanHolderPort`, `LoanHolder` | `ledger.posting` | New | SPI port resolving `Map<Long, LoanHolder> currentHoldersOf(LoanType, Collection<Long> loanIds, LocalDate onDate)` (`LoanHolder(agentUserId, agentName)`) |
| `BusinessLoanHolderAdapter` | `business.agents` | New | Implements `LoanHolderPort` for `LoanType.BUSINESS` via `AgentLoanAssignment` + `StaffReadService`; returns `Map.of()` for `GROUP` until `T-42` |
| `LoanTypeOwnership`, `CompositeLoanOwnership`, `BusinessLoanOwnership`, `LoanOwnership` | `ledger.posting` / `business.agents` | Changed | Add `Set<Long> heldLoanIds(LoanType, Long userId, LocalDate onDate)` (default empty for `GROUP` until `T-42`) for SQL `OWN` pagination |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | Add `findAll(Specification, Pageable)` (`JpaSpecificationExecutor`), batch `IN :loanIds` balance projections (`loanId, dueDate, balance`), and receipt sum grouped by `loanId` (`@NoRepositoryBean` + concrete repositories) |
| `LoanAccountsQueryService`, `LoanStatementQueryService` | `ledger.accounts` | New | Paged SQL list + batch balance hydration (`page <= 100`, export `<= 5,000` in 500-loan chunks); single-loan full statement assembly |
| `LoanAccountExportService`, `SpreadsheetSanitizer` | `ledger.accounts.export` | New | Apache POI (`XSSFWorkbook`) and OpenPDF generators for Loan Accounts list and Loan Statement; zero `float`/`double` fields; formula-injection escaping |
| `LoanAccountController` | `ledger.accounts.api` | New | REST controller at `/api/loans` |
| `LoanAccountRow`, `LoanFilterOptionsDto` | `ledger.accounts.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `productId`, `productName`, `agentUserId`, `agentName`, `principal`, `interestRate`, `rateBasis`, `tenureMonths`, `repaymentFrequency`, `instalmentAmount`, `disbursedOn`, `endDate`, `closedOn`, `status`, `instalmentOutstanding`, `overdueAmount`, `penaltyOutstanding`, `chargesOutstanding`, `totalOutstanding`, `totalCollected`, `dpd` |
| `LoanStatementResponse` (+ nested `Summary`, `ScheduleRow`, `ReceiptRow`, `AllocationRow`, `ChargeRow`, `StatusHistoryRow`) | `ledger.accounts.api` | New | Complete single-loan summary, schedule rows, receipts + reversals + allocations, charges + waivers/rebates/write-offs, and status history |

## 7. Endpoints

Base path `/api/loans`. All endpoints derive workspace `LoanType` and data scope from `CurrentUser`, never from parameters.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans` | `loan.account.view` (scoped `ALL`/`BRANCH`/`OWN`) | `?q=&branchId=&statuses=&productId=&disbursedFrom=&disbursedTo=&closedFrom=&closedTo=&page=&size=&sort=` | `200 Page<LoanAccountRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 `FORBIDDEN` |
| GET | `/api/loans/filter-options` | `loan.account.view` | `—` | `200 LoanFilterOptionsDto` (`products[]`, `statuses[]`) | 403 `FORBIDDEN` |
| GET | `/api/loans/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF&q=&branchId=&statuses=&productId=&disbursedFrom=&disbursedTo=&closedFrom=&closedTo=&sort=` | `200 byte[]` (`.xlsx` or `.pdf`, `Cache-Control: no-store`) | 400 `INVALID_FILTER` / `EXPORT_LIMIT_EXCEEDED` (`> 5000`), 403 `FORBIDDEN` |
| GET | `/api/loans/{loanId}/statement` | `loan.account.view` (scoped) | `—` | `200 LoanStatementResponse` | 403 `FORBIDDEN`, 404 `NOT_FOUND` (missing or out of scope) |
| GET | `/api/loans/{loanId}/statement/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF` | `200 byte[]` (`.xlsx` or `.pdf`, `Cache-Control: no-store`) | 400 `INVALID_FILTER`, 403 `FORBIDDEN`, 404 `NOT_FOUND` |

> **Path collision note:** Existing endpoints already live under `/api/loans/by-number`, `/api/loans/quote`, `/api/loans/{loanId}/dues`, `/api/loans/{loanId}/receipts`, `/api/loans/{loanId}/penalties`, and `/api/loans/{loanId}/status`. None conflict with `/api/loans`, `/api/loans/filter-options`, `/api/loans/export`, `/api/loans/{loanId}/statement`, or `/api/loans/{loanId}/statement/export`.

## 8. Service logic

1. **Resolve scope & branches:**
   - Read `ScopeFilter viewScope = loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW)` (for export endpoints, also checked inside service so a role with `loan.account.export` without `loan.account.view` fails cleanly with `403 FORBIDDEN`).
   - If `branchId != null`: call `viewScope.assertBranch(branchId)` (403 `FORBIDDEN` if outside allowed branches) and narrow SQL `branch_id` filter to `{branchId}`; else `ALL` allows any branch, `BRANCH`/`OWN` restrict to `viewScope.branchIds()`.
   - If `viewScope.isOwn()`: fetch `Set<Long> heldIds = loanOwnership.heldLoanIds(loanType, user.userId(), today)`; if empty → return empty `Page` (list) / empty export immediately without querying balances.
2. **List query & batch hydration (`LoanAccountsQueryService.page`):** `@Transactional(readOnly = true)`:
   - Validate `statuses`, `productId` (if set, `ProductCatalog` must contain it for `loanType`), `disbursedFrom <= disbursedTo`, `closedFrom <= closedTo`, `q` (trimmed: length 1 or > 60 → 400 `INVALID_FILTER`), `page >= 0`, `1 <= size <= 100`, allowlisted `sort`.
   - When `q` has length `>= 2`: resolve `Set<Long> matchingBorrowers = borrowerDirectoryPort.matchingIds(loanType, q)` and combine `(LOWER(loanNumber) LIKE %q% OR borrowerId IN matchingBorrowers)` in the SQL JPA `Specification`.
   - Execute paged SQL query (`COUNT` + `LIMIT/OFFSET` on `LoanAccountRepository.findAll(spec, sortedPageable)`).
   - For the returned page (`<= 100` `loanIds`), run 5 batch queries (`IN :loanIds`):
     1. Non-`PAID` `loan_installment` balance projections `(loanId, dueDate, amountDue - paidAmount)` → compute `instalmentOutstanding`, `overdueAmount` (`dueDate < today`), and `dpd` (`LoanStatusEvaluator`);
     2. Non-reversed positive `loan_charge` rows + summed `loan_allocation` by `chargeId` → compute `penaltyOutstanding` & `chargesOutstanding`;
     3. Net `POSTED` receipt sums `SUM(amount)` grouped by `loanId` → `totalCollected`;
     4. `BorrowerDirectoryPort.infoOf` + `BranchReadService.namesOf` + product names from `ProductCatalog`;
     5. `LoanHolderPort.currentHoldersOf(loanType, loanIds, today)` → `agentUserId`, `agentName`.
   - Map each row to `LoanAccountRow` preserving SQL page order.
3. **List export (`LoanAccountExportService.exportList`):** `@Transactional(readOnly = true)`:
   - Execute SQL `COUNT` using the same `Specification`. If `total > 5_000` → throw `RuleViolationException("EXPORT_LIMIT_EXCEEDED", "Narrow filters to export at most 5,000 loans")`.
   - Fetch sorted matching `LoanAccountBase` rows in chunks of `500`, run the same 5 batch queries per chunk, and stream into Apache POI (`XSSFWorkbook`) or OpenPDF (`A4` landscape).
4. **Loan statement (`LoanStatementQueryService.statement`):** `@Transactional(readOnly = true)`:
   - Load `LoanAccountBase loan = repos.accounts().findById(loanId)` (else `404`).
   - Enforce scope: `loanScopeGuard.assertLoanInScope(viewScope, loanType, loan, AppTime.today(clock))` (`404` when out of scope).
   - Load in 6 queries for this single `loanId`:
     1. `loan_installment` ordered `seqNo ASC`;
     2. `loan_charge` ordered `chargedOn ASC, id ASC`;
     3. `loan_receipt` ordered `receiptDate DESC, id DESC`;
     4. `loan_allocation` for all receipts / charges of this loan (`findByReceiptIdIn` / `findByChargeIdIn`);
     5. `loan_status_history` ordered `changedAt DESC, id DESC`;
     6. Resolve borrower (`BorrowerDirectoryPort`), branch (`BranchReadService`), product (`ProductCatalog`), current holder (`LoanHolderPort`), staff display names (`StaffReadService`), and `PAYMENT_MODE` labels (`LookupService`).
   - Build exact summary totals, schedule `derivedStatus` (`PAID`, `PARTLY_PAID`, `OVERDUE`, `DUE`, `PENDING`), `REVERSED` receipt tagging via `reversedReceiptIds`, allocation breakdowns per receipt, `WAIVED` charge tagging via `reversedChargeIds`, and status history.
   - `exportStatement` calls `statement(...)` and renders the `.xlsx` (3 sheets) or `.pdf` (`A4` portrait).

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/accounts/LoanAccountsPage.tsx`, `LoanAccountCard.tsx`, `LoanAccountsTable.tsx`, `LoanStatementPage.tsx`, `StatementScheduleTab.tsx`, `StatementReceiptsTab.tsx`, `StatementChargesTab.tsx`, `StatementStatusTab.tsx`, `loanAccountsApi.ts`, `frontend/src/shared/i18n/en/loans.json` |
| Route + required action | `/app/loans` (`loan.account.view`, `fallbackLanding: true`) and `/app/loans/:loanId` (`loan.account.view`) in `appRoutes.ts` & `routes.tsx` |
| Menu entry | `loan-accounts` top-level `ITEM` (`label: 'Loan Accounts'`, `icon: 'document'`, `loan_type: 'BOTH'`, `sort_order: 350`, `phone_bar_allowed: 0`, `V21`) |
| Replaces legacy screens | `LoanSummaryPage.jsx`, `LoanSummaryFilterModal.jsx`, `ViewFullLoanDetailsModal.jsx` (collection sheet & loan summary parts) |

Screen behaviour:
- **Loan Accounts (`/app/loans`):** `FilterBar` (`T-25`) with `q` (search), `branchId` (hidden for `OWN` / single branch via `useMyBranches`), `statuses` (multi-select), `productId` (from `/api/loans/filter-options`), `disbursedFrom/To`, `closedFrom/To`. Desktop `Table` (`>= md`) + mobile `LoanAccountCard` (`< md`); **Export Excel** & **Export PDF** menu/buttons inside `<Can action="loan.account.export">` downloading via authenticated axios `blob` request; clicking any row/card opens `/app/loans/:loanId`.
- **Loan Statement (`/app/loans/:loanId`):** Back link to `/app/loans`, summary KPI cards (`Principal & Receivable`, `Total Collected`, `Overdue & Penalties`, `Total Outstanding`), contextual buttons gated by `<Can>`: **Collect** (`/app/collection/receipt?loanNumber=...`, `collection.record`, open loans only), **Penalties** (`/app/penalties?loanId=...`, `penalty.view`), **Loan Status** (`/app/loans/status?loanId=...`, `loan.status.view`), and **Export Excel** / **Export PDF** (`loan.account.export`). Four tabs (**Schedule** with `All / Unpaid / Overdue` filter chips, **Receipts** with expandable allocations & `/app/receipts/:id` links, **Charges & Adjustments**, **Status History**). All amounts/dates use `shared/format` (`formatMoney`, `formatDate`).

## 10. Edge cases

- `GROUP` workspace before `T-41` (`member`) & `T-42` (`centre_agent`) exist:
  - `ALL` and `BRANCH` list & statement work cleanly on `sn_group` loans: `borrowerName`, `borrowerNumber`, `borrowerPhone`, and `agentName` return `null` (rendered as `—` in UI/PDF/Excel), `q` matches `loanNumber` only.
  - `OWN` fails closed cleanly (`GET /api/loans` returns empty page; `GET /api/loans/{loanId}/statement` returns `404`).
- Loan with `T-38` reversed receipt: original receipt shows `derivedStatus = REVERSED`; reversing row shows negative `amount` and `reversal = true`; `totalCollected` reflects the net; reopened instalment/charge balances are immediately restored in both list and statement.
- Loan with `MONTHLY_FLAT` penalty (`installment_id IS NULL`), `BOUNCE` charge, `WAIVER`, `REBATE`, or `WRITE_OFF`: every charge renders cleanly in the `Charges & Adjustments` tab & export sheet with `installmentSeqNo = null` (`—`), never dropped like legacy `CollectionSheetRowDTO`.
- Loan closed (`CLOSED` / `FORECLOSED` / `WRITTEN_OFF`): `dpd = 0`, `totalOutstanding = 0.00` (if zeroed by payment/write-off/foreclosure), `closedOn` populated; `Collect` quick action hidden on `/app/loans/:loanId`.
- Branch outside caller's `BRANCH`/`OWN` scope passed as `?branchId=` → `403 FORBIDDEN`; statement/export requested for a loan outside scope or in the other workspace schema → `404 NOT_FOUND`.
- User holds `loan.account.export` without `loan.account.view` → service still checks `loan.account.view` scope (`403 FORBIDDEN`), never leaking unscoped exports.
- Export exceeding `5,000` filtered loans → `400 EXPORT_LIMIT_EXCEEDED`; client shows notification banner without hanging.
- Loan numbers with slashes (`BR01/26-27/000012`) → slash replaced with `-` in `Content-Disposition` filename.
- Free-text `reason` / `reference` / `borrowerName` starting with `=`, `+`, `-`, or `@` → prefixed with `'` inside Excel text cells to prevent CSV/formula injection.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LoanAccountsValidationTest` | Invalid `status` / `format` / `sort`, `disbursedFrom > disbursedTo`, `closedFrom > closedTo`, `q` length `1`, `size` `< 1` or `> 100` → `400 INVALID_FILTER` / `INVALID_PAGE_SIZE` |
| U2 | `LoanStatementAssemblyTest` | Combines schedule (`PAID`, `PARTLY_PAID`, `OVERDUE`, `DUE`, `PENDING`), multiple receipts + `T-38` reversal (`REVERSED` original + negative mirror), unlinked `MONTHLY_FLAT` penalty, `WAIVER`, `BOUNCE`, and `WRITE_OFF` → exact totals (`overdueAmount`, `dueTodayAmount`, `instalmentOutstanding`, `penaltyOutstanding`, `totalCollected`, `totalOutstanding`, `dpd`) |
| U3 | `SpreadsheetSanitizerTest` | Strings starting with `=`, `+`, `-`, `@` are escaped with leading `'` in Excel export; filenames replace `/` with `-` |

**Backend integration (Testcontainers)**: including a 403/401 check per endpoint
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `sn_core.permission` contains `loan.account.view` & `loan.account.export`; `ADMIN` holds both `ALL`; `sn_core.menu_item` contains `loan-accounts` (`sort_order = 350`, `/app/loans`); `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/loans` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `loan.account.view` (`ALL`/`BRANCH`/`OWN`) | `ALL` sees all branches; `BRANCH` sees only assigned branches and gets `403` for another `branchId`; `OWN` sees only loans held via `T-36` on `today` (cover ending yesterday excluded, active cover today included) |
| I3 | `GET /api/loans` math, filters (`statuses`, `disbursedFrom/To`, `closedFrom/To`, `productId`, `q`), sorting | `loan.account.view` | Filters match DB accurately; `q` finds by `loanNumber`, `customer.name`, `customer.phone`, `customer.customerNumber`; row `overdueAmount`, `penaltyOutstanding`, `totalOutstanding`, `totalCollected`, `dpd`, `closedOn` match ledger tables |
| I4 | `GET /api/loans/{loanId}/statement` (active loan with partial receipt + reversal + unlinked penalty + waiver, and closed/written-off loan) | `loan.account.view` | Returns full `summary`, `schedule[]`, `receipts[]` (`allocations[]`, `REVERSED` tag, negative reversal row), `charges[]` (including unlinked `MONTHLY_FLAT` & `WAIVER`), and `statusHistory[]`; closed loan has `dpd = 0`, `closedOn != null` |
| I5 | `GET /api/loans/{loanId}/statement` & `/statement/export` scope isolation | `loan.account.view` + `loan.account.export` (`BRANCH` / `OWN`) | Out-of-scope branch, unheld `OWN` loan, or loan in opposite workspace schema returns `404` |
| I6 | `GET /api/loans/export` & `/statement/export` (`format=XLSX` & `PDF`) | `loan.account.view` + `loan.account.export` | Valid `.xlsx` (parsed with `XSSFWorkbook`: exact numeric values, 3 statement tabs, sanitized strings) and valid `.pdf` (`%PDF-` header, non-empty bytes, sanitized filename without `/`); `> 5000` limit threshold enforced (unit/mocked count or config override in IT) → `400 EXPORT_LIMIT_EXCEEDED` |
| I7 | `GROUP` workspace queries | `loan.account.view` (`BRANCH` vs `OWN`) | `BRANCH` lists `sn_group` loans and opens statement with `borrowerName = null`, `agentName = null`, `q` matching `loanNumber` only; `OWN` returns empty list and `404` on statement |
| I8 | Security checks across all 5 endpoints | no token / missing `loan.account.view` / missing `loan.account.export` / export-without-view | `401` without token; `403` when missing required permission (including holding `loan.account.export` without `loan.account.view`) |
| I9 | `ArchitectureTest` | — | Passes (`ledger` does not depend on `business`/`group`; zero `float`/`double` fields; all controller methods `@PreAuthorize`) |

**Playwright (`frontend/e2e/T-21-loan-accounts-statement.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `loan.account.view` + `loan.account.export` (`ALL`) | Open **Loan Accounts** from menu at desktop (`1280×800`) | `FilterBar` + Loans table rendered with ₹ amounts, `dd-MM-yyyy` dates, DPD, and status chips |
| P2 | same | Filter by Search `q`, Status (`OVERDUE`, `CLOSED`), Branch, Product, Disbursed & Closed dates; reset filters | API query params updated cleanly; URL preserves filters |
| P3 | same | Click **Export Excel** and **Export PDF** on Loan Accounts list | Authenticated blob download requests sent to `/api/loans/export?format=XLSX|PDF` with active filters |
| P4 | same | Click a loan row → `/app/loans/:loanId` **Loan Statement**; switch Schedule (`Overdue` chip), Receipts (expand allocation row + verify link to `/app/receipts/:id`), Charges, Status History tabs; click **Export PDF** | Header summary KPIs + all 4 tabs render exact data; Export PDF hits `/api/loans/:loanId/statement/export?format=PDF` |
| P5 | `loan.account.view` only (no `loan.account.export`, no `collection.record`, no `penalty.view`) | Open Loan Accounts & Loan Statement | **Export**, **Collect**, **Penalties**, and **Loan Status** buttons are hidden (`<Can>`) |
| P6 | `loan.account.view` (`OWN` scope) | Open `/app/loans` and `/app/loans/:loanId` at **phone viewport (`390×844`)** | `LoanAccountCard` stack rendered (no desktop table); Branch filter hidden; tapping card opens mobile Statement layout cleanly |
| P7 | no `loan.account.view` | Navigate to `/app/loans` or `/app/loans/1` | Redirected to `/unauthorized` (`RequireAction`) |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Download and open exported `.xlsx` (Excel / LibreOffice) and `.pdf` (Acrobat / Chrome PDF) on a real `BUSINESS` loan with `₹` amounts, multiple receipts, reversals, and penalties | `₹` renders cleanly without tofu boxes, Indian comma formatting matches UI, Excel numbers sum cleanly as numeric cells, no clipped table columns in A4 PDF |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the `V21` row from `sn_core.flyway_schema_history`):
```sql
DROP INDEX ix_loan_account_branch_closed    ON sn_group.loan_account;
DROP INDEX ix_loan_account_branch_disbursed ON sn_group.loan_account;
DROP INDEX ix_loan_account_branch_closed    ON sn_business.loan_account;
DROP INDEX ix_loan_account_branch_disbursed ON sn_business.loan_account;

DELETE FROM sn_core.role_phone_bar
 WHERE menu_item_id IN (SELECT id FROM sn_core.menu_item WHERE item_key = 'loan-accounts');
DELETE FROM sn_core.menu_item WHERE item_key = 'loan-accounts';
DELETE rp FROM sn_core.role_permission rp
  JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('loan.account.export', 'loan.account.view');
DELETE FROM sn_core.permission WHERE code IN ('loan.account.export', 'loan.account.view');
```
Data impact: none (no money tables or customer data modified).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `sn_core.menu_item`, `permission`, and `loan_account` indexes
- [ ] `docs/base/api.md`: the 5 `/api/loans*` endpoints in this ticket
- [ ] `docs/base/screens.md`: Loan Accounts (`/app/loans`) & Loan Statement (`/app/loans/:loanId`)
- [ ] `docs/base/features.md`: J1, J2 → `T-21`
- [ ] `docs/architecture.md` §4: `BorrowerDirectoryPort`, `LoanHolderPort`, and Excel/PDF export dependencies
- [ ] `docs/KNOWN_GAPS.md`: any non-blocking gaps discovered at build

## 14. Assumptions
1. Both dependencies (`T-08`, `T-25`) are `MERGED` on `main`/`develop`.
2. Adding Apache POI (`org.apache.poi:poi-ooxml`) and OpenPDF (`com.github.librepdf:openpdf`, LGPL/MPL — avoiding AGPL iText) in `T-21` is approved so `T-21` can deliver Excel & PDF exports immediately (`order-of-work.md` C6), ahead of `T-26` (`L5` company-branded scheduled/bulk reports).
3. `loan_account` holds only disbursed loans; rejected/in-flight applications remain in `T-19` Loan Pipeline (Open Question 1 below confirms excluding rejected applications from Loan Accounts).
4. In `GROUP` workspace, `ALL` and `BRANCH` scopes work cleanly with nullable `borrowerName`/`borrowerNumber`/`agentName` until `T-41`/`T-42` add group directory/centre implementations; `OWN` fails closed (`[]`/`404`).
5. Maximum synchronous list export size is `5,000` rows (`400 EXPORT_LIMIT_EXCEEDED` above); full portfolio / scheduled bulk exports go through `T-26` on the read replica (`A3`).
6. Migration is drafted as `V21`; builder renumbers at `/build` time if `T-37`, `T-12`, `T-34`, or `T-20` merges first.

## 15. Open questions

1. **Rejected pipeline applications (`MemberLoanController` legacy vs disbursed `loan_account`):** Legacy Group `LoanSummaryPage` excluded `APPLIED` but showed `REJECTED` applications alongside `ACTIVE`/`CLOSED` loans. Because our schema separates `loan_application` (`T-19` Pipeline) from disbursed `loan_account` (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`), should Loan Accounts list **disbursed loans only** (leaving `REJECTED` applications inside `T-19` Pipeline's Rejected tab)?
   *Suggestion:* disbursed `loan_account` only — keeps money tables clean and prevents Pipeline duplication.
2. **Who besides `ADMIN` should receive `loan.account.view` / `loan.account.export` by default?** Following repo convention (`V12`, `V15`, `V18`, `V20`), `V21` seeds `ADMIN` only, letting admins grant `loan.account.view` (scoped `BRANCH` or `OWN`) and `loan.account.export` to Branch Manager / Agent / Back Office roles via the Roles screen (`T-24`). Confirm no extra role migration seed is needed.
   *Suggestion:* seed `ADMIN` only (admins configure other roles on `T-24`).
3. **Should `T-21` log statement/list downloads in `sn_core.report_download_log` (`J9`), or leave `report_download_log` to `T-26`?** Note `sn_core.report_download_log` does not exist on `develop` yet (`T-26` creates it in batch C8).
   *Suggestion:* defer `report_download_log` to `T-26` so `T-21` stays independent of `T-26` with zero schema overlap.
4. **Menu placement & phone bottom bar eligibility (`T-06`):** `V21` puts **Loan Accounts** at top level (`sort_order = 350`, right above `Collection`) with `phone_bar_allowed = 0` (since field agents primarily use **Collection** `T-20` on phones, though they can still open **Loan Accounts** via the More drawer if granted `loan.account.view`). Confirm top-level placement vs under `Collection`, and `phone_bar_allowed = 0`.
   *Suggestion:* top-level item (`sort_order = 350`, `phone_bar_allowed = 0`).
5. **PDF branding header before `T-26` (`L5`):** Confirm whether "Shreenidhi Finance" text header + workspace + IST timestamp + clean bordered A4 tables suffices for `T-21` (with custom logo/letterhead added later in a shared exporter during `T-26`).
   *Suggestion:* clean text header + IST timestamp in `T-21`, shared logo/letterhead branding added in `T-26`.
