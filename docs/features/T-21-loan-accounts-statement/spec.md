# T-21 — Loan Accounts List and Loan Statement

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans |
| Loan type | Both (`BUSINESS`, `GROUP`) |
| Branch | `feature/T-21-loan-accounts-statement` (from `develop`) |
| PR | — |
| Depends on | `T-08` (#50), `T-10` (#56), `T-11` (#66), `T-12` (#77), `T-25` (#61), `T-33` (#68), `T-36` (#59), `T-38` (#73) (all MERGED) · decisions: `D-01`–`D-03`, `D-06`, `D-12`, `A1`, `A2`, `A3` (deferred exception noted in Open Question 8), `A6`, `Q8a` (all DECIDED) |
| Approved by / date | |

## 1. Requirement

Staff across office roles (Admin, Branch Manager, Back Office) and field agents need one shared **Loan Accounts** screen and **Loan Statement** view across both `BUSINESS` and `GROUP` workspaces:
- **Loan Accounts list (`/app/loans`):** searchable, filterable, sortable, paged table (with responsive phone cards) of all disbursed loan accounts (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`) showing live outstanding, overdue, penalty due, DPD, closed date, and status — plus **Excel (`.xlsx`)** and **PDF (`.pdf`)** export of the filtered list.
- **Loan Statement (`/app/loans/:loanId`):** full statement for a single loan structured into five sections — **Summary** (header terms & totals), **Repayment Schedule** (`loan_installment`), **Receipts & Reversals** (`loan_receipt` with `loan_allocation` splits), **Charges & Adjustments** (`loan_charge`), and **Status History** (`loan_status_history`) — plus one-click **Excel** and **PDF** download and permission-gated links to Record Receipt (`T-08`), Penalties (`T-10`), Receipt detail (`T-08`/`T-38`), and Loan Status / Write-off (`T-11`).

Users: office staff (desktop web) and field agents (browser / Capacitor APK) holding `loan.account.view`, gated per role data scope (`ALL` / `BRANCH` / `OWN`). Export actions are gated by `loan.account.export`.

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP`; interest is flat 30/360 (`360`-day year); balances change only via the ledger posting service (`T-08`, `T-10`, `T-11`, `T-12`, `T-38`).

1. **Workspace isolation from login only (`CurrentUser.loanType()`).** Queries read either `sn_business` or `sn_group` strictly from `CurrentUser.loanType()` (`LedgerRepositories.forType(loanType)`). If `user.loanType() == null`, fail immediately with `403 FORBIDDEN` (`"Active workspace is required"`), matching existing controllers (`ReceiptController`, `LoanStatusQueryService`, `ForeclosureSupport`). No endpoint accepts a `loanType` or `roleName` parameter.
2. **Data scope (`loan.account.view`).** Resolved via `LoanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW)`:
   - `ALL`: all disbursed loans in the active workspace schema; optional `branchId` narrows results.
   - `BRANCH`: only loans whose `branch_id` is in `CurrentUser.branchIds()` (empty `branchIds()` → empty result). Passing a `branchId` outside `branchIds()` → `403 FORBIDDEN`.
   - `OWN`: only loans currently held by `CurrentUser.userId()` on `today = AppTime.today(clock)` via `LoanOwnership.heldLoanIds(loanType, userId, today)` **and** whose `branch_id` is in `CurrentUser.branchIds()`. Passing a `branchId` outside `branchIds()` → `403 FORBIDDEN`. The exact same `OWN` rule (`holds && scope.allowsBranch(loan.getBranchId())`) is enforced identically in **both** the `/api/loans` list and `/api/loans/{loanId}/statement` (so a loan can never be listed yet return 404, or omitted from the list yet open on `/statement`). In `GROUP` workspace before `T-42` centres exist, `LoanOwnership.heldLoanIds(...)` returns empty (`Set.of()`, failing closed). On `/api/loans/{loanId}/statement` and `/statement/export`, any missing or out-of-scope loan returns `404 NOT_FOUND` (consistent with `LoanScopeGuard`).
   - *(Open Question 6 — `OWNER DECISION PENDING`: confirm `OWN` sees currently held open loans only, as `CoverEndWorker.java:53-57` ends assignments when loans close.)*
3. **Export permission (`loan.account.export`).** `GET /api/loans/export` and `GET /api/loans/{loanId}/statement/export` require `loan.account.export` (`@PreAuthorize`) **and** resolve `loan.account.view` data scope (`LoanScopeGuard.resolveScope(user, LOAN_ACCOUNT_VIEW)`): if the caller lacks `loan.account.view` (throws `403 FORBIDDEN`), passes an out-of-scope `branchId` (`403 FORBIDDEN`), or targets an out-of-scope loan on statement export (`404 NOT_FOUND`), the export is denied.
4. **Disbursed loans only.** `loan_account` contains only disbursed loans (`LoanStatus`: `ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`). Pipeline applications (`IN_PROGRESS`, `APPROVED`, `REJECTED`) live in Loan Pipeline (`T-19`) and are never queried here (`Open Question 1`). Default `statuses` filter = all 6 `LoanStatus` values.
5. **Authoritative live figures (today = `AppTime.today(clock)`).**
   - `cached_outstanding` is used **only** for sorting when `sort=cachedOutstanding,...` is requested; all displayed and exported monetary figures reuse `PostingSupport.loadOpenCharges(repos, loanId)` (`PostingSupport.java:86-133`), `PostingSupport.computeCurrentDues(repos, loanId, today)` (`PostingSupport.java:135-140`), `DuesCalculator.compute(openInstallments, openCharges, today)` (`DuesCalculator.java:27-93`), and `LoanStatusEvaluator.dpd(instalments, today)` (`LoanStatusEvaluator.java:30-45`). List queries use a new batch variant `PostingSupport.loadOpenChargesByLoan(repos, loanIds)` (no N+1) shared with `T-20`.
   - *Reconciliation vs drift SQL (`LoanStatusJob.java:83-107`):* `LoanStatusJob` checks `POSTED` receipt allocations minus child `reverses_charge_id` waivers, whereas `PostingSupport.loadOpenCharges` excludes reversed charge IDs and sums allocations on the remaining active charges. `T-21` uses `PostingSupport.loadOpenCharges` (authoritative posting math; all receipts are written `POSTED` per `KNOWN_GAPS #20` resolved).
   - **Open loans (`ACTIVE`, `OVERDUE`, `NPA`):**
     - `instalmentPaid` = sum of `paid_amount` across all `loan_installment` rows of the loan.
     - `instalmentOutstanding` = `dues.instalmentOutstanding()`.
     - `overdueAmount` = sum of `(amount_due - paid_amount)` over `dues.instalments()` with `dueDate < today`.
     - `dueTodayAmount` = sum of `(amount_due - paid_amount)` over `dues.instalments()` with `dueDate == today`.
     - `dpd` = `LoanStatusEvaluator.dpd(dues.instalments(), today)`.
     - **Charge totals grouped by `loan_charge.charge_type` via `charge_id` (not `allocation.kind`):** Because `DuesCalculator.plan` (`DuesCalculator.java:121-123`) tags allocations to `BOUNCE` charges with `AllocationKind.PENALTY`, `penaltyPaid`, `bouncePaid`, and `feePaid` MUST sum `loan_allocation.amount` joined/mapped via `charge_id` to `loan_charge.charge_type`:
       - `penaltyCharged` = `SUM(c.amount)` for `c.charge_type = PENALTY` (`amount > 0`), `penaltyPaid` = `SUM(al.amount)` on those `PENALTY` charges, `penaltyWaived` = `SUM(ABS(w.amount))` for `w.charge_type = WAIVER`, `penaltyOutstanding` = sum of open `ChargeBalance.balance()` where `chargeType == PENALTY`.
       - `bounceCharged` / `bouncePaid` / `bounceOutstanding` = same formula on `ChargeType.BOUNCE`.
       - `feeCharged` / `feePaid` / `feeOutstanding` = same formula on `ChargeType IN (PROCESSING_FEE, OTHER_FEE)`.
       - `chargesOutstanding` = `penaltyOutstanding + bounceOutstanding + feeOutstanding` (`= dues.chargesDue()`).
     - `totalOutstanding` = `instalmentOutstanding + chargesOutstanding` (`= dues.maxCollectible()`).
     - `pastTenure` = `today.isAfter(loan.getEndDate())`.
   - **Terminal loans (`CLOSED`, `FORECLOSED`, `WRITTEN_OFF`):**
     - *Why special handling is required:* `WriteOffService` (`ledger/status/WriteOffService.java:120-160`) adds a negative `WRITE_OFF` charge (`reverses_charge_id = NULL`) and sets `cached_outstanding = 0` without updating `loan_installment.paid_amount` or positive `loan_charge` rows; `PostingService.postSettlement` (`ledger/posting/PostingService.java:461-476`, `T-12`) leaves the withheld rebate balance on `loan_installment` rows and books a negative `REBATE` charge (`reverses_charge_id = NULL`), clearing `cached_outstanding = 0`.
     - Therefore, for any terminal loan (`CLOSED`, `FORECLOSED`, `WRITTEN_OFF`), borrower-collectible balances are forced to zero:
       - `dpd = 0`, `pastTenure = false`, `overdueAmount = 0.00`, `dueTodayAmount = 0.00`,
       - `instalmentOutstanding = 0.00`, `penaltyOutstanding = 0.00`, `bounceOutstanding = 0.00`, `feeOutstanding = 0.00`, `chargesOutstanding = 0.00`, `totalOutstanding = 0.00`.
     - Settled adjustment amounts are computed and displayed **separately**:
       - `totalRebated` = `SUM(ABS(c.amount))` for `c.charge_type = REBATE`,
       - `totalWrittenOff` = `SUM(ABS(c.amount))` for `c.charge_type = WRITE_OFF`,
       - `penaltyWaived` = `SUM(ABS(c.amount))` for `c.charge_type = WAIVER`.
     - *(Open Question 7 — `OWNER DECISION PENDING`: confirm showing `0.00` outstanding on `WRITTEN_OFF`/`FORECLOSED` loans with `totalWrittenOff`/`totalRebated` displayed separately.)*
   - **All statuses:**
     - `totalCollected` = `SUM(r.amount)` over all `POSTED` `loan_receipt` rows for the loan (negative `T-38` reversal receipts reduce `totalCollected` automatically).
6. **Loan Accounts list filters, search (`q`), and sort (`GET /api/loans`).**
   - `statuses`: optional comma-separated or repeatable `LoanStatus` values; unknown value → `400 INVALID_FILTER`.
   - `branchId`: optional `Long`; validated against `scope.assertBranch(branchId)` → `403 FORBIDDEN`.
   - `productId`: optional `Long`; if non-null, validated against `ProductCatalog.termsOf(productId)` belonging to `user.loanType()`, else `400 INVALID_FILTER`.
   - `disbursedFrom`, `disbursedTo`: optional `LocalDate` on `disbursed_on`; `disbursedFrom > disbursedTo` → `400 INVALID_FILTER`.
   - `closedFrom`, `closedTo`: optional `LocalDate` on `closed_on`; `closedFrom > closedTo` → `400 INVALID_FILTER`.
   - `q`: optional search string, trimmed; length `1` or `> 60` → `400 INVALID_FILTER`; length `>= 2` matches `LOWER(loan_number) LIKE %q%` **or** `borrower_id IN BorrowerNamePort.matchingIds(loanType, q)` (`BUSINESS`: matches `customer.name`, `customer.phone`, `customer.customer_number`; `GROUP` before `T-41`: returns `Set.of()`, matching `loan_number` only).
   - `page` (default `0`, `>= 0`) and `size` (default `20`, `1..100`, else `400 INVALID_PAGE_SIZE`).
   - `sort`: allowlisted properties `disbursedOn,desc` (default, tie-break `id,desc`), `loanNumber,asc|desc`, `principal,desc|asc`, `cachedOutstanding,desc|asc`, `endDate,asc|desc`, `closedOn,desc|asc`. Unsupported sort → `400 INVALID_FILTER`. Because `cached_outstanding` is nullable (`LoanAccountBase.java:105`), sorting by `cachedOutstanding` places `NULL` values **last** (`ORDER BY CASE WHEN cached_outstanding IS NULL THEN 1 ELSE 0 END ASC, cached_outstanding <dir>`).
7. **Loan Statement five sections (`GET /api/loans/{loanId}/statement`) — fixes legacy collapsed rows.**
   1. **Summary (`LoanStatementSummary`):** account metadata & terms (`loanId`, `loanNumber`, `loanType`, `branchId`, `branchName`, `productId`, `productName`, `borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `agentUserId`, `agentName`, `status`, `statusChangedAt`, `disbursedOn`, `startDate`, `endDate`, `closedOn`, `tenureMonths`, `repaymentFrequency`, `interestRate`, `rateBasis`, `interestMethod`, `instalmentAmount`, `instalmentCount`, `dpd`, `pastTenure`) plus money summary (`principal`, `totalInterest`, `totalReceivable`, `instalmentPaid`, `instalmentOutstanding`, `overdueAmount`, `dueTodayAmount`, `penaltyCharged`, `penaltyPaid`, `penaltyWaived`, `penaltyOutstanding`, `bounceCharged`, `bouncePaid`, `bounceOutstanding`, `feeCharged`, `feePaid`, `feeOutstanding`, `chargesOutstanding`, `totalCollected`, `totalRebated`, `totalWrittenOff`, `totalOutstanding`).
   2. **Schedule (`schedule[]`):** all `loan_installment` rows ordered `seqNo ASC` (`installmentId`, `seqNo`, `dueDate`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balance`, `status`, `derivedStatus`, `paidOn`). Stored `amountDue`, `paidAmount`, and `balance = amountDue - paidAmount` stay intact for audit transparency, and `derivedStatus` is evaluated as:
      - `balance == 0` → `PAID`
      - else `loan.status == WRITTEN_OFF` → `WRITTEN_OFF`
      - else `loan.status == FORECLOSED` → `REBATED`
      - else `paidAmount > 0` → `PARTLY_PAID`
      - else `dueDate < today` → `OVERDUE`
      - else `dueDate == today` → `DUE`
      - else → `PENDING`.
   3. **Receipts (`receipts[]`):** all `loan_receipt` rows ordered `receiptDate DESC, id DESC`, each wrapping existing `ReceiptSummary` (reusing `REVERSED` status, staff/mode labels, and `penaltyApplied`/`feeApplied`/`interestApplied`/`principalApplied`) plus `advanceApplied`, `outstandingAfter`, `reversesReceiptNumber`, `reversedByReceiptNumber`, `reversalReason`, and `List<ReceiptResponse.AllocationItem> allocations`.
   4. **Charges & Adjustments (`charges[]`):** all `loan_charge` rows ordered `chargedOn ASC, id ASC` (`chargeId`, `chargeType`, `chargedOn`, `installmentId`, `installmentSeqNo`, `periodKey`, `amount`, `paidAmount`, `balance`, `derivedStatus` (`UNPAID` | `PARTLY_PAID` | `PAID` | `WAIVED` | `CREDIT`), `reason`, `approvedByName`, `reversesChargeId`), preserving unlinked charges (`MONTHLY_FLAT` penalty, `BOUNCE`, `PROCESSING_FEE`, `WAIVER`, `REBATE`, `WRITE_OFF`).
   5. **Status History (`statusHistory[]`):** reuses `List<StatusHistoryRow>` (`ledger.status.api`) ordered `changedAt DESC, id DESC`.
8. **Excel (`.xlsx`) and PDF (`.pdf`) export rules (`GET /api/loans/export`, `GET /api/loans/{loanId}/statement/export`).**
   - `format`: `XLSX` or `PDF` (case-insensitive; any other value → `400 INVALID_FILTER`).
   - **List export cap & streaming:** `GET /api/loans/export` applies the exact same filter/scope rules as `GET /api/loans`, capped at `5,000` matching loans (`400 EXPORT_LIMIT_EXCEEDED` above). Processed in chunks of `500` loan IDs (`IN :loanIds`), written via Apache POI `SXSSFWorkbook` (100-row streaming window) with a `30 s` server request/transaction timeout guard. *(Accepted temporary exception to `A3` primary-DB rule until `T-26` adds the read replica — Open Question 8.)*
   - **Excel formatting (`.xlsx`):** Money numbers remain `BigDecimal` scale 2 `HALF_UP` throughout all domain/query computation and are converted via `doubleValue()` **only at cell write time** (zero `float`/`double` fields on any Java class so `ArchitectureTest.noFloatingPointFields` stays green; IEEE-754 double has 15 significant digits, accurate for our currency range), formatted with `#,##,##0.00`. Dates format `dd-MM-yyyy`. String cells escape spreadsheet formula injection (prefix `'` when trimmed string starts with `=`, `+`, `-`, or `@`). Loan Accounts list export includes a summary totals footer row (`Principal`, `Overdue`, `Penalty`, `Total Outstanding`, `Total Collected`). Loan Statement workbook creates 3 sheets: `Summary & Schedule`, `Receipts`, and `Charges & History`.
   - **PDF formatting (`A4` via OpenPDF `com.github.librepdf:openpdf`):** "Shreenidhi Finance" header, workspace label (`Business` / `Group`), generated IST timestamp (`dd-MM-yyyy HH:mm IST`), bundled Unicode TTF font (classpath `fonts/NotoSans-Regular.ttf` / `DejaVuSans.ttf`) so `₹` renders cleanly without tofu boxes, `A4` portrait for Loan Statement (header summary + all tables) and `A4.rotate()` landscape for Loan Accounts list (with totals footer row).
   - **Response headers:** `Content-Type` `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` or `application/pdf`; `Content-Disposition: attachment; filename="..."` with `/` / `\` / spaces replaced by `-`; `Cache-Control: no-store`.

## 3. Legacy behaviour (reference)

`BG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `FG` = `fe-gl/src`, `BM` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `FM` = `fe-main/src`. *(Rules cited from `be-gl` / `fe-gl` come from **untested** legacy group code.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Group Loan Summary lists loans across statuses (`loanStatus` filter, default excludes `APPLIED`), geo/date/keyword filters, paged DESC by `appliedDate` | `BG/controller/groupLoans/MemberLoanController.java:105-145`; `BG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:464-603`; `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/LoanSummaryPage.jsx:40-294` | Yes, moved onto `loan_account` (disbursed statuses only) for both `BUSINESS` and `GROUP` with live outstanding/overdue/DPD |
| 2 | Group Loan Summary takes `roleName` and `loanType` as request params from Redux | `BG/controller/groupLoans/MemberLoanController.java:122-123`; `BG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:484-520`; `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/LoanSummaryPage.jsx:70-71` | No: workspace & scope come solely from `CurrentUser` (`T-03`) |
| 3 | Group Loan Summary filter modal has `closedStartDate`/`closedEndDate`, geo cascade, and omits closed date from table | `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/LoanSummaryFilterModal.jsx:43-58,155-302` | Kept date range filters + `status` + `branchId` (`T-25` `FilterBar`, no cascade per `KNOWN_GAPS #2`) + added `closedOn` column |
| 4 | Group Collection Sheet (`sheet/{id}`) + summary (`Loan Amount`, `Total Payable`, `Total Due`, `Total Collected`, `Outstanding Penalty`) | `BG/controller/groupLoans/LoanCollectionSheetController.java:21-67`; `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:64-275`; `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/ViewFullLoanDetailsModal.jsx:815-1133` | Yes, unified as `/app/loans/:loanId` Loan Statement with 5 distinct sections |
| 5 | Group Collection Sheet collapses receipts & penalties onto each EMI row (`max(collectionDate)`, `findFirst()` penalty) | `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:229-273` | No: separated Schedule, Receipts (`ReceiptSummary` + allocations), and Charges so split payments, unlinked penalties, waivers, reversals, and bounces are never lost |
| 6 | Group Collection Sheet exports Excel (`XSSFWorkbook`, `safeDouble`) and PDF (**iText 5**, `com.itextpdf.text.*`); frontend PDF handler calls wrong path (`/sheet/{id}` instead of `/sheet/{id}/pdf`) | `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:3-6,283-815`; `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/ViewFullLoanDetailsModal.jsx:307-341` (`:328`) | Kept Apache POI (`SXSSFWorkbook`/`XSSFWorkbook`) + replaced AGPL iText 5 with LGPL OpenPDF; fixed PDF URL bug and added Excel/PDF export to Loan Accounts list |
| 7 | Business schedule controller only returned one summary row per application; `be-main` had **Business Loan Report** (`POST /api/reports/loan-report`) with Disbursed, Paid, Outstanding, Penalty, Overdue, Advance Paid, Status, and portfolio totals | `BM/controller/collection/LoanScheduleController.java:38-93`; `BM/controller/ReportController.java:19-30`; `BM/service/impl/ReportServiceImpl.java:22-122`; `FM/pages/LoanReportGenerator.jsx:284-287` | Schedule replaced by `loan_installment` statement; Business Loan Report's as-of-date portfolio report remains out of `T-21` scope (`J4` / `T-26`), while `T-21` list export adds a summary totals row |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Group-only `LoanSummary` & `LoanCollectionSheet`; no shared BL/GL Loan Accounts list or statement | Shared `/app/loans` and `/app/loans/:loanId` for both `BUSINESS` and `GROUP` | `architecture.md` §2 & §6, `review/05-reports.md` |
| D2 | `MemberLoanController.summary` took `roleName`/`loanType` params; `LoanCollectionSheetController` lacked `@PreAuthorize` | `@PreAuthorize("hasAuthority(...)")` on all 5 endpoints; workspace & scope from `CurrentUser` | `T-03`, `CLAUDE.md` rule 5 |
| D3 | `LoanSummary` included `REJECTED` apps and lacked live balances, DPD, `closedOn`, and export | Lists disbursed `loan_account` rows only with live `totalOutstanding`, `overdueAmount`, `penaltyOutstanding`, `dpd`, `closedOn`, and Excel/PDF export (`5,000`-row cap on primary DB until `T-26` adds read replica `A3`) | `features.md` J1, `review/05-reports.md`, `A3` |
| D4 | Collection Sheet counted future EMIs in `Total Due`, hid multiple receipts/charges per EMI, and used iText 5 + `safeDouble` | Splits `overdueAmount`, `dueTodayAmount`, `instalmentOutstanding`, `chargesOutstanding`, `totalOutstanding`; shows 0 outstanding for `CLOSED`/`FORECLOSED`/`WRITTEN_OFF` with `totalWrittenOff`/`totalRebated` separate; uses OpenPDF + Unicode font + POI `doubleValue()` at cell write only | `review/05-reports.md` #6, `CLAUDE.md` rule 2, `L5` |
| D5 | `be-main` Business Loan Report mixed historical date-range reporting with account listing (`ReportController.java:19-30`) | Historical as-of-date Loan Report (`J4`) is kept out of scope in `T-26`; `T-21` serves live operational Loan Accounts + single-loan Statements | `order-of-work.md` C6 vs C8 (`T-26`) |

## 5. Database

No new domain or money tables are created (`AppGrantsFlywayCallback` requires no allowlist change). `T-21` adds:
1. Two permissions (`loan.account.view`, `loan.account.export`) and `ADMIN` grants in `sn_core`;
2. One `sn_core.menu_item` row `'loan-accounts'` (`/app/loans`, top level, `BOTH`, `sort_order = 350`, `phone_bar_allowed = 0`);
3. Two composite indexes on `loan_account` in both `sn_business` and `sn_group` (`(branch_id, disbursed_on)` and `(branch_id, closed_on)`).

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (seed) | Insert `'loan.account.view'` (`SCREEN`, `BOTH`, sort `530`, `scope_applies = 1`) and `'loan.account.export'` (`BUTTON`, parent `loan.account.view`, `BOTH`, sort `531`, `scope_applies = 0`) |
| `sn_core.role_permission` | Changed (seed) | Grant `'loan.account.view'` & `'loan.account.export'` to `ADMIN` (`scope = 'ALL'`) |
| `sn_core.menu_item` | Changed (seed) | Insert `'loan-accounts'` (`ITEM`, `parent_id = NULL`, path `'/app/loans'`, icon `'document'`, `loan_type = 'BOTH'`, `sort_order = 350`, `phone_bar_allowed = 0`) |
| `sn_business.loan_account` | Changed (index) | Add `KEY ix_loan_account_branch_disbursed (branch_id, disbursed_on)` and `KEY ix_loan_account_branch_closed (branch_id, closed_on)` |
| `sn_group.loan_account` | Changed (index) | Add `KEY ix_loan_account_branch_disbursed (branch_id, disbursed_on)` and `KEY ix_loan_account_branch_closed (branch_id, closed_on)` |

> **Flyway version note:** Drafted as `V23` (latest on `main` is `V22__T-12_foreclosure.sql`, after `V21__T-37_cash_handover.sql`). Unmerged specs `T-34` and `T-20` may merge earlier — renumber to the next free `V<n>` at `/build` time.

```sql
-- backend/src/main/resources/db/migration/V23__T-21_loan_accounts_statement.sql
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

Action seeds (`sn_core.permission`, `sn_core.role_permission`): `loan.account.view`, `loan.account.export`, both seeded in `V23` above and registered in `LoanAccountPermissions`.

Data from legacy: N/A — `T-21` is a read-only screen/export over existing ledger tables populated at cut-over by `T-13` / `T-14`.

## 6. Domain / DTOs

No new JPA entities. Cross-module read extensions stay strictly inside `ledger` (`sharedModulesDoNotUseLoanTypes` ArchUnit rule) by extending existing `BorrowerNamePort`, `LoanOwnership`/`LoanTypeOwnership`, and `PostingSupport` so `T-21` and `T-20` share one contract (**recommendation: `T-21` builds these shared ports first and `T-20` depends on them** — `OWNER DECISION PENDING` if `T-20` lands first). Reuses existing `ReceiptSummary`, `ReceiptResponse.AllocationItem`, and `StatusHistoryRow`.

| Class | Package | New/Changed | Fields / Methods |
|---|---|---|---|
| `LoanAccountPermissions` | `ledger.accounts` | New | `@PermissionDef` constants `LOAN_ACCOUNT_VIEW = "loan.account.view"` (`SCREEN`, `BOTH`, 530, `scopeApplies = true`), `LOAN_ACCOUNT_EXPORT = "loan.account.export"` (`BUTTON`, parent `LOAN_ACCOUNT_VIEW`, `BOTH`, 531, `scopeApplies = false`) |
| `BorrowerNamePort` + `BorrowerSummary` | `ledger.posting` | Changed | Extend existing port with `record BorrowerSummary(Long id, String customerNumber, String name, String phone)`, `Map<Long, BorrowerSummary> detailsOf(LoanType, Collection<Long> borrowerIds)` (must be batch — never per-ID loop), and `Set<Long> matchingIds(LoanType, String q)` |
| `CustomerBorrowerNamePort` | `business.customers` | Changed | Implements batch `detailsOf` (`findAllByIdIn`) and `matchingIds` for `LoanType.BUSINESS` (`name`, `phone`, `customerNumber`); returns empty collections for `GROUP` until `T-41` |
| `LoanOwnership`, `LoanTypeOwnership`, `CompositeLoanOwnership`, `BusinessLoanOwnership` | `ledger.posting` / `business.agents` | Changed | Extend existing port (which already has `holds` and `heldLoanIds`) with `record LoanHolder(Long agentUserId, String agentName)` and batch `Map<Long, LoanHolder> holdersOf(LoanType, Collection<Long> loanIds, LocalDate onDate)` (`GROUP` returns `Map.of()` until `T-42`) |
| `PostingSupport` | `ledger.posting` | Changed | Add `Map<Long, List<ChargeBalance>> loadOpenChargesByLoan(LedgerRepositorySet, Collection<Long> loanIds)` and extract `buildReceiptSummary(...)` / `toAllocationItems(...)` reused by both `ReceiptQueryService` and `LoanStatementQueryService` |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | Add `JpaSpecificationExecutor<T>`, batch `IN :loanIds` queries on instalments/charges/allocations/receipts (`@NoRepositoryBean` + concrete repositories) |
| `LoanAccountsQueryService`, `LoanStatementQueryService` | `ledger.accounts` | New | Paged SQL list + 5-query batch hydration (`page <= 100`, export `<= 5,000` in 500-loan chunks); single-loan statement assembly |
| `LoanAccountExportService`, `SpreadsheetSanitizer` | `ledger.accounts.export` | New | Apache POI (`SXSSFWorkbook` list / `XSSFWorkbook` statement) and OpenPDF exporters; zero `float`/`double` fields; formula-injection escaping |
| `LoanAccountController` | `ledger.accounts.api` | New | REST controller at `/api/loans` |
| `LoanAccountRow`, `LoanFilterOptionsDto` | `ledger.accounts.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `productId`, `productName`, `agentUserId`, `agentName`, `principal`, `interestRate`, `rateBasis`, `tenureMonths`, `repaymentFrequency`, `instalmentAmount`, `disbursedOn`, `endDate`, `closedOn`, `status`, `instalmentOutstanding`, `overdueAmount`, `penaltyOutstanding`, `bounceOutstanding`, `feeOutstanding`, `chargesOutstanding`, `totalOutstanding`, `totalCollected`, `totalRebated`, `totalWrittenOff`, `dpd` |
| `LoanStatementResponse` (+ nested `Summary`, `ScheduleRow`, `StatementReceiptItem`, `ChargeRow`) | `ledger.accounts.api` | New | `Summary`, `List<ScheduleRow>`, `List<StatementReceiptItem>` (wraps existing `ReceiptSummary` + `List<ReceiptResponse.AllocationItem>`), `List<ChargeRow>`, `List<StatusHistoryRow>` (reuses `ledger.status.api.StatusHistoryRow`) |

## 7. Endpoints

Base path `/api/loans`. All endpoints require an active workspace (`CurrentUser.loanType() != null`, else `403 FORBIDDEN`) and enforce `CurrentUser` scope.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans` | `loan.account.view` (scoped `ALL`/`BRANCH`/`OWN`) | `?q=&branchId=&statuses=&productId=&disbursedFrom=&disbursedTo=&closedFrom=&closedTo=&page=&size=&sort=` | `200 Page<LoanAccountRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 `FORBIDDEN` |
| GET | `/api/loans/filter-options` | `loan.account.view` | `—` | `200 LoanFilterOptionsDto` (`products[]`, `statuses[]`) | 403 `FORBIDDEN` |
| GET | `/api/loans/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF&q=&branchId=&statuses=&productId=&disbursedFrom=&disbursedTo=&closedFrom=&closedTo=&sort=` | `200 byte[]` (`.xlsx` or `.pdf`, `Cache-Control: no-store`) | 400 `INVALID_FILTER` / `EXPORT_LIMIT_EXCEEDED` (`> 5000`), 403 `FORBIDDEN` |
| GET | `/api/loans/{loanId}/statement` | `loan.account.view` (scoped) | `—` | `200 LoanStatementResponse` | 403 `FORBIDDEN`, 404 `NOT_FOUND` |
| GET | `/api/loans/{loanId}/statement/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF` | `200 byte[]` (`.xlsx` or `.pdf`, `Cache-Control: no-store`) | 400 `INVALID_FILTER`, 403 `FORBIDDEN`, 404 `NOT_FOUND` |

> **Path collision note:** Existing endpoints live under `/api/loans/by-number`, `/api/loans/quote`, `/api/loans/{loanId}/dues`, `/api/loans/{loanId}/receipts`, `/api/loans/{loanId}/penalties`, `/api/loans/{loanId}/status`, and `/api/loans/{loanId}/foreclosure*` (`T-12`). None conflict with `/api/loans*` routes added here.

## 8. Service logic

1. **Resolve scope & branches (one shared guard for list & statement):**
   - Check `LoanType loanType = user.loanType();` (null → `403 FORBIDDEN`).
   - Resolve `ScopeFilter viewScope = loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW)`. (Export endpoints also call this so `loan.account.export` without `loan.account.view` fails with `403 FORBIDDEN`.)
   - If `branchId != null`: `viewScope.assertBranch(branchId)` (`403 FORBIDDEN` if outside `branchIds()`), and narrow target branches to `{branchId}`; else `ALL` allows any branch and `BRANCH`/`OWN` restrict to `viewScope.branchIds()`.
   - If `viewScope.isOwn()`: resolve `Set<Long> heldIds = loanOwnership.heldLoanIds(loanType, user.userId(), today)`; if empty → return empty `Page` / empty export immediately.
   - *Statement consistency (`OWN`):* On `/statement` and `/statement/export`, assert both `loanOwnership.holds(loanType, loan.getId(), viewScope.userId(), today)` AND `viewScope.allowsBranch(loan.getBranchId())`, else throw `NotFoundException("Loan", loanId)` (`404`) so list and statement visibility never diverge.
2. **List query & batch hydration (`LoanAccountsQueryService.page`):** `@Transactional(readOnly = true)`:
   - Validate `statuses`, `productId` (`ProductCatalog.termsOf(productId)` must match `loanType`, else `400 INVALID_FILTER`), `disbursedFrom <= disbursedTo`, `closedFrom <= closedTo`, `q` (trimmed: length `1` or `> 60` → `400 INVALID_FILTER`), `page >= 0`, `1 <= size <= 100`, allowlisted `sort` (`cachedOutstanding` uses `CASE WHEN cached_outstanding IS NULL THEN 1 ELSE 0 END` so nulls sort last).
   - When `q` length `>= 2`: call `BorrowerNamePort.matchingIds(loanType, q)` and combine `(LOWER(loanNumber) LIKE %q% OR borrowerId IN matchingIds)` in the SQL `Specification`.
   - Execute paged SQL query (`COUNT` + `LIMIT/OFFSET` on `LoanAccountRepository.findAll(spec, pageable)`).
   - For the page's `<= 100` `loanIds`, hydrate in **5 batch queries** (`IN :loanIds`):
     1. Non-`PAID` `loan_installment` rows (`findByLoanIdInAndStatusNotOrderByLoanIdAscSeqNoAsc`) for open loans;
     2. `PostingSupport.loadOpenChargesByLoan(repos, openLoanIds)` + `WRITE_OFF`/`REBATE`/`WAIVER` aggregates for terminal loans;
     3. `POSTED` `loan_receipt` net sums grouped by `loanId` → `totalCollected`;
     4. `BorrowerNamePort.detailsOf`, `BranchReadService.namesOf`, `ProductCatalog` names;
     5. `LoanOwnership.holdersOf(loanType, loanIds, today)` → `agentUserId`, `agentName`.
   - Apply rule 5 (for terminal `CLOSED`/`FORECLOSED`/`WRITTEN_OFF`, force open balances & `dpd` to `0`, keeping `totalRebated` and `totalWrittenOff` separate).
3. **List export (`LoanAccountExportService.exportList`):** `@Transactional(readOnly = true, timeout = 30)`:
   - Run SQL `COUNT` with the same `Specification`. If `total > 5_000` → throw `RuleViolationException("EXPORT_LIMIT_EXCEEDED", ...)`.
   - Stream sorted matching `loan_account` rows in chunks of `500`, run the same 5 batch queries per chunk, write to `SXSSFWorkbook` (100-row window) or OpenPDF `A4.rotate()` with summary totals footer row.
4. **Loan statement (`LoanStatementQueryService.statement`):** `@Transactional(readOnly = true)`:
   - Load `LoanAccountBase loan = repos.accounts().findById(loanId)` (else `404`), check scope + branch intersection (`404`).
   - Load in 6 queries: `loan_installment` (`seqNo ASC`), `loan_charge` (`chargedOn ASC, id ASC`), `loan_receipt` (`receiptDate DESC, id DESC`), `loan_allocation` (`findByLoanId` via receipt IDs + `findByChargeIdIn`), `loan_status_history` (`changedAt DESC, id DESC`), and metadata (`BorrowerNamePort.detailsOf`, `BranchReadService.nameOf`, `ProductCatalog`, `LoanOwnership.holdersOf`, `StaffReadService.displayNames`, `PAYMENT_MODE` labels).
   - Assemble the 5 sections per rule 5 & rule 7; `exportStatement` calls `statement(...)` and renders `.xlsx` (3 sheets) or `.pdf` (`A4` portrait).

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/accounts/LoanAccountsPage.tsx`, `LoanAccountCard.tsx`, `LoanAccountsTable.tsx`, `LoanStatementPage.tsx`, `StatementScheduleTab.tsx`, `StatementReceiptsTab.tsx`, `StatementChargesTab.tsx`, `StatementStatusTab.tsx`, `loanAccountsApi.ts`, `frontend/src/shared/i18n/en/loans.json` |
| Route + required action | `/app/loans` (`loan.account.view`, `fallbackLanding: true`) and `/app/loans/:loanId` (`loan.account.view` — **registered after `/app/loans/status`** in `appRoutes.ts` because `matchRoute` is first-match) |
| Record Receipt prefill extension | Update existing `frontend/src/features/ledger/receipts/RecordReceiptPage.tsx` to read optional `?loanNumber=` search param on mount and trigger initial loan lookup cleanly |
| Menu entry | `loan-accounts` top-level `ITEM` (`label: 'Loan Accounts'`, `icon: 'document'`, `loan_type: 'BOTH'`, `sort_order: 350`, `phone_bar_allowed: 0`, `V23`) |
| Replaces legacy screens | `LoanSummaryPage.jsx`, `LoanSummaryFilterModal.jsx`, `ViewFullLoanDetailsModal.jsx` (collection sheet & summary parts) |

Screen behaviour:
- **Loan Accounts (`/app/loans`):** `FilterBar` (`T-25`) with `q`, `branchId`, `statuses` (multi-select), `productId` (`/api/loans/filter-options`), `disbursedFrom/To`, `closedFrom/To`. Desktop `Table` (`>= md`) + mobile `LoanAccountCard` (`< md`); **Export Excel** & **Export PDF** (`<Can action="loan.account.export">`) via authenticated axios `blob`; `EXPORT_LIMIT_EXCEEDED` error displays alert banner cleanly; row/card click opens `/app/loans/:loanId`.
- **Loan Statement (`/app/loans/:loanId`):** Summary KPI cards (`Principal & Receivable`, `Total Collected`, `Overdue & Penalties`, `Total Outstanding`, plus `Rebated` / `Written Off` badge when non-zero); quick actions gated by `<Can>`: **Collect** (`/app/collection/receipt?loanNumber=...`, `collection.record`, open loans only), **Penalties** (`/app/penalties?loanId=...`, `penalty.view`), **Loan Status** (`/app/loans/status?loanId=...`, `loan.status.view`), and **Export Excel** / **Export PDF** (`loan.account.export`). Four tabs (**Schedule**, **Receipts** — receipt link to `/app/receipts/:id` gated with `<Can action="collection.view">`, **Charges & Adjustments**, **Status History**).

## 10. Edge cases

- `GROUP` workspace before `T-41` (`member`) & `T-42` (`centre_agent`) exist: `ALL` and `BRANCH` work with `borrowerName = null`, `borrowerNumber = null`, `borrowerPhone = null`, `agentName = null` (`q` matches `loanNumber` only); `OWN` returns empty page / `404`.
- **`WRITTEN_OFF` and `FORECLOSED` loans:** `totalOutstanding`, `overdueAmount`, `penaltyOutstanding`, `chargesOutstanding`, and `dpd` report `0` (`0.00`); `totalWrittenOff` / `totalRebated` report the negative `WRITE_OFF` / `REBATE` charge sum; unpaid schedule rows keep stored `balance` with `derivedStatus = WRITTEN_OFF` or `REBATED`.
- `T-38` reversed receipt: original shows `status = REVERSED`; reversing row shows negative `amount`; `totalCollected` reflects net; `BOUNCE` allocation `penaltyPaid` vs `bouncePaid` separates accurately via `charge_type`.
- `MONTHLY_FLAT` penalty (`installment_id IS NULL`), `BOUNCE`, `WAIVER`, `REBATE`, `WRITE_OFF`: always shown in `Charges & Adjustments` & exports (`installmentSeqNo = null`).
- Out-of-scope `branchId` on list or list export → `403 FORBIDDEN`; out-of-scope or opposite-workspace `loanId` (including `OWN` user outside branch) → `404 NOT_FOUND`; `loan.account.export` without `loan.account.view` → `403 FORBIDDEN`.
- Export exceeding `5,000` loans → `400 EXPORT_LIMIT_EXCEEDED`; `/` in loan numbers replaced with `-` in filenames; formula characters (`=`, `+`, `-`, `@`) prefixed with `'` in Excel text cells.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LoanAccountsValidationTest` | Invalid `status` / `format` / `sort` / cross-workspace `productId`, `disbursedFrom > disbursedTo`, `closedFrom > closedTo`, `q` length `1` or `> 60`, `size` `< 1` or `> 100` → `400 INVALID_FILTER` / `INVALID_PAGE_SIZE`; null workspace → `403 FORBIDDEN` |
| U2 | `LoanStatementAssemblyTest` | Active loan (`PAID`, `PARTLY_PAID`, `OVERDUE`, `DUE`, `PENDING`, `T-38` reversal, `BOUNCE` charge verifying `bouncePaid` vs `penaltyPaid`, unlinked `MONTHLY_FLAT` + `WAIVER`), **plus `WRITTEN_OFF` loan and `FORECLOSED` loan** (proving `totalOutstanding = 0`, `overdueAmount = 0`, `dpd = 0`, `totalWrittenOff` / `totalRebated` accurate, schedule `derivedStatus` = `WRITTEN_OFF` / `REBATED`) |
| U3 | `SpreadsheetSanitizerTest` | Leading `=`, `+`, `-`, `@` prefixed with `'`; filenames replace `/` with `-` |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `loan.account.view` & `loan.account.export` seeded; `ADMIN` holds `ALL`; `sn_core.menu_item` contains `loan-accounts` (`sort_order = 350`, `/app/loans`); `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/loans` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `loan.account.view` (`ALL`/`BRANCH`/`OWN`) | `ALL` sees all branches; `BRANCH` sees only assigned branches (`403` on other `branchId`); `OWN` intersects `LoanOwnership.heldLoanIds` with `branchIds()` |
| I3 | `GET /api/loans` math, filters, `cachedOutstanding` nulls-last sort, **100-row query count** | `loan.account.view` | Filters match DB; `q` matches `loanNumber`, `customer.name`, `phone`, `customerNumber`; `sort=cachedOutstanding,desc` puts `NULL`s last; Hibernate `Statistics` proves constant bounded SQL query count (`<= 12` statements) for a full **100-row** page (no N+1) |
| I4 | `GET /api/loans/{loanId}/statement` across `ACTIVE`, **`WRITTEN_OFF`**, **`FORECLOSED`**, `CLOSED` | `loan.account.view` | Active loan has full 5 sections + `T-38` reversal + `BOUNCE`/`WAIVER` split; `WRITTEN_OFF` & `FORECLOSED` loans return `totalOutstanding = 0`, `overdueAmount = 0`, `dpd = 0`, accurate `totalWrittenOff`/`totalRebated`, and schedule `derivedStatus` `WRITTEN_OFF`/`REBATED` |
| I5 | `GET /api/loans/{loanId}/statement` & `/statement/export` scope isolation | `loan.account.view` + `loan.account.export` | Out-of-scope branch, unheld `OWN` loan, `OWN` held loan outside `branchIds()`, or opposite-workspace loan returns `404` |
| I6 | `GET /api/loans/export` & `/statement/export` (`XLSX` & `PDF`) | `loan.account.view` + `loan.account.export` | Valid `.xlsx` (`SXSSFWorkbook`/`XSSFWorkbook`: totals row, 3 statement tabs, formula escaping) & `.pdf` (`%PDF-`, Unicode `₹`, sanitized filename); `> 5000` cap triggers `400 EXPORT_LIMIT_EXCEEDED` |
| I7 | `GROUP` workspace queries | `loan.account.view` (`BRANCH` vs `OWN`) | `BRANCH` lists `sn_group` loans & statement (`borrowerName = null`, `agentName = null`, `q` matches `loanNumber` only); `OWN` returns empty / `404` |
| I8 | Security checks across all 5 endpoints + export `branchId` scope | anon / unauthorized / export-without-view | `401` without token; `403` missing permission (including `loan.account.export` without `loan.account.view`); **`403` on `/api/loans/export?branchId=<other>`** |
| I9 | `ArchitectureTest` | — | Passes (`ledger` clean of `business`/`group`; zero `float`/`double` fields; all handlers `@PreAuthorize`) |

**Playwright (`frontend/e2e/T-21-loan-accounts-statement.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `loan.account.view` + `loan.account.export` (`ALL`) | Open Loan Accounts from menu (`1280×800`) | `FilterBar` + Loans table rendered with ₹ amounts, `dd-MM-yyyy` dates, DPD, status chips |
| P2 | same | Filter by Search `q`, Status, Branch, Product, Disbursed & Closed dates; reset filters | Query params sent; URL preserves filters |
| P3 | same | Click Export Excel/PDF; trigger mocked `400 EXPORT_LIMIT_EXCEEDED` | Blob download calls `/api/loans/export`; `400 EXPORT_LIMIT_EXCEEDED` renders clear error alert without crash |
| P4 | same + `collection.view` + `collection.record` | Open `/app/loans/:loanId` statement; test all 4 tabs; click **Collect** (`?loanNumber=`) & `/app/receipts/:id`; export PDF; also navigate to **`/app/loans/status`** | Statement renders; `/app/collection/receipt?loanNumber=...` prefills loan number; receipt link navigates; `/app/loans/status` resolves `LoanStatusPage` (proving route order before `/app/loans/:loanId`) |
| P5 | `loan.account.view` only (no export, no `collection.view`, no `collection.record`, no `penalty.view`) | Open Loan Accounts & Loan Statement | Export, Collect, Penalties, Loan Status buttons hidden; receipt numbers are plain text (no `/app/receipts/:id` link) |
| P6 | `loan.account.view` (`OWN` scope) | Open `/app/loans` and `/app/loans/:loanId` on **phone (`390×844`)** | `LoanAccountCard` stack shown; Branch filter hidden; mobile Statement renders cleanly |
| P7 | no `loan.account.view` | Navigate to `/app/loans` or `/app/loans/1` | Redirected to `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Open exported `.xlsx` (Excel / LibreOffice) and `.pdf` (Acrobat / Chrome) for a `BUSINESS` loan with `₹` amounts, reversals, and penalties | `₹` renders without tofu boxes, numbers align with UI, Excel numeric cells sum cleanly, A4 PDF columns fit without clipping |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the `V23` row from `sn_core.flyway_schema_history`):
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
- [ ] `docs/base/database.md`: `sn_core.menu_item`, `permission`, and `loan_account` indexes (`V23`)
- [ ] `docs/base/api.md`: the 5 `/api/loans*` endpoints in this ticket
- [ ] `docs/base/screens.md`: Loan Accounts (`/app/loans`), Loan Statement (`/app/loans/:loanId`), and `RecordReceiptPage` `?loanNumber=` prefill
- [ ] `docs/base/features.md`: J1, J2 → `T-21`
- [ ] `docs/architecture.md` §4: `BorrowerNamePort` / `LoanOwnership` extensions, `PostingSupport` batch charge helper, POI/OpenPDF dependencies
- [ ] `docs/KNOWN_GAPS.md`: record deferred `report_download_log` retrofit (`J9`) and temporary primary-DB export (`A3`) until `T-26` (and align `KNOWN_GAPS #48` if `Q7` settles terminal display)

## 14. Assumptions
1. All listed dependencies (`T-08`, `T-10`, `T-11`, `T-12`, `T-25`, `T-33`, `T-36`, `T-38`) are `MERGED` on `main`.
2. Adding Apache POI (`org.apache.poi:poi-ooxml`), OpenPDF (`com.github.librepdf:openpdf`, LGPL/MPL), and a bundled Unicode TTF font in `T-21` is approved (`order-of-work.md` C6), ahead of `T-26` (`L5` company letterhead/scheduling).
3. Shared port extensions (`BorrowerNamePort`, `LoanOwnership`, `PostingSupport.loadOpenChargesByLoan`) ship with `T-21` and are reused by `T-20` (`OWNER DECISION PENDING` on delivery order).
4. In `GROUP` workspace, `ALL` and `BRANCH` work cleanly with nullable `borrowerName`/`borrowerNumber`/`borrowerPhone`/`agentName` until `T-41`/`T-42`; `OWN` fails closed (`[]`/`404`).
5. Maximum synchronous list export is `5,000` rows with a `30 s` timeout guard and `SXSSFWorkbook` streaming on the primary DB until `T-26` provides the read replica (`A3`).
6. Migration is drafted as `V23`; builder renumbers at `/build` time if `T-34` or `T-20` merges first.
7. *Size / scope note from review:* Current `L` (8d) estimate is tight for 5 endpoints, 2 export libraries + TTF font, shared port extensions, batch hydration, 2 screens + phone cards, and 16 automated tests — suggest resizing to **`XL` (~12d)** or splitting PDF export into a follow-up ticket before `/build`.

## 15. Open questions

1. **Rejected pipeline applications (`MemberLoanController` legacy vs disbursed `loan_account`):** Should `/app/loans` list **disbursed `loan_account` rows only** (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`), keeping `REJECTED` applications inside `T-19` Pipeline?
   *Proposed / recommended:* Disbursed `loan_account` only — `REJECTED` stays in `T-19`.
2. **Default permission grants besides `ADMIN`:** Should `V23` grant `loan.account.view` & `loan.account.export` to `ADMIN` (`ALL`) only, letting admins configure `BRANCH`/`OWN` roles on the Roles screen (`T-24`)?
   *Proposed / recommended:* Seed `ADMIN` only, matching `V12`, `V15`, `V18`, and `V20`.
3. **Download audit table (`sn_core.report_download_log`, `J9`):** `report_download_log` does not exist yet on `main` (`T-26` creates it). Defer download logging to `T-26` and record a `KNOWN_GAPS` entry so `T-26` retro-fits `T-21`?
   *Proposed / recommended:* Defer to `T-26`, with a `KNOWN_GAPS` entry (`§13`).
4. **Menu placement & phone bottom bar (`T-06`):** Place **Loan Accounts** (`/app/loans`) as a top-level item (`sort_order = 350`) with `phone_bar_allowed = 0` (agents reach it from More drawer; `Collection` remains the primary phone-bar shortcut)?
   *Proposed / recommended:* Top-level `sort_order = 350`, `phone_bar_allowed = 0`.
5. **PDF branding header before `T-26` (`L5`):** Use clean "Shreenidhi Finance" text header + workspace + IST timestamp + bordered A4 tables for `T-21`, deferring custom logo/letterhead to `T-26`?
   *Proposed / recommended:* Text header + IST timestamp now; shared letterhead in `T-26`.
6. **Should `OWN` users (agents) see closed loans and loans they used to hold?** On `main`, `CoverEndWorker.java:53-57` ends assignments when a loan closes (`CLOSED` / `FORECLOSED`), so agents hold open loans only.
   *Proposed / recommended:* Currently held loans only (matches `Q8a`); branch managers/admins (`BRANCH`/`ALL`) see closed history.
7. **For `WRITTEN_OFF` and `FORECLOSED` loans, show `0.00` outstanding with the written-off or rebated amount shown separately (`KNOWN_GAPS #48`)?** `WriteOffService` (`ledger/status/WriteOffService.java:120-160`) and `PostingService.postSettlement` (`ledger/posting/PostingService.java:461-476`) leave raw balances on `loan_installment`, offset by negative `WRITE_OFF` / `REBATE` charges.
   *Proposed / recommended:* Yes — display `0.00` outstanding and `dpd = 0`, showing `totalWrittenOff` / `totalRebated` separately.
8. **Accept synchronous exports on the primary datasource until `T-26` (`A3`)?** `A3` states exports never touch the primary, but the `reports` read replica does not exist until `T-26`/`T-28`.
   *Proposed / recommended:* Yes, bounded by `5,000` rows, `SXSSFWorkbook`, and a `30 s` timeout, with a `KNOWN_GAPS` entry until `T-26`.
