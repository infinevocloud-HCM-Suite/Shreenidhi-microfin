# T-21 — Loan Accounts List and Loan Statement

| Field | Value |
|---|---|
| Status | MERGED |
| Revision | Draft by Biren; revised 2026-12-22 after owner review (owner answers in §15, shared code for `T-20` in §6.1, shared exporter in §6.2) |
| Phase | C. Business loans |
| Loan type | Both (`BUSINESS`, `GROUP`) |
| Size | **XL (~12 days)** (decided by the owner 2026-12-22, PDF stays in `T-21`; see §15 Q10) |
| Branch | `feature/T-21-loan-accounts-statement` (from `develop`) |
| PR | #91 (merged 2026-12-23) |
| Depends on | `T-08` (#50), `T-10` (#56), `T-11` (#66), `T-12` (#77), `T-25` (#61), `T-33` (#68), `T-36` (#59), `T-38` (#73) (all MERGED) · decisions: `D-01`–`D-03`, `D-06`, `D-12`, `A1`, `A2`, `A3` (temporary exception decided, §15 Q8), `A6`, `Q8a` (all DECIDED) |
| Blocks | `T-20` (uses the shared pieces in §6.1, cited "from T-21"), `T-26` (extends the `reports.export` exporter in §6.2) |
| Approved by / date | Owner, 2026-12-22 |

## 1. Requirement

Staff across office roles (Admin, Branch Manager, Back Office) and field agents need one shared **Loan Accounts** screen and **Loan Statement** view across both `BUSINESS` and `GROUP` workspaces:
- **Loan Accounts list (`/app/loans`):** searchable, filterable, sortable, paged table (with phone cards) of all disbursed loan accounts (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`) showing live outstanding, overdue, penalty due, DPD, closed date and status, plus **Excel (`.xlsx`)** and **PDF (`.pdf`)** export of the filtered list.
- **Loan Statement (`/app/loans/:loanId`):** full statement for one loan: **Summary** (terms and totals, Total Due split into overdue and not yet due), **Schedule** with **one row per instalment and, under each row, every allocation (receipt, amount, date) and every charge linked to that instalment** (`review/05-reports.md:32`), **Receipts & Reversals**, **Charges & Adjustments** (all charges, including loan-level ones not tied to an instalment) and **Status History**, plus one-click **Excel** and **PDF** download and permission-gated links to Record Receipt (`T-08`), Penalties (`T-10`), Receipt detail (`T-08`/`T-38`) and Loan Status / Write-off (`T-11`).

Users: office staff (desktop web) and field agents (browser / Capacitor APK) holding `loan.account.view`, limited by their data scope (`ALL` / `BRANCH` / `OWN`). Exports need `loan.account.export`.

`T-21` also builds the cross-module read pieces that `T-20` reuses (§6.1) and the first version of the shared Excel/PDF exporter in the `reports` package (§6.2).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP`; interest is flat 30/360 (`360`-day year); this ticket writes no money: balances change only through the ledger posting service (`T-08`, `T-10`, `T-11`, `T-12`, `T-38`).

1. **Workspace from login only (`CurrentUser.loanType()`).** Queries read `sn_business` or `sn_group` strictly from `CurrentUser.loanType()` (`LedgerRepositories.forType(loanType)`). If `user.loanType() == null`, fail with `403 FORBIDDEN` ("Active workspace is required"), as `ReceiptQueryService.requireWorkspace` does (`ReceiptQueryService.java:220`). No endpoint accepts a `loanType`, `roleName` or user id parameter.
2. **Data scope (`loan.account.view`).** Resolved with `loanScopeGuard.resolveScope(user, LoanAccountPermissions.LOAN_ACCOUNT_VIEW)` (`LoanScopeGuard.java:22-26`):
   - `ALL`: every disbursed loan in the active workspace; optional `branchId` narrows.
   - `BRANCH`: loans whose `branch_id` is in `CurrentUser.branchIds()`; empty `branchIds()` → empty page / empty export. A `branchId` outside `branchIds()` → `403 FORBIDDEN` (`ScopeFilter.assertBranch`, `ScopeFilter.java:34-38`).
   - `OWN`: **loans the user currently holds**, the same check as `T-08`'s `LoanScopeGuard` (holds only, no branch check): the list uses `id IN loanOwnership.heldLoanIds(loanType, userId, today)` (`LoanOwnership.java:12-14`); the statement and statement export call `loanScopeGuard.assertLoanInScope(scope, loanType, loan, today)` (`LoanScopeGuard.java:28-32`, which for `OWN` checks only `loanOwnership.holds`, `:34-42`; same rule as `PostingSupport.assertLoanInScope`, `PostingSupport.java:64-85`, and `architecture.md:244`). Because both sides use the same "holds on `today`" rule (`BusinessLoanOwnership.holds` → `existsCovering`, `heldLoanIds` → `findCoveringLoanIds`, same date predicate, `AgentLoanAssignmentRepository.java:36-60`), a loan is never listed yet `404` on the statement, or the reverse. An optional `branchId` on an `OWN` list must still be in `branchIds()` (else `403`) and only narrows. In `GROUP` before `T-42`, `heldLoanIds` returns `Set.of()` (no provider, `CompositeLoanOwnership.java:35-41`), so `OWN` fails closed.
   - **What "currently held" means (facts on `develop`):** `CoverEndWorker.endClosed` (`CoverEndWorker.java:83-105`, status check `:89`) ends assignments only for `CLOSED` / `FORECLOSED` loans, run by the nightly `agent-cover-end` job at 00:15 IST (`CoverEndJob.java:36`). So a `WRITTEN_OFF` loan stays held by its agent, and a loan closed today stays held until that night's sweep. Agents do not see loans they used to hold; branch managers and admins (`BRANCH` / `ALL`) see the closed history.
   - On `/statement` and `/statement/export`, a missing, out-of-scope or other-workspace loan returns `404 NOT_FOUND`.
   - **Coverage note (decided):** `loan.account.view` deliberately covers the receipts, penalties/charges and status history shown inside the statement. A user with `loan.account.view` but without `collection.view`, `penalty.view` or `loan.status.view` still sees those rows in the statement; only the links to the other screens are hidden (§9).
3. **Export permission (`loan.account.export`).** `GET /api/loans/export` and `GET /api/loans/{loanId}/statement/export` require `loan.account.export` (`@PreAuthorize`) **and** resolve the `loan.account.view` scope; missing `loan.account.view` → `403`, out-of-scope `branchId` → `403`, out-of-scope loan on statement export → `404`.
4. **Disbursed loans only.** `loan_account` holds only disbursed loans (`ACTIVE`, `OVERDUE`, `NPA`, `CLOSED`, `FORECLOSED`, `WRITTEN_OFF`). Pipeline applications (`IN_PROGRESS`, `APPROVED`, `REJECTED`) stay in Loan Pipeline (`T-19`) and are never queried here. Default `statuses` filter = all six.
5. **Live figures (today = `AppTime.today(clock)`).**
   - Every displayed and exported money figure is computed from the ledger rows: `PostingSupport.loadOpenCharges(repos, loanId)` (`PostingSupport.java:87-128`), `PostingSupport.computeCurrentDues(repos, loanId, today)` (`PostingSupport.java:130-135`), `DuesCalculator.compute(...)` (`DuesCalculator.java:27`) and `LoanStatusEvaluator.dpd(instalments, today)` (`LoanStatusEvaluator.java:30`). Lists use the batch `PostingSupport.loadOpenChargesByLoan(repos, loanIds)` (§6.1, no N+1). `loan_account.cached_outstanding` is **never read** by this ticket, not even for sorting (`docs/base/database.md:101`: "never read for reports").
   - *Reconciliation vs drift SQL (`LoanStatusJob.java:83-107`):* the job checks `POSTED` allocations minus child `reverses_charge_id` waivers, while `loadOpenCharges` excludes reversed charge ids and sums allocations on the remaining charges. `T-21` uses `loadOpenCharges` (the posting math).
   - **All statuses:**
     - `instalmentPaid` = Σ `paid_amount` over all `loan_installment` rows of the loan.
     - Charge totals are grouped by `loan_charge.charge_type` through `charge_id`, **not** by `allocation.kind`, because `DuesCalculator.plan` tags allocations to `BOUNCE` charges as `AllocationKind.PENALTY` (`DuesCalculator.java:122`):
       - `penaltyCharged` = Σ `c.amount` for `PENALTY` rows (`amount > 0`); `penaltyPaid` = Σ `al.amount` on those rows; `penaltyWaived` = Σ `ABS(w.amount)` for `WAIVER` rows.
       - `bounceCharged` / `bouncePaid` = same on `BOUNCE`; `feeCharged` / `feePaid` = same on `PROCESSING_FEE` + `OTHER_FEE`.
     - `totalCollected` = Σ `r.amount` over all `POSTED` `loan_receipt` rows (negative `T-38` reversal receipts reduce it automatically).
     - `totalRebated` = Σ `ABS(c.amount)` for `REBATE` rows; `totalWrittenOff` = Σ `ABS(c.amount)` for `WRITE_OFF` rows (both `0.00` when none).
   - **Open loans (`ACTIVE`, `OVERDUE`, `NPA`):**
     - `instalmentOutstanding` = `dues.instalmentOutstanding()`.
     - `overdueAmount` = Σ `(amount_due − paid_amount)` over `dues.instalments()` with `dueDate < today`.
     - `notYetDueAmount` = Σ `(amount_due − paid_amount)` over `dues.instalments()` with `dueDate >= today`; `dueTodayAmount` = the part of it with `dueDate == today`. **Total Due is shown split: `overdueAmount` + `notYetDueAmount` = `instalmentOutstanding`** (`review/05-reports.md:32`), on screen and in Excel/PDF.
     - `penaltyOutstanding` / `bounceOutstanding` / `feeOutstanding` = Σ open `ChargeBalance.balance()` by type; `chargesOutstanding` = their sum (`= dues.chargesDue()`).
     - `totalOutstanding` = `instalmentOutstanding + chargesOutstanding` (`= dues.maxCollectible()`).
     - `dpd` = `LoanStatusEvaluator.dpd(dues.instalments(), today)`; `pastTenure` = `today.isAfter(loan.endDate)`.
   - **Terminal loans (`CLOSED`, `FORECLOSED`, `WRITTEN_OFF`):**
     - *Why:* write-off books one negative `WRITE_OFF` charge with `reverses_charge_id = NULL` (`WriteOffService.java:130-141`, `:139`) and does not touch `loan_installment.paid_amount` or the positive charges; foreclosure books a negative `REBATE` charge with `reverses_charge_id = NULL` (`ForeclosureService.java:690-705`) and leaves the withheld rebate on the instalment rows (`PostingService.java:465-480` only checks the settlement).
     - So for every terminal loan: `dpd = 0`, `pastTenure = false`, and `overdueAmount`, `notYetDueAmount`, `dueTodayAmount`, `instalmentOutstanding`, `penaltyOutstanding`, `bounceOutstanding`, `feeOutstanding`, `chargesOutstanding`, `totalOutstanding` = `0.00`. `totalWrittenOff` / `totalRebated` are shown **separately** (never netted into outstanding).
     - The loan status panel (`LoanStatusQueryService.panel`, `LoanStatusQueryService.java:63-66`) still shows the gross amount for `WRITTEN_OFF` (`KNOWN_GAPS #48`); `T-21` does not change it, and docs-sync updates entry 48 to say the statement shows `0.00` + `totalWrittenOff` (§13).
6. **List filters, search and sort (`GET /api/loans`).**
   - `statuses`: optional, comma-separated or repeated `LoanStatus`; unknown → `400 INVALID_FILTER`.
   - `branchId`: optional; checked with `scope.assertBranch(branchId)` → `403`.
   - `productId`: optional; must be one of `ProductCatalog.productsFor(loanType)` (new, §6), else `400 INVALID_FILTER`. An unknown product id is `400`, not `404` (`termsOf` would throw `NotFoundException`, `ProductCatalogImpl.java:103-104`, so it is not used for validation).
   - `disbursedFrom` / `disbursedTo` on `disbursed_on`, `closedFrom` / `closedTo` on `closed_on`; from > to → `400 INVALID_FILTER`.
   - `q`: trimmed; length `1` or `> 60` → `400 INVALID_FILTER`; length `>= 2` matches `LOWER(loan_number) LIKE %q%` **or** `borrower_id IN BorrowerNamePort.matchingIds(loanType, q)` (§6.1: `BUSINESS` matches customer name, `phone_key`, `customer_number`; digits-only input needs 3+ characters for the customer match; at most 500 borrower ids; `GROUP` before `T-41` returns `Set.of()`, so only `loan_number` matches).
   - `page` (default `0`, `>= 0`) and `size` (default `20`, `1..100`, else `400 INVALID_PAGE_SIZE`).
   - `sort` allowlist: `disbursedOn,desc` (default), `disbursedOn,asc`, `loanNumber,asc|desc`, `principal,desc|asc`, `endDate,asc|desc`, `closedOn,desc|asc` (open loans with `closed_on IS NULL` always last); tie-break `id,desc`. Anything else (including `cachedOutstanding`) → `400 INVALID_FILTER`.
7. **Loan Statement (`GET /api/loans/{loanId}/statement`): per-instalment rows (fixes the legacy collapsed rows).**
   1. **Summary:** account terms (`loanId`, `loanNumber`, `loanType`, `branchId`, `branchName`, `productId`, `productName`, `borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `agentUserId`, `agentName`, `status`, `statusChangedAt`, `disbursedOn`, `startDate`, `endDate`, `closedOn`, `tenureMonths`, `repaymentFrequency`, `interestRate`, `rateBasis`, `interestMethod`, `instalmentAmount`, `instalmentCount`, `dpd`, `pastTenure`) and money (`principal`, `totalInterest`, `totalReceivable`, `instalmentPaid`, `instalmentOutstanding`, `overdueAmount`, `notYetDueAmount`, `dueTodayAmount`, `penaltyCharged`, `penaltyPaid`, `penaltyWaived`, `penaltyOutstanding`, `bounceCharged`, `bouncePaid`, `bounceOutstanding`, `feeCharged`, `feePaid`, `feeOutstanding`, `chargesOutstanding`, `totalCollected`, `totalRebated`, `totalWrittenOff`, `totalOutstanding`) per rule 5.
   2. **Schedule (`schedule[]`): one row per `loan_installment`, `seqNo ASC`** (`installmentId`, `seqNo`, `dueDate`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balance = amountDue − paidAmount`, `status`, `derivedStatus`, `paidOn`). Stored amounts stay as written (audit). Under each row:
      - `allocations[]`: every `loan_allocation` with `installment_id` = this row (`receiptId`, `receiptNumber`, `receiptDate`, `kind`, `amount`, `receiptReversed`), ordered `receiptDate ASC, receiptId ASC`. A `T-38` reversal writes mirror allocations with negative amounts on the same targets (`ReversalPostingService.java:270`), so they appear under the same row.
      - `charges[]`: every `loan_charge` with `installment_id` = this row (e.g. `PER_MISSED_INSTALMENT` penalty), each with its own `allocations[]` (allocations carry either `charge_id` or `installment_id`, never both: `PostingService.java:519-523`).
      - `derivedStatus`: `balance == 0` → `PAID`; else loan `WRITTEN_OFF` → `WRITTEN_OFF`; else loan `FORECLOSED` → `REBATED`; else `paidAmount > 0` → `PARTLY_PAID`; else `dueDate < today` → `OVERDUE`; else `dueDate == today` → `DUE`; else `PENDING`.
   3. **Receipts (`receipts[]`):** all `loan_receipt` rows, `receiptDate DESC, id DESC`, each = the shared `ReceiptSummary` (built by `PostingSupport.buildReceiptSummary`, §6.1) + `outstandingAfter`, `reversesReceiptNumber`, `reversedByReceiptNumber`, `reversalReason`, `settlement` and `allocations[]` (`ReceiptResponse.AllocationItem`, built by `PostingSupport.toAllocationItems`). `outstandingAfter` is the stored figure **at posting** (`LoanReceiptBase.java:85-86`), labelled "Outstanding after (at posting)"; it is `null` when the receipt has `migrated_from` set (`LoanReceiptBase.java:82-83`), because a migrated row's value is not a posting-time figure. `settlement` marks a `T-12` foreclosure settlement receipt: `ReceiptResponse.ForeclosureInfo(foreclosureId, rebateAmount)` (`ReceiptResponse.java:52,56`), found with `repos.foreclosures().findByReceiptId` (`ForeclosureRepository.java:31`), `null` otherwise. There is **no `advanceApplied`** field: `AllocationKind.ADVANCE` is never written on `develop` (only matched and ignored at `PostingSupport.java:179`).
   4. **Charges & Adjustments (`charges[]`):** all `loan_charge` rows, `chargedOn ASC, id ASC` (`chargeId`, `chargeType`, `chargedOn`, `installmentId`, `installmentSeqNo`, `periodKey`, `amount`, `paidAmount`, `balance`, `derivedStatus`, `reason`, `approvedByName`, `reversesChargeId`, `allocations[]`). Loan-level rows with `installment_id IS NULL` (`MONTHLY_FLAT` penalty, `BOUNCE`, fees, `WAIVER`, `REBATE`, `WRITE_OFF`) are listed here and, in the Schedule view and exports, in a "Loan-level charges & adjustments" block after the last instalment. `derivedStatus`: negative row (`WAIVER`, `REBATE`, `WRITE_OFF`) → `CREDIT`; named by another row's `reverses_charge_id` → `WAIVED`; `balance == 0` → `PAID`; loan `WRITTEN_OFF` → `WRITTEN_OFF` (the `WRITE_OFF` row has `reverses_charge_id = NULL`, `WriteOffService.java:139`, so the positive charges it cancels are not linked to it); `paidAmount > 0` → `PARTLY_PAID`; else `UNPAID`.
   5. **Status History (`statusHistory[]`):** existing `StatusHistoryRow` (`ledger.status.api`), `changedAt DESC, id DESC`.
8. **Excel and PDF exports (`GET /api/loans/export`, `GET /api/loans/{loanId}/statement/export`)**, written with the shared `reports.export` exporter (§6.2):
   - `format`: `XLSX` or `PDF`, case-insensitive; else `400 INVALID_FILTER`.
   - **List export:** same filters and scope as `GET /api/loans`; `COUNT` first, more than `5,000` loans → `400 EXPORT_LIMIT_EXCEEDED` before any byte is written. Rows are read in chunks of `500` loan ids and streamed: Excel through Apache POI `SXSSFWorkbook` (100-row window), PDF through OpenPDF, both written straight to the servlet output stream (no `byte[]` of the whole file). Runs on the **primary** datasource (temporary exception to `A3`, decided §15 Q8; `KNOWN_GAPS` entry to move to the read replica in `T-26` / `T-28`).
   - **Timeout:** `@Transactional(readOnly = true, timeout = 30)` limits the SQL only (Spring turns the remaining transaction time into the JDBC statement timeout); writing bytes to a slow client is not covered by it. The `5,000`-row cap bounds the write.
   - **Excel:** money stays `BigDecimal` until the cell is written and is converted with `doubleValue()` only inside the exporter's cell write (a local, never a field, so `ArchitectureTest.noFloatingPointFields` stays green); money format `#,##,##0.00`, dates `dd-MM-yyyy`. Every text cell goes through `CellSanitizer.text` (prefix `'` when the first character is `=`, `+`, `-`, `@`, tab or CR). The list has a totals footer (`Principal`, `Overdue`, `Penalty outstanding`, `Total outstanding`, `Total collected`). The statement workbook has 5 sheets: `Summary` (with Total Due split overdue / not yet due), `Schedule` (one row per instalment, its allocations and linked charges as indented sub-rows below it, then the loan-level charges block), `Receipts`, `Charges`, `Status history`.
   - **PDF (OpenPDF `com.github.librepdf:openpdf`):** plain-text header (decided §15 Q5): "Shreenidhi Finance", the report title, workspace label (`Business` / `Group`), and "Generated dd-MM-yyyy HH:mm IST" from `AppTime.now(clock)` (`AppTime.java:21-23`; never `LocalDateTime.now()`, `ArchitectureTest.noTimeNowWithoutClock`, `ArchitectureTest.java:129-135`). Bundled Unicode TTF (`fonts/NotoSans-Regular.ttf`) so `₹` renders. Statement `A4` portrait with the same per-instalment layout and sections as Excel; list `A4` landscape with the totals row. Letterhead / logo is `T-26`.
   - **Response headers:** `Content-Type` `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` or `application/pdf`; `Content-Disposition: attachment; filename="<name>.<ext>"` (name through `CellSanitizer.filename`: `/`, `\`, quotes and whitespace → `-`); `Cache-Control: no-store`.
   - No download log yet: `sn_core.report_download_log` (`J9`) is created by `T-26`, which retro-fits these two endpoints (`KNOWN_GAPS` entry, §13).

## 3. Legacy behaviour (reference)

`BG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `FG` = `fe-gl/src`, `BM` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `FM` = `fe-main/src`. *(Rules from `be-gl` / `fe-gl` come from **untested** legacy group code.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | **Business (production):** the Collections page lists active applicants (name, loan amount, disbursement date, paid, total outstanding) with a client-side name search and client-side paging; data from `POST /loan-collection-summary` for a date, role-gated by role names | `FM/pages/Collections.jsx:41,312`; `FM/components/collections/ActiveApplicants.jsx:29-47,111-116`; `BM/controller/collection/PaymentCollectionController.java:196-211` | Columns kept and extended (overdue, penalty, DPD, status, closed date); search and paging moved server-side; action-guarded, no role names |
| 2 | Group Loan Summary lists loans across statuses (`loanStatus` filter, default excludes `APPLIED`), geo/date/keyword filters, paged DESC by `appliedDate` | `BG/controller/groupLoans/MemberLoanController.java:105-145`; `BG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:464-603`; `FG/GroupLoanComponents/Admin/Member-Loan-Applications/LoanSummary/LoanSummaryPage.jsx:40-294` | Yes, on `loan_account` (disbursed statuses only) for both loan types, with live outstanding/overdue/DPD |
| 3 | Group Loan Summary also filters by `centerId` and `appliedBy` (agent) | `BG/controller/groupLoans/MemberLoanController.java:112-113` | No, see Differs D6 |
| 4 | Group Loan Summary takes `roleName` and `loanType` as request params | `BG/controller/groupLoans/MemberLoanController.java:122-123`; `BG/serviceimpl/groupLoans/MemberLoanServiceImpl.java:484-520`; `FG/.../LoanSummary/LoanSummaryPage.jsx:70-71` | No: workspace and scope from `CurrentUser` (`T-03`) |
| 5 | Filter modal has `closedStartDate`/`closedEndDate` and a geo cascade; the table omits the closed date | `FG/.../LoanSummary/LoanSummaryFilterModal.jsx:43-58,155-302` | Kept date ranges + status + branch (`T-25` `FilterBar`, no cascade per `KNOWN_GAPS #2`) + added `closedOn` column |
| 6 | Group Collection Sheet (`sheet/{id}`) + header (`Loan Amount`, `Total Payable`, `Total Due`, `Total Collected`, `Outstanding Penalty`) | `BG/controller/groupLoans/LoanCollectionSheetController.java:21-67`; `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:64-275`; `FG/.../LoanSummary/ViewFullLoanDetailsModal.jsx:815-1133` | Yes, as the Loan Statement for both loan types |
| 7 | Collection Sheet shows one row per EMI but collapses its payments and penalties (`max(collectionDate)`, `findFirst()` penalty); Total Due includes future EMIs | `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:229-273` | Per-instalment rows kept; **every** allocation and linked charge listed under the row; Total Due split overdue / not yet due (`review/05-reports.md:32`) |
| 8 | Collection Sheet exports Excel (`XSSFWorkbook`, `safeDouble`) and PDF (iText 5); the frontend PDF call uses the wrong path | `BG/serviceimpl/groupLoans/LoanCollectionSheetServiceImpl.java:3-6,283-815`; `FG/.../LoanSummary/ViewFullLoanDetailsModal.jsx:307-341` (`:328`) | Apache POI kept (streaming `SXSSFWorkbook`), iText 5 (AGPL) replaced by OpenPDF (LGPL/MPL); list export added |
| 9 | `be-main` Business Loan Report (`POST /api/reports/loan-report`): Disbursed, Paid, Outstanding, Penalty, Overdue, Advance Paid, Status, portfolio totals | `BM/controller/ReportController.java:19-30`; `BM/service/impl/ReportServiceImpl.java:22-122`; `FM/pages/LoanReportGenerator.jsx:284-287` | As-of-date portfolio report stays in `T-26` (`J4`); `T-21` list export adds a totals row |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Group-only Loan Summary and Collection Sheet; business only a per-date collection summary | Shared `/app/loans` and `/app/loans/:loanId` for both loan types | `architecture.md` §2/§6, `review/05-reports.md` |
| D2 | `roleName`/`loanType` params; `LoanCollectionSheetController` had no auth check; business endpoints used role names | `@PreAuthorize("hasAuthority(...)")` on all 5 endpoints; workspace and scope from `CurrentUser` | `T-03`, CLAUDE.md rule 5 |
| D3 | Loan Summary included `REJECTED` applications, no live balances, no export | Disbursed `loan_account` rows only, live balances, Excel/PDF export (`5,000`-row cap on primary until `T-26`) | `features.md` J1, owner 2026-12-22 (§15 Q1, Q8) |
| D4 | Collection Sheet counted future EMIs in Total Due, showed only the latest payment / first penalty per EMI, iText 5 + `safeDouble` | Total Due split overdue / not yet due; all allocations and charges under each instalment; terminal loans show `0.00` outstanding with `totalWrittenOff` / `totalRebated` separate; OpenPDF + Unicode font; `doubleValue()` only at cell write | `review/05-reports.md:32`, CLAUDE.md rule 2, owner 2026-12-22 (§15 Q7) |
| D5 | Business Loan Report mixed historical reporting with account listing | Historical report stays in `T-26`; `T-21` is the live list + statement | `order-of-work.md` C6 vs C8 |
| D6 | Group summary filtered by `centerId` and `appliedBy` | No centre filter (centres arrive in `T-42`; the group collection sheet by centre is `T-53`); no agent filter in `T-21`, the agent is shown as a column, and per-agent views stay on Agent Allocation (`T-36`) | Centres do not exist yet; an agent filter would need an agent picker across the module boundary for little gain |
| D7 | Download not logged | Not logged yet either; `T-26` creates `report_download_log` and retro-fits the two export endpoints | Owner 2026-12-22 (§15 Q3) |

## 5. Database

No new tables. `T-21` adds:
1. Two permissions (`loan.account.view`, `loan.account.export`) and their `ADMIN` grants in `sn_core` (no other role, §15 Q2);
2. One `sn_core.menu_item` row `'loan-accounts'` (`/app/loans`, top level, `BOTH`, `sort_order = 350`, `phone_bar_allowed = 0`, §15 Q4);
3. Two indexes on `loan_account` in both `sn_business` and `sn_group`: `(branch_id, disbursed_on)` and `(branch_id, closed_on)`.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (seed) | `'loan.account.view'` (`SCREEN`, `BOTH`, sort `530`, `scope_applies = 1`), `'loan.account.export'` (`BUTTON`, parent `loan.account.view`, `BOTH`, sort `531`, `scope_applies = 0`) |
| `sn_core.role_permission` | Changed (seed) | Both to `ADMIN` (`scope = 'ALL'`) |
| `sn_core.menu_item` | Changed (seed) | `'loan-accounts'` (`ITEM`, `parent_id = NULL`, `'/app/loans'`, icon `'document'`, `BOTH`, `sort_order = 350`, `phone_bar_allowed = 0`) |
| `sn_business.loan_account` | Changed (index) | `ix_loan_account_branch_disbursed (branch_id, disbursed_on)`, `ix_loan_account_branch_closed (branch_id, closed_on)` |
| `sn_group.loan_account` | Changed (index) | same two indexes |

No index is added on `sn_business.customer`: phone search uses the existing `uk_customer_phone_key (phone_key)` and customer-number search `uk_customer_number` (`V19__T-33_business_customer.sql:37,39`); the contains-search on `name` cannot use a B-tree index (see §6.1).

> **Flyway version:** `V23` (built before `T-34`, so it took the next free number on `develop`, which was at `V22__T-12_foreclosure.sql`; owner review 2026-12-23). Tickets merged later renumber to the next free `V<n>`.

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

Action seeds (`sn_core.permission`, `sn_core.role_permission`): `loan.account.view`, `loan.account.export`, both `ADMIN` / `ALL` only, registered in `LoanAccountPermissions`. Other roles are granted on the Roles screen (`T-24`).

Data from legacy: N/A — read-only screens over ledger tables filled at cut-over by `T-13` / `T-14`.

## 6. Domain / DTOs

No new JPA entities. Cross-module reads go through ports in `ledger.posting` so `ledger` never imports `business` / `group` (`ArchitectureTest.sharedModulesDoNotUseLoanTypes`, `ArchitectureTest.java:78-81`). The shared pieces in §6.1 are built here and reused by `T-20`; the exporter in §6.2 is built here and extended by `T-26`.

| Class | Package | New/Changed | Fields / Methods |
|---|---|---|---|
| `LoanAccountPermissions` | `ledger.accounts` | New | `@PermissionDef` `LOAN_ACCOUNT_VIEW = "loan.account.view"` (`SCREEN`, `BOTH`, 530, `scopeApplies = true`), `LOAN_ACCOUNT_EXPORT = "loan.account.export"` (`BUTTON`, parent `LOAN_ACCOUNT_VIEW`, `BOTH`, 531, `scopeApplies = false`) |
| `BorrowerNamePort`, `CustomerBorrowerNamePort`, `NoBorrowerNamePort` | `ledger.posting` / `business.customers` | Changed | §6.1 A |
| `LoanOwnership`, `LoanTypeOwnership`, `CompositeLoanOwnership`, `BusinessLoanOwnership`, `AgentLoanAssignmentRepository` | `ledger.posting` / `business.agents` | Changed | §6.1 B |
| `PostingSupport`, `ReceiptQueryService` | `ledger.posting` | Changed | §6.1 C, D |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | `LoanAccountRepository` adds `JpaSpecificationExecutor<T>`; batch reads `LoanInstallmentRepository.findByLoanIdInOrderByLoanIdAscSeqNoAsc(Collection<Long>)`, `findByLoanIdInAndStatusNotOrderByLoanIdAscSeqNoAsc(Collection<Long>, InstallmentStatus)`; `LoanChargeRepository.findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(Collection<Long>, BigDecimal)`, `findByLoanIdInOrderByLoanIdAscChargedOnAscIdAsc(Collection<Long>)`, `findReversedChargeIdsByLoanIdIn(Collection<Long>)` (JPQL like `findReversedChargeIds`, `LoanChargeRepository.java:18-19`); `LoanReceiptRepository.sumPostedAmountByLoanIdIn(Collection<Long>)` (projection `loanId, total`), `findByLoanIdOrderByReceiptDateDescIdDesc(Long)`; `LoanAllocationRepository` reuses `findByReceiptIdIn` / `findByChargeIdIn` (`LoanAllocationRepository.java:16-18`) |
| `ProductCatalog`, `ProductCatalogImpl` | `core.products` | Changed (core) | Add `List<ProductTerms> productsFor(LoanType loanType)`: every product of that loan type, active and inactive (old loans can point to inactive products), ordered by name, from `LoanProductRepository.findByLoanTypeOrderByNameAsc` (`LoanProductRepository.java:16`). Used for filter options, product validation (rule 6) and product names. `toTerms` tolerates an empty `allowedFrequencies` (inactive products can have none; owner review 2026-12-23) |
| `LoanAccountsQueryService`, `LoanStatementQueryService` | `ledger.accounts` | New | Paged list + batch hydration; single-loan statement assembly (§8) |
| `LoanAccountExportService` | `ledger.accounts` | New | Builds `ExportDocument`s for the list and the statement and calls `ReportExporter` (§6.2); holds no POI / OpenPDF code |
| `LoanAccountController` | `ledger.accounts.api` | New | `/api/loans` endpoints (§7) |
| `LoanAccountRow`, `LoanFilterOptionsDto` | `ledger.accounts.api` | New | Row: `loanId`, `loanNumber`, `borrowerId`, `borrowerNumber`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `productId`, `productName`, `agentUserId`, `agentName`, `principal`, `interestRate`, `rateBasis`, `tenureMonths`, `repaymentFrequency`, `instalmentAmount`, `disbursedOn`, `endDate`, `closedOn`, `status`, `instalmentOutstanding`, `overdueAmount`, `notYetDueAmount`, `penaltyOutstanding`, `bounceOutstanding`, `feeOutstanding`, `chargesOutstanding`, `totalOutstanding`, `totalCollected`, `totalRebated`, `totalWrittenOff`, `dpd`. Options: `products[] {id, name, active}`, `statuses[]` |
| `LoanStatementResponse` (+ `Summary`, `ScheduleRow`, `ScheduleAllocation`, `ChargeRow`, `StatementReceiptItem`) | `ledger.accounts.api` | New | `Summary summary`, `List<ScheduleRow> schedule` (each with `List<ScheduleAllocation> allocations`, `List<ChargeRow> charges`), `List<StatementReceiptItem> receipts` (`ReceiptSummary receipt`, `BigDecimal outstandingAfter` (nullable), `String reversesReceiptNumber`, `String reversedByReceiptNumber`, `String reversalReason`, `ReceiptResponse.ForeclosureInfo settlement` (nullable), `List<ReceiptResponse.AllocationItem> allocations`), `List<ChargeRow> charges` (each with `List<ScheduleAllocation> allocations`), `List<StatusHistoryRow> statusHistory` |
| `reports.export.*` | `reports.export` | New | §6.2 |

### 6.1 Shared pieces (used by T-20)

Names and signatures below are **frozen**; `T-20` cites them "from T-21" and does not change them. All are read-only. `GROUP` has no borrower or ownership provider until `T-41` / `T-42`, so the defaults return empty results (fail closed).

**A. `BorrowerNamePort` (`ledger.posting`, today `BorrowerNamePort.java:10-26`)**

```java
public interface BorrowerNamePort {
    Optional<String> nameOf(LoanType loanType, Long borrowerId);                         // existing
    default Map<Long, String> namesOf(LoanType loanType, Collection<Long> borrowerIds);  // existing

    record BorrowerSummary(Long id, String customerNumber, String name, String phone) { }

    /** Batch, one query; ids with no borrower are absent from the map. Null/empty input → Map.of(), no query. */
    default Map<Long, BorrowerSummary> detailsOf(LoanType loanType, Collection<Long> borrowerIds) { return Map.of(); }

    /** Borrower ids matching a search text; at most 500 ids; blank or unsupported loan type → Set.of(). */
    default Set<Long> matchingIds(LoanType loanType, String q) { return Set.of(); }
}
```
- `NoBorrowerNamePort` (`NoBorrowerNamePort.java:9-17`, `@Fallback`) keeps the defaults.
- `CustomerBorrowerNamePort` (`business.customers`, `CustomerBorrowerNamePort.java:17-41`) for `LoanType.BUSINESS` (any other type → empty):
  - `detailsOf`: one `customerRepository.findAllByIdIn(ids)` (`CustomerRepository.java:20`) → `BorrowerSummary(id, customerNumber, name, phone)`.
  - `matchingIds(q)`: `q` trimmed; LIKE wildcards `%`, `_` and the escape char `!` are escaped (`escape '!'`, as `LoanReceiptRepository.findByModeAndReferenceOrSuffix`). Then one new `CustomerRepository` query, `ORDER BY id DESC`, `PageRequest.of(0, 500)`:
    - **digits only:** fewer than 3 digits → `Set.of()` with no query; else `phone_key LIKE :q%` **or** `customer_number LIKE :q%`. `phone_key` is the generated column `IF(needs_review = 0, phone, NULL)` with unique index `uk_customer_phone_key` (`V19__T-33_business_customer.sql:16,39`; mapped read-only at `Customer.java:55-56`), so the prefix match is an index range scan; customers flagged `needs_review` are not found by phone (their phone is not trusted) but still by name and number.
    - **anything else:** `LOWER(name) LIKE %:q%` **or** `customer_number LIKE :q%`. The name contains-search has a leading wildcard and cannot use an index: it scans `sn_business.customer`, acceptable at current volume and bounded by the 500-id cap; if it gets slow, a FULLTEXT index is a follow-up (docs-sync adds a `KNOWN_GAPS` note). `customer_number` prefix uses `uk_customer_number` (`V19:37`).
    - More than 500 matches → the 500 newest ids are used (the list then shows fewer loans than exist; the screen hint says "refine the search").

**B. `LoanOwnership` (`ledger.posting`, today `LoanOwnership.java:8-15`)**

```java
public interface LoanOwnership {
    boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on);                 // existing
    default Set<Long> heldLoanIds(LoanType loanType, Long userId, LocalDate on);               // existing

    record LoanHolder(Long agentUserId, String agentName) { }

    /** Batch: the holder of each loan on onDate; loans nobody holds are absent. Null/empty → Map.of(), no query. */
    default Map<Long, LoanHolder> holdersOf(LoanType loanType, Collection<Long> loanIds, LocalDate onDate) { return Map.of(); }
}

public interface LoanTypeOwnership {   // per loan type, registered by business / group
    default Map<Long, LoanOwnership.LoanHolder> holdersOf(Collection<Long> loanIds, LocalDate onDate) { return Map.of(); }
}
```
- `CompositeLoanOwnership.holdersOf` (`CompositeLoanOwnership.java:16-43`): null type / ids / date or no provider → `Map.of()`; else delegates.
- `BusinessLoanOwnership.holdersOf` (`business.agents`, `BusinessLoanOwnership.java:14-42`): one new repository query `AgentLoanAssignmentRepository.findCoveringByLoanIdIn(Collection<Long> loanIds, LocalDate onDate)` with **exactly** the date predicate of `findCovering` / `existsCovering` (`AgentLoanAssignmentRepository.java:26-48`: `start_date ≤ D`, `end_date IS NULL OR ≥ D`, `planned_end_date IS NULL OR ≥ D`), ordered `loanId, startDate DESC, id DESC`; the first row per loan wins (`T-36` rule 16 tie-break). Names from one `StaffReadService.displayNames(agentIds)` call (`StaffReadService.java:88`).
- **Cover rule (the contract):** for every entry `loanId → h`, `holds(type, loanId, h.agentUserId(), onDate)` is `true`, and `holds` is `false` for every other user (given `T-36`'s no-overlap invariant). In particular an **active TEMPORARY cover wins over the PERMANENT holder**: starting a cover closes the permanent row with `end_date = today − 1` and opens the cover row from today (`AgentAssignmentService.java:152-160`). A cover stops counting the day after `planned_end_date` even before the nightly job; the job then opens the reverted PERMANENT row from `planned_end_date + 1` (`CoverEndWorker.java:64-76`), so between midnight and the 00:15 run the loan has no holder and is absent from the map, exactly as `holds` is false for everyone. `CLOSED` / `FORECLOSED` loans keep their holder until the sweep (`CoverEndWorker.java:83-105`); `WRITTEN_OFF` loans keep it.

**C. `PostingSupport.loadOpenChargesByLoan` (`ledger.posting`, next to `loadOpenCharges`, `PostingSupport.java:87-128`)**

```java
public static Map<Long, List<ChargeBalance>> loadOpenChargesByLoan(LedgerRepositorySet repos, Collection<Long> loanIds)
```
- Same result per loan as `loadOpenCharges(repos, loanId)`: positive charges not named by any `reverses_charge_id`, minus allocations, balance `> 0`, ordered `chargedOn ASC, id ASC`.
- Exactly 3 queries for any number of loans: `findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc`, `findReversedChargeIdsByLoanIdIn`, `allocations().findByChargeIdIn` (§6 repository rows). Callers pass at most 500 loan ids.
- Every requested loan id is a key (empty list when it has no open charge); null / empty input → `Map.of()` with no query.

**D. Receipt summary builders (`PostingSupport`, extracted from existing code)**

```java
public static ReceiptSummary buildReceiptSummary(
    LoanReceiptBase receipt,
    List<? extends LoanAllocationBase> allocations,   // this receipt's allocations
    boolean reversed,                                  // receipt id is in findReversedReceiptIds(...)
    Map<Long, String> staffNames,
    Map<String, String> modeLabels)

public static List<ReceiptResponse.AllocationItem> toAllocationItems(
    List<? extends LoanAllocationBase> allocations,
    Map<Long, ? extends LoanInstallmentBase> installmentsById,
    Map<Long, ? extends LoanChargeBase> chargesById)

public static Map<String, String> paymentModeLabels(LookupService lookupService)   // existing, made public (PostingSupport.java:137)
```
- `buildReceiptSummary` is the inline mapping now in `ReceiptQueryService.list` (`ReceiptQueryService.java:157-184`), moved as is; `list` calls it (behaviour unchanged).
- `toAllocationItems` is the loop now in `buildReceiptResponse` (`PostingSupport.java:198-218`), moved as is; `buildReceiptResponse` calls it. Both do no I/O (callers load the maps in batch).

**Tests for the shared pieces** (§11 U5–U8, I10–I12): `CustomerBorrowerNamePortTest` (detailsOf batch + GROUP empty; matchingIds digits < 3, phone prefix, needs_review excluded, name contains, number prefix, wildcard escaping, cap 500), `BusinessLoanOwnershipHoldersOfIT` (permanent; cover wins; cover past planned end before the job → absent; after revert → permanent agent; closed assignment → absent; holders agree with `holds`; empty input → no query), `CompositeLoanOwnershipTest` (GROUP / nulls → empty), `PostingSupportBatchTest` (`loadOpenChargesByLoan` equals `loadOpenCharges` per loan, 3 queries), existing `ReceiptQueryService` / receipt tests stay green.

### 6.2 Shared exporter (`reports.export`, extended by T-26)

The `reports` package is empty today (`reports/package-info.java:1-2`); `architecture.md:86` places exports there. `reports.export` is **generic**: it imports only `common` and the POI / OpenPDF / servlet APIs, never `ledger`, `business` or `group` (new ArchUnit rule, §11 I9), so `ledger.accounts → reports.export` adds no cycle when `T-26` reports later read the ledger.

```java
package com.shreenidhi.microfin.reports.export;

public enum ExportFormat { XLSX, PDF;
    public static ExportFormat parse(String raw);    // case-insensitive; else RuleViolationException 400 INVALID_FILTER
    public String contentType();  public String extension(); }

public enum ColumnKind { TEXT, MONEY, DATE, INTEGER }
public record ExportColumn(String header, ColumnKind kind, int pdfWidth) { }
public record ExportRow(int level, List<Object> cells) { }               // level 0 = main row, 1 = indented sub-row
@FunctionalInterface public interface RowSource { void forEach(Consumer<ExportRow> sink); }   // caller streams chunks
public record ExportSheet(String name, List<ExportColumn> columns, RowSource rows, ExportRow footer) { }  // footer nullable
public record ExportDocument(String title, String workspaceLabel, boolean landscape, List<ExportSheet> sheets) { }

@Component public class ReportExporter {             // constructor-injected java.time.Clock
    public void write(ExportFormat format, ExportDocument doc, OutputStream out) throws IOException;
}
public final class CellSanitizer {
    public static String text(String raw);           // prefix ' if first char is = + - @ \t \r ; null → ""
    public static String filename(String raw);       // / \ " ' and whitespace → -
}
public final class ExportResponses {
    public static void prepare(HttpServletResponse response, ExportFormat format, String baseName);
        // Content-Type, Content-Disposition: attachment; filename="<filename(baseName)>.<ext>", Cache-Control: no-store
}
```
- XLSX: `SXSSFWorkbook` (100-row window) for every sheet, money cell style `#,##,##0.00`, date style `dd-MM-yyyy`, `BigDecimal.doubleValue()` only inside the cell write, every `TEXT` cell through `CellSanitizer.text`, `level 1` rows indented. The workbook is disposed after writing (temp files removed).
- PDF: OpenPDF, bundled `fonts/NotoSans-Regular.ttf`, plain-text header "Shreenidhi Finance" / title / workspace label / "Generated dd-MM-yyyy HH:mm IST" from `AppTime.now(clock)`; one section per sheet; `landscape` picks `A4.rotate()`.
- `T-26` extends this package (letterhead, download log, scheduling, replica datasource); `T-21` callers do not change.

## 7. Endpoints

Base path `/api/loans`. All endpoints need an active workspace (`CurrentUser.loanType() != null`, else `403`) and apply the `loan.account.view` scope. Acting user comes from the security context only.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/loans` | `loan.account.view` (scoped) | `?q=&branchId=&statuses=&productId=&disbursedFrom=&disbursedTo=&closedFrom=&closedTo=&page=&size=&sort=` | `200 Page<LoanAccountRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/loans/filter-options` | `loan.account.view` | — | `200 LoanFilterOptionsDto` (`products[]` of the user's workspace only, `statuses[]`) | 403 |
| GET | `/api/loans/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF` + the list filters and `sort` | `200` streamed `.xlsx` / `.pdf` (headers per rule 8) | 400 `INVALID_FILTER` / `EXPORT_LIMIT_EXCEEDED`, 403 |
| GET | `/api/loans/{loanId}/statement` | `loan.account.view` (scoped) | — | `200 LoanStatementResponse` | 400 (non-numeric `loanId`), 403, 404 |
| GET | `/api/loans/{loanId}/statement/export` | `loan.account.export` + `loan.account.view` scope | `?format=XLSX\|PDF` | `200` streamed `.xlsx` / `.pdf` | 400 `INVALID_FILTER` / non-numeric `loanId`, 403, 404 |

A non-numeric `{loanId}` fails Spring's type conversion and returns `400` through `ResponseEntityExceptionHandler` (`ApiExceptionHandler.java:44`).

> **Path collision note:** existing routes under `/api/loans`: `/by-number`, `/quote`, `/{loanId}/dues`, `/{loanId}/receipts`, `/{loanId}/penalties`, `/{loanId}/status`, `/{loanId}/foreclosure*`. None conflict with the five routes here.

## 8. Service logic

1. **Scope (shared by list, statement and both exports):** `loanType = user.loanType()` (null → `403`); `scope = loanScopeGuard.resolveScope(user, LOAN_ACCOUNT_VIEW)` (export endpoints call it too); if `branchId != null` → `scope.assertBranch(branchId)` (`403`) and narrow to it; `ALL` without `branchId` = all branches; `BRANCH` → `branch_id IN scope.branchIds()` (empty → empty result, no query); `OWN` → `heldIds = loanOwnership.heldLoanIds(loanType, userId, today)`, empty → empty result, else `id IN heldIds` (no branch predicate). Statement / statement export: load the loan (`404` if absent), then `loanScopeGuard.assertLoanInScope(scope, loanType, loan, today)` (`404`).
2. **List (`LoanAccountsQueryService.page`, `@Transactional(readOnly = true)`):**
   - Validate rule 6 (statuses, `productId` in `productCatalog.productsFor(loanType)`, date ranges, `q`, page, size, sort).
   - `q` length `>= 2` → `matchingIds = borrowerNamePort.matchingIds(loanType, q)`; predicate `LOWER(loanNumber) LIKE %q% OR borrowerId IN matchingIds` (the `IN` part omitted when empty).
   - `LoanAccountRepository.findAll(spec, pageable)` (`COUNT` + `LIMIT/OFFSET`).
   - For the page's ≤ 100 loan ids, hydrate with a fixed number of batch queries (`IN :loanIds`): non-`PAID` instalments of open loans; `PostingSupport.loadOpenChargesByLoan(repos, openLoanIds)` (3 queries); all charges of the page (`findByLoanIdInOrderByLoanIdAscChargedOnAscIdAsc`) for the rebated / written-off totals (no allocation query: `LoanAccountRow` has no charged/paid fields; open balances come from `loadOpenChargesByLoan`; owner review 2026-12-23); `sumPostedAmountByLoanIdIn`; `borrowerNamePort.detailsOf`; `branchReadService` names; product names from `productsFor`; `loanOwnership.holdersOf(loanType, loanIds, today)` → `agentUserId`, `agentName`. Apply rule 5 (terminal loans forced to `0.00` / `dpd 0`).
3. **List export (`LoanAccountExportService.exportList`):** in the controller thread, before writing: scope + validation + `COUNT`; `> 5,000` → `RuleViolationException("EXPORT_LIMIT_EXCEEDED")`. Then `ExportResponses.prepare(...)` and `reportExporter.write(format, doc, response.getOutputStream())` where the `RowSource` reads the sorted ids in chunks of 500 inside `@Transactional(readOnly = true, timeout = 30)` and hydrates each chunk as in step 2. The 30 s covers the SQL statements only.
4. **Statement (`LoanStatementQueryService.statement`, `@Transactional(readOnly = true)`):** load + scope (step 1); then instalments (`findByLoanIdOrderBySeqNo`), all charges (`findByLoanIdOrderByChargedOnAscIdAsc`, `LoanChargeRepository.java:14`), receipts (`findByLoanIdOrderByReceiptDateDescIdDesc`), allocations by receipt ids (`findByReceiptIdIn`), reversed receipt ids (`findReversedReceiptIds`), foreclosure by receipt (only for `FORECLOSED` loans), status history; metadata: `detailsOf`, branch name, `productsFor`, `holdersOf`, `StaffReadService.displayNames`, `paymentModeLabels`. Group allocations by `charge_id` (under the charge) or `installment_id` (under the instalment), group charges by `installment_id` (null → loan-level block); build `ReceiptSummary` with `buildReceiptSummary` and items with `toAllocationItems`; apply rules 5 and 7. Open loans also call `computeCurrentDues(repos, loanId, today)` for the outstanding figures.
5. **Statement export:** scope + `format` validation first, then `statement(...)` and an `ExportDocument` with the 5 sheets (rule 8), written by `ReportExporter`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/accounts/LoanAccountsPage.tsx`, `LoanAccountsTable.tsx`, `LoanAccountCard.tsx`, `LoanStatementPage.tsx`, `StatementScheduleTab.tsx` (per-instalment rows, expandable), `StatementReceiptsTab.tsx`, `StatementChargesTab.tsx`, `StatementStatusTab.tsx`, `loanAccountsApi.ts`; i18n `frontend/src/shared/i18n/en/loans.json` registered as namespace **`loans`** in `frontend/src/shared/i18n/index.ts` (import + `ns` list + `resources.en`) |
| Route + required action | `frontend/src/app/appRoutes.ts`: `/app/loans` (`loan.account.view`, `fallbackLanding: true`) and `/app/loans/:loanId` (`loan.account.view`), the latter **after** `/app/loans/status` because `matchRoute` is first-match (`appRoutes.ts:40-47`); `frontend/src/app/routes.tsx` `APP_ROUTE_ELEMENTS` adds both elements (`routes.tsx:34-62`) |
| Record Receipt prefill | `frontend/src/features/ledger/receipts/RecordReceiptPage.tsx` reads optional `?loanNumber=` on mount and runs the lookup |
| Menu entry | `loan-accounts` top-level `ITEM`, `sort_order 350`, `phone_bar_allowed 0` (V23) |
| Replaces legacy screens | `FM/pages/Collections.jsx` active-applicant list, `FG/.../LoanSummaryPage.jsx`, `LoanSummaryFilterModal.jsx`, `ViewFullLoanDetailsModal.jsx` (collection sheet parts) |

Screen behaviour:
- **Loan Accounts (`/app/loans`):** `FilterBar` (`T-25`) with `q`, `branchId` (hidden for `OWN`), `statuses`, `productId` (from `/api/loans/filter-options`), disbursed and closed date ranges; filters kept in the URL. Desktop table (`>= md`), phone cards (`< md`). **Export Excel / Export PDF** in `<Can action="loan.account.export">` via authenticated axios `blob`; `EXPORT_LIMIT_EXCEEDED` shows an alert. Row / card click → `/app/loans/:loanId`.
- **Loan Statement (`/app/loans/:loanId`):** `:loanId` that is not a positive integer → navigate to `/not-found` without calling the API. KPI cards: Principal & receivable, Total collected, **Total due (Overdue | Not yet due)**, Penalties & charges, Total outstanding, plus `Rebated` / `Written off` badges when non-zero. Actions gated by `<Can>`: **Collect** (`/app/collection/receipt?loanNumber=...`, `collection.record`, open loans only), **Penalties** (`/app/penalties?loanId=...`, `penalty.view`), **Loan Status** (`/app/loans/status?loanId=...`, `loan.status.view`), **Export Excel / PDF** (`loan.account.export`). Tabs: **Schedule** (one row per instalment; expand to see its allocations (receipt no., date, amount) and linked charges; loan-level charges block below), **Receipts** (receipt number links to `/app/receipts/:id` only with `collection.view`; settlement badge; "Outstanding after (at posting)"), **Charges & Adjustments**, **Status History**.

## 10. Edge cases

- `GROUP` before `T-41` / `T-42`: `ALL` / `BRANCH` work with `borrowerName`, `borrowerNumber`, `borrowerPhone`, `agentName` = `null`; `q` matches `loanNumber` only; `OWN` → empty page / `404`.
- `BRANCH` user with no branches → empty page and empty export (no SQL with an empty `IN`).
- `WRITTEN_OFF` / `FORECLOSED`: outstanding figures and `dpd` = `0.00` / `0`; `totalWrittenOff` / `totalRebated` shown; unpaid schedule rows keep their stored balance with `derivedStatus` `WRITTEN_OFF` / `REBATED`; open positive charges on a written-off loan show `WRITTEN_OFF`.
- `WRITTEN_OFF` loan stays visible to its `OWN` agent (assignment not ended); a loan closed today stays visible to the agent until the 00:15 sweep.
- `T-38` reversal: original `REVERSED`, reversal row negative, `totalCollected` net; mirror allocations show negative under the same instalment / charge.
- Loan-level charges (`installment_id IS NULL`) always appear in the loan-level block and the Charges tab.
- Migrated receipt: `outstandingAfter = null`, shown as "—".
- Search: 2-digit `q` matches loan numbers only; more than 500 matching customers → 500 newest used.
- Out-of-scope `branchId` → `403`; out-of-scope / other-workspace / unheld `OWN` loan → `404`; export without view → `403`; non-numeric `loanId` → `400` (API) / `/not-found` (screen).
- Export over `5,000` → `400 EXPORT_LIMIT_EXCEEDED` before any byte; text starting with `= + - @`, tab or CR is prefixed with `'`.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LoanAccountsValidationTest` | Invalid status / format / sort (incl. `cachedOutstanding`) / other-workspace or unknown `productId` (→ `400`, not `404`), from > to, `q` length 1 or > 60, size < 1 or > 100 → `400 INVALID_FILTER` / `INVALID_PAGE_SIZE`; null workspace → `403` |
| U2 | `LoanStatementAssemblyTest` (rules 5, 7) | Active loan with PAID / PARTLY_PAID / OVERDUE / DUE / PENDING rows, a `T-38` reversal, `BOUNCE` charge (`bouncePaid` not `penaltyPaid`), `MONTHLY_FLAT` + `WAIVER`: `instalmentPaid`, charged/paid/waived totals, `overdueAmount + notYetDueAmount = instalmentOutstanding`, `dueTodayAmount`; `WRITTEN_OFF` and `FORECLOSED` loans: outstanding `0.00`, `dpd 0`, `totalWrittenOff` / `totalRebated`, schedule `WRITTEN_OFF` / `REBATED`, charge `WRITTEN_OFF` / `CREDIT` / `WAIVED` |
| U3 | `StatementPerInstalmentRowsTest` (D2) | Each allocation sits under its instalment or charge (never both); linked charges under their row; loan-level charges in the block; reversal mirror allocations negative under the same row; ordering by `seqNo`, then `receiptDate, receiptId` |
| U4 | `StatementReceiptItemTest` | `outstandingAfter` null when `migrated_from` set, else stored value; `settlement` set only for the foreclosure receipt; no `advanceApplied` field |
| U5 | `CustomerBorrowerNamePortTest` (extend existing) | `detailsOf` one `findAllByIdIn` call, maps 4 fields, GROUP / empty → `Map.of()` with no repo call; `matchingIds`: digits < 3 → empty, no call; blank → empty; GROUP → empty; wildcard chars escaped |
| U6 | `CompositeLoanOwnershipTest` | `holdersOf` delegates by type; GROUP (no provider) / null args / empty ids → `Map.of()` |
| U7 | `PostingSupportBatchTest` | `loadOpenChargesByLoan` result equals `loadOpenCharges` for each loan (reversed, paid, part-paid, none); every id is a key; empty input → no query; `toAllocationItems` / `buildReceiptSummary` produce the same values as before the extraction |
| U8 | `CellSanitizerTest` (`reports.export`) | Leading `=`, `+`, `-`, `@`, `\t`, `\r` get `'`; other text unchanged; null → `""`; `filename` replaces `/ \ " '` and spaces |
| U9 | `ReportExporterTest` | Fixed `Clock` (2026-12-22T05:00Z) → PDF header text contains "Generated 22-12-2026 10:30 IST"; XLSX money cell numeric with format `#,##,##0.00`, date cell `dd-MM-yyyy`, `level 1` row indented, footer written; 6,000-row `RowSource` writes with SXSSF without holding all rows |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway on empty DB | — | Both permissions seeded; only `ADMIN` granted (`ALL`); `loan-accounts` menu row (`350`, `/app/loans`, `phone_bar_allowed 0`); indexes exist in both schemas; `MenuSeedIntegrationTest`, `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/loans` scopes (`BUSINESS`) | `loan.account.view` `ALL` / `BRANCH` / `OWN` | `ALL` all branches; `BRANCH` own branches only, `403` on other `branchId`; `BRANCH` with empty `branchIds` → empty page; `OWN` = exactly the held loans (incl. a held loan in a branch the user is not linked to, and a `WRITTEN_OFF` held loan), not loans held by others or ended assignments |
| I3 | `GET /api/loans` math, filters, sort, query count | `loan.account.view` | Filters match DB; `q` matches loan number, customer name, phone prefix (3+ digits), customer number; `closedOn` sort puts open loans last; a full 100-row page runs a bounded number of SQL statements (Hibernate `Statistics`, `<= 15`, independent of page size) |
| I4 | `GET /api/loans/filter-options` | `loan.account.view` in `BUSINESS`, then `GROUP` | Only products of the user's workspace (active and inactive), all six statuses |
| I5 | `GET /api/loans/{id}/statement` (`ACTIVE`, `WRITTEN_OFF`, `FORECLOSED`, `CLOSED`) | `loan.account.view` | Per-instalment rows with allocations and linked charges, loan-level block, receipts with reversal and settlement marker, status history; terminal loans `0.00` / `dpd 0` with `totalWrittenOff` / `totalRebated` |
| I6 | statement + statement export scope | `loan.account.view` (+ export) | Other branch (`BRANCH`), unheld `OWN` loan, other-workspace loan → `404`; `OWN` held loan outside `branchIds` → `200` (holds only); list and statement agree for the same `OWN` user |
| I7 | `GET /api/loans/export` + `/statement/export`, `XLSX` and `PDF` | view + export | Streamed body; `.xlsx` opens with POI (totals row, 5 statement sheets, per-instalment sub-rows, formula text escaped); `.pdf` starts `%PDF-`; headers `Content-Type`, `Content-Disposition: attachment; filename="..."` (sanitised loan number), `Cache-Control: no-store`; 5,001 matching loans → `400 EXPORT_LIMIT_EXCEEDED` with no file |
| I8 | `GROUP` workspace | `BRANCH` / `OWN` | `BRANCH` lists and opens `sn_group` loans with null borrower / agent fields, `q` on loan number only; `OWN` empty / `404` |
| I9 | `ArchitectureTest` | — | Passes (no `ledger` → `business`/`group`; no float fields; all handlers `@PreAuthorize`; no `now()` without clock) **plus new rule `reportsExportIsGeneric`**: `..reports.export..` depends on no `..ledger..`, `..business..`, `..group..`, `..core..` classes |
| I10 | `BusinessLoanOwnershipHoldersOfIT` (shared piece B) | — | Permanent holder returned with display name; active TEMPORARY cover → cover agent (not the permanent one); day after `planned_end_date`, before the job → loan absent; after `CoverEndWorker.revertOne` → permanent agent; assignment ended `LOAN_CLOSED` → absent; for every entry `holds(...)` is true for the holder and false for the other agent; empty ids → `Map.of()` with no SQL |
| I11 | `CustomerBorrowerNamePortIT` (shared piece A) | — | `matchingIds`: phone prefix via `phone_key`; `needs_review` customer not matched by phone but matched by name; name contains (case-insensitive); customer-number prefix; 501 matching customers → 500 newest ids |
| I12 | `ReceiptQueryService.list` regression | `collection.view` | Same `ReceiptSummary` values as before the `buildReceiptSummary` extraction (existing receipt tests green) |
| I13 | Security, all 5 endpoints | anon / no action / export without view | `401` without token; `403` per endpoint without `loan.account.view` (and without `loan.account.export` on the 2 exports); `403` on `/api/loans/export?branchId=<other>`; non-numeric `loanId` → `400` |

**Playwright (`frontend/e2e/T-21-loan-accounts-statement.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | view + export (`ALL`) | Open Loan Accounts from the menu (`1280×800`) | Filter bar + table with ₹ amounts, `dd-MM-yyyy` dates, DPD, status chips; labels from the `loans` namespace (no raw keys) |
| P2 | same | Search, status, branch, product (options from filter-options), date ranges; reset | Query params sent; URL keeps filters |
| P3 | same | Export Excel / PDF; mocked `400 EXPORT_LIMIT_EXCEEDED` | Blob download from `/api/loans/export`; alert shown, no crash |
| P4 | same + `collection.view` + `collection.record` | Open a statement; expand an instalment row; open each tab; Collect; receipt link; export PDF; open `/app/loans/status` | Instalment row shows its receipts (no., date, amount) and linked charge; Total due split Overdue / Not yet due; loan-level block shown; Collect prefills loan number; receipt link works; `/app/loans/status` opens `LoanStatusPage` (route order) |
| P5 | view only | Open list and statement | Export, Collect, Penalties, Loan Status hidden; receipt numbers plain text; receipts / charges / history rows still visible |
| P6 | view (`OWN`), phone `390×844` | Open list and a statement | Cards shown; branch filter hidden; statement readable, instalment rows expandable |
| P7 | no `loan.account.view` | Go to `/app/loans` and `/app/loans/1` | Redirect to `/unauthorized` |
| P8 | view | Go to `/app/loans/abc` | `/not-found`, no `/api/loans/abc/statement` call |
| P9 | view | Statement of a mocked `WRITTEN_OFF` loan | Outstanding `₹0.00`, `Written off` badge with amount, schedule rows marked Written off |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Open an exported `.xlsx` (Excel / LibreOffice) and `.pdf` (Acrobat / Chrome) for a synthetic `BUSINESS` loan with reversals and penalties | `₹` renders; numbers match the screen; money cells sum; per-instalment sub-rows readable; A4 columns not clipped |

## 12. Rollback

Code: revert the PR (shared pieces in §6.1 go with it, so revert `T-20` first if it is merged). DB (run as `sn_migrate`, then delete the `V23` row from `sn_core.flyway_schema_history`):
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
Data impact: none (no money tables or customer data changed).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: permissions, menu item, `loan_account` indexes (`V23`)
- [ ] `docs/base/api.md`: the 5 `/api/loans*` endpoints
- [ ] `docs/base/screens.md`: Loan Accounts, Loan Statement, `RecordReceiptPage ?loanNumber=` prefill
- [ ] `docs/base/features.md`: J1, J2 → `T-21`
- [ ] `docs/architecture.md`: §4 shared ports (`BorrowerNamePort.detailsOf/matchingIds`, `LoanOwnership.holdersOf`, `PostingSupport.loadOpenChargesByLoan`, receipt builders); `reports.export` exporter and its "generic" rule next to `architecture.md:86`; POI / OpenPDF dependencies
- [ ] `docs/KNOWN_GAPS.md`: (a) download log `J9` deferred to `T-26`, which retro-fits both export endpoints; (b) exports run on the primary datasource (5,000 cap, SXSSF, 30 s SQL timeout) until the replica in `T-26` / `T-28`; (c) update entry 48: statement shows `0.00` + `totalWrittenOff`, the `/status` panel still shows gross for `WRITTEN_OFF`; (d) customer name search scans `sn_business.customer` (FULLTEXT later if slow)

## 14. Assumptions
1. All dependencies (`T-08`, `T-10`, `T-11`, `T-12`, `T-25`, `T-33`, `T-36`, `T-38`) are MERGED on `develop`.
2. Adding Apache POI (`org.apache.poi:poi-ooxml`), OpenPDF (`com.github.librepdf:openpdf`, LGPL/MPL) and a bundled Noto Sans TTF (OFL) in `T-21` is approved (`order-of-work.md` C6), ahead of `T-26`.
3. `T-36`'s invariant holds: assignment rows of one loan never overlap in time (rule 16), so `holdersOf` has one holder per loan.
4. In `GROUP`, borrower and agent fields stay `null` and `OWN` fails closed until `T-41` / `T-42` register providers; no change to this ticket is needed then.
5. Migration `V23` (next free on `develop` when built).

## 15. Open questions

All decided; none open.

1. **Rejected applications:** list disbursed `loan_account` rows only, keeping `REJECTED` in `T-19`?
   **Decided by the owner 2026-12-22:** disbursed `loan_account` rows only; `REJECTED` stays in `T-19`.
2. **Default grants:** seed `ADMIN` only?
   **Decided by the owner 2026-12-22:** seed `ADMIN` only. `loan.account.view` deliberately covers the receipts, penalties and status history shown inside the statement (rule 2).
3. **Download log (`report_download_log`, `J9`):** defer to `T-26`?
   **Decided by the owner 2026-12-22:** deferred to `T-26`, with a `KNOWN_GAPS` entry (§13).
4. **Menu placement:** top level, `sort_order 350`, `phone_bar_allowed 0`?
   **Decided by the owner 2026-12-22:** yes, top level, `sort_order = 350`, `phone_bar_allowed = 0`.
5. **PDF header before `T-26`:** plain text now?
   **Decided by the owner 2026-12-22:** plain-text header now, inside the shared `reports.export` exporter; letterhead in `T-26`.
6. **What `OWN` sees:** currently held loans only?
   **Decided by the owner 2026-12-22:** currently held loans, the same check as `T-08`'s `LoanScopeGuard` (holds only). Facts: `CoverEndWorker.endClosed` (`CoverEndWorker.java:83-105`, `:89`) ends assignments only for `CLOSED` / `FORECLOSED`, nightly; `WRITTEN_OFF` stays held, and loans closed today stay held until the sweep.
7. **Terminal loans:** `0.00` outstanding with written-off / rebated amounts separate?
   **Decided by the owner 2026-12-22:** yes: `0.00` outstanding and `dpd 0` for `WRITTEN_OFF` / `FORECLOSED` (and `CLOSED`), `totalWrittenOff` / `totalRebated` shown separately; `KNOWN_GAPS 48` updated (the `/status` panel still shows gross for `WRITTEN_OFF`).
8. **Exports on the primary until `T-26`:**
   **Decided by the owner 2026-12-22:** yes, with a 5,000-row cap, SXSSF streaming and a 30 s statement timeout; `KNOWN_GAPS` entry to move to the replica in `T-26` / `T-28`.
9. **Who builds the shared code used by `T-20`:**
   **Decided by the owner 2026-12-22:** `T-21` builds it (§6.1, frozen names); `T-20` depends on `T-21`.
10. **Size (was Assumption 7):** `L` (8 d) was tight; resize or split PDF out?
    **Decided by the owner 2026-12-22:** resized to **XL (~12 days)**; PDF stays in `T-21`.

**Confirmed by the owner 2026-12-22 at approval** (choices made in the revision):
- No agent filter on the list (legacy `appliedBy` / `centerId`): Differs D6.
- Customer name search is a full scan capped at 500 ids; a FULLTEXT index is a later follow-up.
