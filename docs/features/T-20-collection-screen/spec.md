# T-20 — Collection screen with scope, receipts, penalty list; phone layout

> Drafted by Biren; **revised 2026-12-22 after owner review** (owner answers in §15 applied; shared ports moved to `T-21`;
> collector dropdown via core `StaffReadService`; OWN history in SQL; `B5` → `T-53`; `H12` period list → `T-26`).

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans (C5) — `docs/order-of-work.md` |
| Loan type | Both (shared `ledger` query APIs and React screen for `BUSINESS` and `GROUP`) |
| Branch | `feature/T-20-collection-screen` (from `develop`) |
| PR | #97 (merged 2026-12-23) |
| Depends on | `T-08` (#50), `T-10` (#56), `T-11` (#66), `T-25` (#61), `T-33` (#68), `T-36` (#59), `T-37` (#75), `T-38` (#73), `T-06` (#43) (MERGED) · **`T-21`** (must be MERGED first: builds the shared `BorrowerNamePort` / `LoanOwnership` / `PostingSupport` pieces this spec cites "from T-21 §6") · decisions: `Q8a`, `N2` (DECIDED) |
| Approved by / date | Owner, 2026-12-22 |

## 1. Requirement

Field agents and branch office staff need **one Collection screen** (`/app/collection`) that shows what is due today (and overdue earlier), lets them record receipts, inspect and waive penalties, and search past collection receipts — all governed by the user's data scope (`OWN`, `BRANCH`, `ALL`), with a **phone-friendly layout** for field agents (`N2`).

Today the repo has the posting engine and `RecordReceiptForm` (`T-08`), `PenaltyListPanel` (`T-10`), `LoanStatusPanel` (`T-11`), `CashInHand` (`T-37`), agent-to-loan ownership (`T-36` + `LoanOwnership`), borrower name resolution (`BorrowerNamePort`), and the server-driven menu and phone bottom bar (`T-06`), **but no unified Collection list/dues/history screen**: agents can only search one loan at a time by exact loan number on `/app/collection/receipt`. In legacy, business loans split collection across two redundant screens (`Collections.jsx` and `AgentCollection.jsx`) and group loans have a separate `LoanCollectionPage.jsx`.

`T-20` delivers:
- Scoped `ledger` read APIs (`/api/collection/summary`, `/api/collection/dues`, `/api/collection/history`, `/api/collection/filters/collectors`) using SQL aggregation and batch queries (no N+1) over the `ledger.posting` ports (shared pieces built by `T-21`) so `ledger` never imports `business` or `group`;
- One responsive `/app/collection` screen with **Dues** (default) and **History** tabs, shared `FilterBar` (`T-25`), embedded `RecordReceiptForm` + `ReceiptCard` (`T-08`), embedded `PenaltyListPanel` (`T-10`), and status link (`T-11`);
- Phone layout (`xs`/`sm`, Capacitor-ready per `N2`) with card list, `tel:` call button, ≥44 px touch targets, full-screen collect sheet, and `collection-screen` menu item (`phone_bar_allowed = 1`).

Users: field agents (`OWN` scope, phone layout), branch cashiers and managers (`BRANCH` scope, desktop & phone), admins (`ALL` scope).

Out of scope: recording money outside `PostingService` (`T-08`), offline queue (`T-50`, waits on `T-20`), group centre collection sheet (`B5` → new ticket **`T-53`**, depends on `T-42`), cash handover declaration (`T-37`), legacy monthly collection view, period due lists (`H12` period part → `T-26`) and periodic reports (`T-26`).

## 2. Business rules

All money values are `BigDecimal` (scale 2, `HALF_UP`). All dates use IST (`AppTime.today(clock)`). Acting user and workspace (`BUSINESS` / `GROUP`) come solely from `CurrentUsers.require()`.

**Scope & filters (`Q8a`)**
1. **Action & workspace.** All endpoints in `CollectionController` require `CollectionPermissions.COLLECTION_VIEW` (`collection.view`, `CollectionPermissions.java:17`, seeded in `V12`) and an active workspace (`CurrentUser.loanType()` = `BUSINESS` or `GROUP`; null workspace → `403 FORBIDDEN`).
2. **Data scope (`collection.view`).** Resolved via `LoanScopeGuard.resolveScope(user, COLLECTION_VIEW)` (`ledger/LoanScopeGuard.java:22-26`):
   - `ALL`: all loans in the active workspace schema (`sn_business` or `sn_group`); optional `branchId`, `heldBy` / `collectedBy` filters narrow the result.
   - `BRANCH`: only loans whose `branch_id` is in `CurrentUser.branchIds()`; passing a `branchId` outside `branchIds()` → `403 FORBIDDEN` (`ScopeFilter.assertBranch`, `common/security/ScopeFilter.java:34-38`).
   - `OWN` = **holds only, no branch filter** — the same rule as `LoanScopeGuard.isLoanInScope` (`ledger/LoanScopeGuard.java:34-44`: `OWN` → `loanOwnership.holds(...)`, no branch check) and legacy (`be-main/src/main/java/sreenidhi/microfinanceSystem/serviceimpl/collection/LoanAccessGuard.java:103-110`: agent scope keeps covered loans, no branch filter):
     - On `summary` & `dues`: loans held by `CurrentUser.userId()` on `today` via `LoanOwnership.heldLoanIds(loanType, userId, today)` (`ledger/posting/LoanOwnership.java:12-14`). A loan held in a branch outside `branchIds()` is still shown.
     - On `history`: receipts where `receipt.collectedBy == CurrentUser.userId()` **or** the caller held the loan on `receipt.receiptDate` (rule 9, held periods from `LoanOwnership.heldPeriods`).
     - An optional `branchId` only narrows the held set (never `403` for `OWN`). Passing `heldBy` / `collectedBy` != `CurrentUser.userId()` → `403 SCOPE_NOT_ALLOWED` on `summary`, `dues` and `history`.
   - **Two people filters, two labels.** `heldBy` (Dues + Summary, label **"Held by"**) = current loan holder on `today` (`LoanOwnership.heldLoanIds(loanType, heldBy, today)`; row display via `LoanOwnership.holdersOf`, from T-21 §6). `collectedBy` (History, label **"Collected by"**) = `loan_receipt.collected_by` (the staff recorded on the receipt).
   - `GROUP` before `T-42`: `CompositeLoanOwnership` has no `GROUP` provider and fails closed (`ledger/posting/CompositeLoanOwnership.java:26-42`): `OWN` gets empty `summary`/`dues` and only `collectedBy == callerId` receipts on `history`; `heldBy` returns nothing, so the "Held by" filter is hidden in the `GROUP` workspace until `T-42`. "Collected by" works in `GROUP`.
3. **Collector options (`GET /api/collection/filters/collectors`).** One option shape `CollectorOption {id, label}` for both lists (the frontend reuses the existing `CollectorOption` type, `frontend/src/features/ledger/receipts/RecordReceiptForm.tsx:36-39`). Source: core `StaffReadService.activeHoldersInBranch(loanType, "collection.record", branchId)` (`core/identity/StaffReadService.java:74-85`; same call as `ledger/handover/CashHandoverQueryService.java:137-138`) → active staff with `collection.record` in a role for the workspace (`BOTH` or the workspace type), system user excluded. `branchId` is required (`400 INVALID_FILTER` without it) and asserted in scope (`403` foreign for `BRANCH`); `OWN` → `[]`. The list is not on `LoanOwnership` (that would make `ledger.posting` depend on collection rules, and `GROUP` would return `[]` until `T-42`).

**Dues list & summary (`GET /api/collection/dues`, `GET /api/collection/summary`)**
4. **Open loans + loans closed/foreclosed by today's receipt.** Evaluates `loan_account` rows in the active workspace schema within scope where `status IN ('ACTIVE', 'OVERDUE', 'NPA')` **or** (`status IN ('CLOSED', 'FORECLOSED')` **and** the loan has at least one `POSTED` `loan_receipt` dated `today`). Because `T-11` / `T-12` close/foreclose a loan immediately upon final settlement, including today's receipted closed/foreclosed loans keeps them visible as `PAID_TODAY` for the rest of today. `WRITTEN_OFF` loans do not accept `T-08` receipts (`LOAN_NOT_OPEN`) and are excluded (recoveries on written-off loans are outside `T-20` scope).
5. **Today-only operational dues (no `asOf` parameter).** Both endpoints evaluate live balances as of server `today` (`AppTime.today(clock)`), because `loan_installment.paid_amount`, `loan_allocation`, and `loan_account.status` reflect current balances rather than historical snapshots. Period due lists (`docs/base/features.md:120` `H12`, "or in a period") move to `T-26` (owner decision 4, Differs D13).
6. **SQL aggregation + shared `DuesCalculator` math (no N+1).** For all matching candidate loans:
   - One **SQL `GROUP BY loan_id`** over **all** `loan_installment` rows of the candidate loans (status filter inside `CASE`, not in `WHERE`, so `PAID` rows still count for `hasFuturePaid`):
     - `todayEmiDue` = `SUM(CASE WHEN status <> 'PAID' AND due_date = :today THEN amount_due - paid_amount ELSE 0 END)`
     - `overdueEarlierDue` = `SUM(CASE WHEN status <> 'PAID' AND due_date < :today THEN amount_due - paid_amount ELSE 0 END)`
     - `instalmentDue` = `todayEmiDue + overdueEarlierDue` (`due_date <= today` on non-`PAID` rows, matching `DuesCalculator.compute`, `ledger/posting/DuesCalculator.java:35-65`, which drops `PAID` at line 37)
     - `instalmentOutstanding` = `SUM(CASE WHEN status <> 'PAID' THEN amount_due - paid_amount ELSE 0 END)`
     - `nextDueDate` = `MIN(CASE WHEN status <> 'PAID' THEN due_date END)` (`NULL` if none)
     - `overdueInstalments` = `SUM(CASE WHEN status <> 'PAID' AND due_date < :today AND amount_due > paid_amount THEN 1 ELSE 0 END)`
     - `hasFuturePaid` = `MAX(CASE WHEN due_date > :today AND paid_amount > 0 THEN 1 ELSE 0 END) = 1` — over **all** instalments due after today **including `PAID`** ones (`InstallmentStatus` `PENDING / PARTLY_PAID / PAID / OVERDUE`, `ledger/domain/InstallmentStatus.java:4-9`); a fully paid future instalment is the common "paid ahead" case.
   - Open charges via **`PostingSupport.loadOpenChargesByLoan(LedgerRepositorySet, Collection<Long>)`** (from T-21 §6; batch form of `PostingSupport.loadOpenCharges`, `ledger/posting/PostingSupport.java:87-127`):
     - `penaltyDue` = open balance sum where `chargeType == PENALTY`; `bounceDue` = where `chargeType == BOUNCE`; `feeDue` = where `chargeType IN (PROCESSING_FEE, OTHER_FEE)`; `chargesDue` = `penaltyDue + bounceDue + feeDue`.
   - `totalDue` = `instalmentDue + chargesDue` (must equal `GET /api/loans/{id}/dues` `totalDue`); `maxCollectible` = `instalmentOutstanding + chargesDue` (`DuesCalculator.java:81-82`).
   - **Foreclosed / written-off rows show 0.00.** A `FORECLOSED` loan keeps the rebate as unpaid balance on its instalment rows (`PostingService` settlement check `ledger/posting/PostingService.java:464-481`: remaining instalment balance must equal the rebate). For any row whose `loanStatus IN ('FORECLOSED', 'WRITTEN_OFF')` the service sets `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `chargesDue` parts, `totalDue`, `maxCollectible` = `0.00`, `overdueInstalments = 0`, `nextDueDate = null` — the same rule as `T-21` (0.00 outstanding; rebated / written-off amounts are shown separately on the `T-21` statement, not here). (`WRITTEN_OFF` rows are excluded by rule 4; the rule is stated so the two screens never disagree.)
   - **Receipts & reversals (`T-38`):** `todayReceipts` = `POSTED` `loan_receipt` rows with `receipt_date = today` (`PENDING_CLEARANCE` excluded); `reversedReceiptIds` = `reverses_receipt_id` values on `POSTED` reversal rows.
     - `paidToday` (per loan) = `SUM(r.amount)` over `todayReceipts` for that loan where `r.reverses_receipt_id IS NULL` **and** `r.id NOT IN reversedReceiptIds`. A same-day payment reversed today cancels out (`paidToday = 0`); a prior-day receipt reversed today never makes `paidToday` negative (its reopened balance appears in `overdueEarlierDue` / `totalDue`).
   - `pastTenure` = `today.isAfter(loan.getEndDate())`.
7. **Collection status chip (derived, never stored).** Evaluated in this order:
   - `PAID_TODAY`: `paidToday > 0` and `totalDue == 0` (includes loans closed/foreclosed today by final payment).
   - `PARTIAL`: `paidToday > 0` and `totalDue > 0`.
   - `OVERDUE`: `paidToday == 0` and (`overdueEarlierDue > 0` or `penaltyDue + bounceDue > 0`).
   - `DUE`: `paidToday == 0`, `totalDue > 0` and not `OVERDUE` — covers `todayEmiDue > 0` and **fee-only** loans (unpaid `PROCESSING_FEE` / `OTHER_FEE` with no instalment due → `DUE`, never `OVERDUE`, never hidden).
   - `ADVANCE`: `totalDue == 0`, `paidToday == 0`, and `hasFuturePaid`.
   - `NOT_DUE`: `totalDue == 0`, `paidToday == 0`, and `!hasFuturePaid` (up-to-date non-daily loan on a non-due date, or `DAILY` loan on a skipped holiday/Sunday).
   - `status` query parameter accepts multiple comma-separated or repeated `DueLoanStatus` values, or `ALL`. **Default when omitted = `DUE,OVERDUE,PARTIAL,PAID_TODAY`**, sorted `totalDue,desc` (owner decision 1).
8. **Summary cards (`GET /api/collection/summary`).** Computed over **all** candidate loans (rule 4) matching the caller's scope + filters (`branchId`, `heldBy`), never just the current page:
   - `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`: sums across matching loans.
   - `collectedToday`: sum of `paidToday` across matching loans (net non-reversed receipts **dated** `today` by `receipt_date`, all modes, `>= 0`). Legacy counted by recorded time — Differs D15.
   - `priorDayReversedTodayAmount`: **within the scoped loans**, sum of `-r.amount` for `POSTED` reversal receipts with `r.receipt_date = today` whose original has `orig.receipt_date < today`.
   - `reversedTodayAmount`: **within the scoped loans**, sum of `-r.amount` for all `POSTED` reversal receipts dated `today` (same-day and prior-day).
   - `netMovementToday`: `collectedToday - priorDayReversedTodayAmount` = net `SUM(r.amount)` over all `POSTED` receipts dated `today` on the scoped loans.
   - `cashCollectedByMeToday`: `CashInHand.onDate(loanType, caller.userId(), today)` (`ledger/handover/CashInHand.java:47`, `T-37` — net `CASH_IN_HAND` journal lines by `entry_date = today`, cash only, **not** limited to scope or `branchIds()`). Label **"Cash collected by me today"**.
   - `loansDueCount`: count of matching loans with `totalDue > 0` or `paidToday > 0` (= size of the default Dues list).
   - `loansCollectedTodayCount`: count with `paidToday > 0` (`PAID_TODAY` + `PARTIAL`).
   - `loansPendingCount`: count with `totalDue > 0`.
9. **Search (`q`), `GROUP` fallback, and sorting (`dues`).** `q` is trimmed; length `1` or `> 60` → `400 INVALID_FILTER`; **an all-digit `q` needs 3+ characters** (`400 INVALID_FILTER` for 2 digits). `q` matches `LOWER(loan_number) LIKE %q%` **or** `borrower_id IN BorrowerNamePort.matchingIds(loanType, q)` (from T-21 §6: name, phone via the existing `phone_key` column `business/customers/domain/Customer.java:55-56`, customer number; **capped at 500 ids**). Beyond 500 borrower matches the extra borrowers are not searched (the user refines `q`); loan-number matches are never capped. For `GROUP` before `T-41`, `matchingIds` returns empty, so `q` matches `loan_number` only and `borrowerName`/`borrowerPhone` are `null`. Sort: `totalDue,desc` (default, tie-break `loanNumber,asc`), `loanNumber,asc`, `overdueInstalments,desc`.

**Collection history (`GET /api/collection/history`)**
10. **Cross-loan receipt history.** Paged `CollectionHistoryRow` ordered `receiptDate DESC, id DESC`:
    - Filters: `from` & `to` (default `today - 30 days` to `today`; `from > to` or span > 90 days → `400 INVALID_FILTER`), `branchId` (asserted for `BRANCH`; narrows for `ALL` / `OWN`), `collectedBy` (`loan_receipt.collected_by`; `OWN` with `!= caller` → `403 SCOPE_NOT_ALLOWED`), `mode`, `includeReversed` (default `true`; `false` excludes reversing rows and reversed originals), `q` (`receipt_number`, `loan_number`, or `BorrowerNamePort.matchingIds`; same length rules as rule 9; `GROUP` before `T-41`: receipt/loan number only).
    - **`mode` is validated against the `PaymentMode` enum** (`ledger/domain/PaymentMode.java:13-18`; the `loan_receipt.mode` column type, `ledger/domain/LoanReceiptBase.java:45-46`) — unknown value → `400 INVALID_FILTER`. Not validated against the active lookup list, so receipts in a mode later made inactive stay searchable (the lookup only gives labels).
    - Rows are built with `PostingSupport.buildReceiptSummary(...)` / `toAllocationItems(...)` (from T-21 §6; the same assembly `ReceiptQueryService` uses today at `ledger/posting/ReceiptQueryService.java:155-175`), so `REVERSED` status and allocation split never drift from `GET /api/loans/{id}/receipts`.
11. **`OWN` history in SQL (no load-and-filter in Java).** `LoanOwnership.heldPeriods(loanType, callerId, from, to)` returns the caller's held periods `(loanId, from, to)` clipped to the window (bounded by the caller's own assignment rows). The receipt query is: `POSTED` receipts with `receipt_date BETWEEN :from AND :to` **and** (`collected_by = :callerId` **or** `(loan_id = :l1 AND receipt_date BETWEEN :f1 AND :t1) OR …` per held period) plus the other filters. Exact dates are filtered in SQL; the page `COUNT` uses the **same predicate** (one JPA `Specification` for both). Index support: `ix_loan_receipt_collector_date (collected_by, receipt_date)` and `ix_loan_receipt_loan_date (loan_id, receipt_date)` (`db/migration/V2__T-07_core_and_ledger_tables.sql:381,383`). No branch receipts outside the predicate are read.

**Recording, penalties & phone layout (UI rules)**
12. **Reuse `T-08`, `T-10`, and `T-11` components — one write path.**
    - **Collect** is shown **only for open loans** (`loanStatus IN ('ACTIVE', 'OVERDUE', 'NPA')`) and when the user has `collection.record` — hidden on `CLOSED` / `FORECLOSED` rows shown as `PAID_TODAY`. It opens `CollectSheetDialog` embedding `RecordReceiptForm` (`T-08`) with live `useDues` preview, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, and `requestId` idempotency; on `T-37` `409 CASH_LIMIT_EXCEEDED` it keeps the inputs and shows the server detail. On success it shows `ReceiptCard` (`T-08`) and refreshes `summary` + `dues`.
    - **Penalties** opens `PenaltyDrawer` embedding `PenaltyListPanel` (`T-10`, `penalty.view` + `penalty.waive` `WaiveDialog`) and refreshes `summary` + `dues` on waiver.
    - Loan row shows `LoanStatusChip` (`T-11`) linking to `/app/loans/status?loanId={id}` when the user holds `loan.status.view`.
    - History receipt numbers link to `/app/receipts/:id`. No money math in the browser; formatting uses `shared/format`.
13. **Filter visibility (each filter hides itself without its permission).**
    - **Branch**: options from `GET /api/me/branches?permission=collection.view` (`account.branches`, `core/masters/api/MyBranchesController.java:22-23`; implicit grant `common/security/token/ImplicitGrants.java:20,42`). `ALL` scope gets all active workspace branches even with no `user_branch` rows (`core/masters/MyBranchesService.java:54-61`). Hidden for `OWN` and when the user lacks `account.branches`.
    - **Mode** (History): options from `GET /api/lookups/PAYMENT_MODE` (`lookup.read`, `core/settings/api/LookupController.java:24-25`). Hidden without `lookup.read`.
    - **Held by** (Dues) / **Collected by** (History): options from `/filters/collectors` for the selected branch (auto-selected when the user has exactly one branch; disabled until a branch is picked). Hidden for `OWN`; "Held by" hidden in `GROUP` until `T-42`.
14. **Phone layout (`N2`).** Below breakpoint `md`: compact summary strip + `FilterBar` filter drawer, `DueLoanCard` stack (≥44 px touch targets, large `Total Due`, `tel:` link hidden when phone missing, status chip, **Collect** + **Penalties**), phone History cards (`Receipt #`, date, amount, mode, collected by, status chip), full-screen `CollectSheetDialog` / bottom `PenaltyDrawer`.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `JG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`, `FG` = `fe-gl/src`, `FGC` = `fe-gl/src/GroupLoanComponents/Admin/Member-Loan-Applications/MemberLoanCollection`. *(Rules from `be-gl` / `fe-gl` come from **untested** legacy group code.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Agent sees covered loans only (no branch filter); AM sees own branches; Admin sees all + agent/branch/`UNASSIGNED` filters | `J/serviceimpl/collection/LoanAccessGuard.java:87-134` (agent `:103-110`); `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:936-945`; `F/pages/AgentCollection.jsx:262-286` | Yes via `collection.view` scope + `T-36` (`OWN` = holds only); `UNASSIGNED` filter dropped (Differs D10) |
| 2 | Business switches between `"daily"` and `"monthly"` modes on `AgentCollection.jsx` alongside redundant `Collections.jsx`; Group has a separate page | `F/pages/Collections.jsx:53-120`; `F/pages/AgentCollection.jsx:358-418`; `FGC/LoanCollectionPage.jsx:43-105` | Changed: one shared screen without monthly toggle (Differs D1, D11) |
| 3 | Daily screen lists `DAILY`-frequency loans only; monthly loans on a separate list | `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:923-930` | Changed: one list of all frequencies; non-due loans are `NOT_DUE` (Differs D11) |
| 4 | Summary cards: Today's EMI, Pending Earlier, Collected Today (EMI part), Customers Pending + Monthly cards | `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:751-810`; `F/pages/AgentCollection.jsx:325-347` | Changed: ledger totals + total `paidToday` + `CashInHand.onDate`; monthly cards dropped (Differs D7, D11) |
| 5 | "Collected today" = `PAYMENT_ADDED` transactions by **create time** (`createDate` in `[start, end)`) | `J/repository/collection/LoanTransactionRepository.java:191-198` (`sumEmiAndPaidGroupedByLoanBetween`) | Changed: by `receipt_date` (Differs D15) |
| 6 | Dues list shows customer name, phone (`tel:`), today EMI, earlier pending, penalty due, total due, `pastTenure`, status chip (`Paid`, `Partial`, `Due`) | `F/pages/AgentCollection.jsx:115-120,370-399`; `J/serviceimpl/collection/CollectionDueCalculator.java:58-97`; `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:923-988` | Changed: statuses per rule 7 (Differs D6) |
| 7 | Collect dialog records payment (`handleMarkAsPaid`) with payment mode, reference validation, EMI-only toggle, and inline receipt breakdown card | `F/pages/AgentCollection.jsx:84-101,568-634` | Yes, by embedding `T-08` `RecordReceiptForm` + `ReceiptCard` |
| 8 | History dialog with date range, agent/`loanId` filters, pagination (`ADMIN`/`AM` unrestricted across branches; agents own `createBy` only) | `J/controller/collection/PaymentCollectionController.java:72-87` (`:79`); `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:2115-2126`; `F/pages/Collections.jsx:78-120` | Changed: `OWN` also includes held-on-date receipts; `BRANCH` branch-limited; 90-day cap; `loanId` replaced by `q` (Differs D8, D9) |
| 9 | Penalty list inside collection (business: add / edit / history; group: waive) | `F/components/collections/PenaltySection.jsx:27-248` (add `:113`, edit `:143`, history `:155`, history dialog `:197`, save edit `:235-241`); also inline in `F/components/collections/EMICalendar.jsx:84,855`; group `FGC/GroupPenaltyList.jsx:156` (`gl-penalty-waive`) | Yes, via `T-10` `PenaltyListPanel` |
| 10 | Group dues endpoint filters EMIs by `DueLoanFilter` (state/region/centre/dates/frequency) and reads `roleName`/`loanType` params | `JG/controller/groupLoans/LoanEmiController.java:31-57`; `JG/serviceimpl/groupLoans/LoanEmiServiceImpl.java:163-210`; `JG/dto/groupLoans/LoanEmi/DueLoanFilter.java:1-25` | No: workspace/scope from the token (`T-03`); centre filter → `T-53`, period window → `T-26` (Differs D3, D12, D13) |
| 11 | Legacy edits `payment_collection` status directly (`/collections/status`) and imports Excel payments (`/import-excel`) | `J/controller/collection/PaymentCollectionController.java:231-244,271-276` | No: removed; reversals use `T-38` |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | 3 separate collection screens (`Collections`, `AgentCollection`, `LoanCollectionPage`) | One shared `/app/collection` screen for both loan types and all roles | `architecture.md` §2 & §9 |
| D2 | Reads stored `payment_collection` / `loan_schedule` cached totals | Derives dues from `loan_installment`, `loan_charge`, `loan_allocation`, and `loan_receipt` | `T-07`, `T-08`: single source of truth |
| D3 | Group `/api/loan-emi/due` reads `roleName` and `loanType` from query params | Uses `CurrentUser.loanType()` and the `collection.view` scope | `T-03`, `CLAUDE.md` rule 4/5 |
| D4 | `AgentCollection` uses bespoke filter pop-ups and modals | Shared `FilterBar` (`T-25`) and `T-06` menu + phone bar | `T-25`, `T-06`, `architecture.md` §9 |
| D5 | Business has no printable receipt from collection | Embeds `T-08` `ReceiptCard` + `/app/receipts/:id` + `T-38` reversal flow | `T-08`, `T-38`, `H5` |
| D6 | `"Paid"` ignores open penalty; `"Partial"` checks EMI collected today (`CollectionDueCalculator.java:58-97`) | `PAID_TODAY` needs `totalDue == 0`; `PARTIAL` counts any `paidToday > 0`; adds `OVERDUE`, `ADVANCE`, `NOT_DUE`; fee-only loans are `DUE` | Agents see open penalties/fees and non-due schedules accurately (owner decision 1) |
| D7 | Collected Today card sums only the EMI part (`PaymentCollectionServiceImpl.java:766-770,795`) | `collectedToday` = total `paidToday`; separate `cashCollectedByMeToday` from `CashInHand.onDate` | Reconciles total collection and daily cash handover separately |
| D8 | History: agents see only `createBy`; `ADMIN`/`AM` see all branches unfiltered; `loanId` filter (`PaymentCollectionController.java:79`, `PaymentCollectionServiceImpl.java:2115-2126`) | `OWN` history = `collectedBy == caller OR held on receiptDate`; `BRANCH` branch-limited; `q` replaces `loanId` | Agents keep receipts after a temporary cover; branch isolation (`Q8a`) |
| D9 | No max date span on history, no min length on search | 90-day cap; `q` ≥ 2 chars, all-digit `q` ≥ 3, borrower matches capped at 500 | Query performance |
| D10 | `LoanAccessGuard.java:126-128` supports `agentFilter=UNASSIGNED` | Dropped from Collection screen | Unassigned loans are managed on `/app/business/agent-allocation` (`T-36`) |
| D11 | Daily list is `DAILY` loans only, monthly loans and monthly target/collected cards on a separate view (`PaymentCollectionServiceImpl.java:923-930`, `AgentCollection.jsx:333-346`) | One list for every frequency (non-due ones are `NOT_DUE`, hidden by default); monthly cards dropped | Periodic efficiency and monthly analytics belong in Reports (`T-26`) |
| D12 | Group `DueLoanFilter` has state/region/centre cascade, `emiStartDate`/`emiEndDate`, `emiFrequency` (`DueLoanFilter.java:1-25`) | `FilterBar` with Branch only (`KNOWN_GAPS #2`); centre filter waits for `T-42` / `T-53` | Shared UI; no centre model yet |
| D13 | `H12` "due list: today or in a period" (`docs/base/features.md:120`; legacy group EMI date window) | `T-20` is today-only; period due lists move to `T-26` | Live balances cannot rebuild past dates (owner decision 4) |
| D14 | `B5` centre collection sheet assigned to `T-20` (`docs/base/open-questions.md:137`) | Deferred to new ticket `T-53` (depends on `T-42`) | No centres in `sn_group` yet (owner decision 2) |
| D15 | "Collected today" counts transactions by recorded time (`LoanTransactionRepository.java:191-198`) | Counts receipts by `receipt_date`; a back-dated receipt entered today is not in today's figure (it shows in History under its date) | Matches the ledger date used by posting, journals and cash handover (`T-08`, `T-37`) |

## 5. Database

No new domain or money tables. `T-20` adds one `sn_core.menu_item` row for the Collection screen.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.menu_item` | Changed (seed) | Insert `'collection-screen'` (`ITEM`, parent `'collection'`, path `'/app/collection'`, permission `'collection.view'`, `loan_type = 'BOTH'`, `sort_order = 400`, `phone_bar_allowed = 1`) |

> **Flyway version:** `V25` (`develop` is at `V22__T-12_foreclosure.sql`; this round reserves `T-34` = `V23`, `T-21` = `V24`, `T-20` = `V25`, `T-52` = `V26`). If built out of this order, renumber to the next free `V<n>` on `develop` before merge.

```sql
-- backend/src/main/resources/db/migration/V25__T-20_collection_menu.sql
-- T-20: Collection screen menu entry under the Collection group (phone-bar eligible, sort 400 before Record receipt 401).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type,
    sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'collection-screen', 'ITEM', g.id, 'menu.collection-screen', 'Collection',
       '/app/collection', 'rupee', p.id, 'BOTH', 400, 1, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'collection-screen');
```

Action seeds: **none**. `collection.view`, `collection.record`, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, `penalty.view`, `penalty.waive`, `collection.reversal.request`, `loan.status.view`, `lookup.read`, `account.branches` already exist (`V12`, `V15`, `V17`, `V18`, `V20`, `V5`). **No `role_phone_bar` seeds** (owner decision 3): `phone_bar_allowed = 1` lets `T-06` auto-fill the bar and admins pin it per role (`T-24`); no role names in migrations (`CLAUDE.md` rule 5).

Data from legacy: N/A (UI & query screen over existing ledger tables).

## 6. Domain / DTOs

No new JPA entities. **Used from T-21 §6 (built there, not redefined here):** `BorrowerNamePort.BorrowerSummary(Long id, String customerNumber, String name, String phone)`, `BorrowerNamePort.detailsOf(...)`, `BorrowerNamePort.matchingIds(...)` (phone via `phone_key`, numeric 3+ chars, cap 500 ids); `LoanOwnership.LoanHolder(agentUserId, agentName)`, `LoanOwnership.holdersOf(LoanType, Collection<Long>, LocalDate)` (returns exactly the user for whom `holds()` is true on that date; T-36 rule 16); `PostingSupport.loadOpenChargesByLoan(LedgerRepositorySet, Collection<Long>)`; `PostingSupport.buildReceiptSummary(...)` / `toAllocationItems(...)`.

`T-20`'s own additions:

| Class | Package | New/Changed | Fields / Methods |
|---|---|---|---|
| `LoanOwnership`, `LoanTypeOwnership`, `CompositeLoanOwnership` | `ledger.posting` | Changed (T-20 only) | Add `record HeldPeriod(Long loanId, LocalDate from, LocalDate to)` and `List<HeldPeriod> heldPeriods(LoanType, Long agentUserId, LocalDate from, LocalDate to)` (`default` → `List.of()`, like `heldLoanIds` at `LoanOwnership.java:12-14` / `LoanTypeOwnership.java:14-16`). Composite delegates; no provider (`GROUP` before `T-42`) → `List.of()` (fail closed). Contract: date `D` in `[from, to]` is inside a returned period **iff** `holds(loanType, loanId, agentUserId, D)` is true. |
| `BusinessLoanOwnership` | `business.agents` | Changed | Implements `heldPeriods` from one query on the agent's own rows (below); clips each row to `[from, to]` with effective end = earliest non-null of `end_date`, `planned_end_date` (T-36 rule 16, same predicate as `existsCovering`, `AgentLoanAssignmentRepository.java:36-48`); merges overlapping/adjacent periods per loan |
| `AgentLoanAssignmentRepository` | `business.agents.domain` | Changed | `findOverlapping(agentUserId, from, to)`: rows of that agent with `start_date <= :to AND (end_date IS NULL OR end_date >= :from) AND (planned_end_date IS NULL OR planned_end_date >= :from)` |
| `CollectionQueryService` | `ledger.collection` | New | Scoped `summary`, `dues`, `history`, `collectors` using SQL `GROUP BY`, batch ports, `CashInHand.onDate`, `StaffReadService.activeHoldersInBranch(LoanType, String, Long)` |
| `CollectionController` | `ledger.collection.api` | New | REST controller at `/api/collection` (`@PreAuthorize("hasAuthority('collection.view')")` on each method) |
| `CollectionSummaryDto` | `ledger.collection.api` | New | `date`, `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday`, `priorDayReversedTodayAmount`, `reversedTodayAmount`, `netMovementToday`, `cashCollectedByMeToday`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount` |
| `DueLoanRow`, `DueLoanStatus` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `loanStatus`, `agentUserId`, `agentName` (current holder from `holdersOf`; UI label "Held by"), `instalmentAmount`, `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `penaltyDue`, `bounceDue`, `feeDue`, `chargesDue`, `totalDue`, `maxCollectible`, `overdueInstalments`, `nextDueDate`, `paidToday`, `collectionStatus` (`DUE`, `OVERDUE`, `PARTIAL`, `PAID_TODAY`, `NOT_DUE`, `ADVANCE`), `pastTenure`, `endDate` |
| `CollectionHistoryRow` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerName`, `branchName`, `ReceiptSummary receipt` (`ledger/posting/api/ReceiptSummary.java:10-30`; `collectedBy` / `collectedByName` = "Collected by") |
| `CollectorOption` | `ledger.collection.api` | New | `id`, `label` — same shape as the frontend `CollectorOption` (`RecordReceiptForm.tsx:36-39`), mapped from `StaffReadService.StaffRef(id, displayName)` (`StaffReadService.java:97`) |
| `LoanInstallmentRepository`, `LoanReceiptRepository` (base + business/group) | `ledger.domain` | Changed | Instalment `GROUP BY loan_id` projection (rule 6); today's receipts `IN :loanIds`; receipt history via `JpaSpecificationExecutor` (rule 11, same `Specification` for page and count) |

## 7. Endpoints

Base path `/api/collection`. All endpoints check `collection.view` and require an active workspace (`CurrentUser.loanType() != null`, else `403 FORBIDDEN`); acting user & branches come from `CurrentUser`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/collection/summary` | `collection.view` | `?branchId=&heldBy=` | `200 CollectionSummaryDto` | 400 `INVALID_FILTER`, 403 `FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| GET | `/api/collection/dues` | `collection.view` | `?branchId=&heldBy=&status=&q=&page=&size=&sort=` (multi-valued `status`) | `200 Page<DueLoanRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/history` | `collection.view` | `?from=&to=&branchId=&collectedBy=&mode=&includeReversed=&q=&page=&size=` | `200 Page<CollectionHistoryRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/filters/collectors` | `collection.view` | `?branchId=` (required) | `200 List<CollectorOption>` (`[]` for `OWN`) | 400 `INVALID_FILTER` (no `branchId`), 403 |

Existing endpoints reused by the screen:
- `GET /api/loans/{loanId}/dues` & `POST /api/loans/{loanId}/receipts` (`collection.record`, `T-08`)
- `GET /api/loans/{loanId}/penalties` & `POST /api/loans/{loanId}/penalties/{chargeId}/waive` (`penalty.view` / `penalty.waive`, `T-10`)
- `GET /api/loans/{loanId}/receipts` & `GET /api/receipts/{id}` (`collection.view`, `T-08`) & `POST /api/receipts/{receiptId}/reversal-requests` (`collection.reversal.request`, `T-38`)
- `GET /api/me/branches?permission=collection.view` (`account.branches`, `MyBranchesController.java:22-23`)
- `GET /api/lookups/PAYMENT_MODE` (`lookup.read`, `LookupController.java:24-25`)

## 8. Service logic

1. **Resolve scope:** `user.loanType() != null` (else `403`). `scope = loanScopeGuard.resolveScope(user, COLLECTION_VIEW)`; `today = AppTime.today(clock)`.
   - `BRANCH`: `branchId != null` → `scope.assertBranch(branchId)` (`403`), target branches `{branchId}`; else `scope.branchParam()`.
   - `ALL`: `branchId` narrows (`ScopeFilter.narrowToBranch`, `ScopeFilter.java:46-57`); no branch predicate otherwise.
   - `OWN`: `heldBy` / `collectedBy` set and `!= user.userId()` → `403 SCOPE_NOT_ALLOWED`. `summary`/`dues`: `loanIds = loanOwnership.heldLoanIds(loanType, user.userId(), today)`, **no branch predicate**; `branchId` (if sent) is an extra `branch_id = :branchId` narrowing, never `403`.
   - Not `OWN` and `heldBy != null`: `loanIds = loanOwnership.heldLoanIds(loanType, heldBy, today)` intersected with the branch predicate.
2. **Dues & summary:** `@Transactional(readOnly = true)`:
   - Candidate loans: `loan_account` rows matching the scope predicate (and `loanIds` when set), optional `q` (rule 9), and rule 4's status predicate (`EXISTS` today's `POSTED` receipt for `CLOSED`/`FORECLOSED`). Empty `loanIds` → empty page / zero summary at once (summary still computes `cashCollectedByMeToday`).
   - **Scale:** designed for up to **2,000 open loans** per scoped query (`< 300 ms` p95). Fast path: `status=ALL` + `sort=loanNumber,asc` pages candidate rows in SQL (`COUNT` + `LIMIT/OFFSET`) and loads details for that page's `<= 100` ids only. Otherwise:
     1. One instalment `GROUP BY loan_id` query (rule 6);
     2. `PostingSupport.loadOpenChargesByLoan(repos, loanIds)` (from T-21 §6);
     3. `POSTED` receipts dated `today` `IN :loanIds`, plus their reversal targets' `receipt_date` (one query) for `priorDayReversedTodayAmount`; `CashInHand.onDate(loanType, user.userId(), today)` on `/summary`;
     4. For the page slice only: `BorrowerNamePort.detailsOf`, `BranchReadService.namesOf`, `LoanOwnership.holdersOf(loanType, pageLoanIds, today)` (all from T-21 §6 / existing).
   - Apply the foreclosed/written-off zeroing (rule 6), compute `collectionStatus` (rule 7), filter by `statuses` (default `DUE,OVERDUE,PARTIAL,PAID_TODAY`), sort, slice `Page<DueLoanRow>` (`size` 1–100). Summary counts (rule 8) come from the same in-memory row set before paging. If scoped open loans grow past ~2,000, log a `docs/KNOWN_GAPS.md` item to move `totalDue` filtering/sorting into SQL.
3. **History:** `@Transactional(readOnly = true)`:
   - Validate `from`/`to` (default `today.minusDays(30)..today`, span ≤ 90 days), `mode` (`PaymentMode.valueOf(mode.trim().toUpperCase(Locale.ROOT))`, failure → `400 INVALID_FILTER`), `q` (rule 9 lengths), `page >= 0`, `1 <= size <= 100`.
   - Build one `Specification<LoanReceipt>`: `status = POSTED`, `receiptDate BETWEEN from AND to`, scope predicate (`BRANCH`/`ALL`: join `loan_account.branch_id`; `OWN`: rule 11 — `periods = loanOwnership.heldPeriods(loanType, callerId, from, to)` once, then `collectedBy = callerId OR ⋁(loanId = p.loanId AND receiptDate BETWEEN p.from AND p.to)`; no periods → `collectedBy = callerId` only), optional `branchId`, `collectedBy`, `mode`, `includeReversed` (`reversesReceiptId IS NULL AND id NOT IN (SELECT reversesReceiptId …)`), `q`. `findAll(spec, pageable)` runs the page and the `COUNT` with the same predicate.
   - Map the page with `PostingSupport.buildReceiptSummary(...)` / `toAllocationItems(...)` (from T-21 §6) plus `BorrowerNamePort.detailsOf` and `BranchReadService.namesOf` in batch.
4. **Collectors:** `branchId == null` → `400 INVALID_FILTER`; `OWN` → `[]`; else `scope.assertBranch(branchId)` for `BRANCH`, then `staffReadService.activeHoldersInBranch(loanType, CollectionPermissions.COLLECTION_RECORD, branchId)` mapped to `CollectorOption(id, displayName)`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/collection/CollectionPage.tsx`, `DuesTab.tsx`, `DueLoanCard.tsx`, `CollectionSummaryCards.tsx`, `CollectSheetDialog.tsx`, `PenaltyDrawer.tsx`, `HistoryTab.tsx`, `collectionApi.ts` (imports `CollectorOption` from `features/ledger/receipts/RecordReceiptForm.tsx`, no new type), `frontend/src/shared/i18n/en/collection.json` |
| Route + required action | `/app/collection` (`collection.view`, `fallbackLanding: true`) in `appRoutes.ts` & `routes.tsx` |
| Menu entry | `collection-screen` under `collection` group (`sort_order = 400`, `phone_bar_allowed = 1`, `V25`). Existing `record-receipt` (`V12`, `sort_order = 401`, `/app/collection/receipt`) **stays** as the direct quick-collect route |
| Filters | Dues: Search, Status (multi), Branch, Held by. History: Search, date range, Branch, Collected by, Mode, Include reversed. Visibility per rule 13 |
| Replaces legacy screens | `Collections.jsx`, `AgentCollection.jsx`, `LoanCollectionPage.jsx` |

## 10. Edge cases

- `OWN` user with `heldBy`/`collectedBy` != self on `/summary`, `/dues`, `/history` → `403 SCOPE_NOT_ALLOWED`.
- `OWN` agent holding a loan in a branch **outside** their `branchIds()` → the loan appears in Dues and its receipts in History (holds only, rule 2).
- `BRANCH` user passing a foreign `branchId` → `403 FORBIDDEN` (summary, dues, history, collectors).
- `ALL`-scope user with empty `branchIds()` → sees all workspace loans; Branch filter lists all active workspace branches; `cashCollectedByMeToday` is their true `CashInHand.onDate` balance.
- `OWN` user holds `0` loans → empty Dues page; zero summary except `cashCollectedByMeToday`; collectors `[]`.
- `GROUP` before `T-41`/`T-42`: `ALL`/`BRANCH` return `sn_group` loans with `borrowerName`/`borrowerPhone`/`agentName` = `null` (`tel:` hidden, `q` = loan/receipt number only, "Held by" hidden); "Collected by" options work (workspace-aware `StaffReadService`); `OWN` dues/summary empty, history = `collectedBy == callerId` only.
- Up-to-date non-daily loan on a non-due day, or `DAILY` loan on a holiday: `NOT_DUE` (or `ADVANCE` when any future instalment — including a fully `PAID` one — has `paid_amount > 0`); hidden by default, shown with `status=ALL` / `NOT_DUE` / `ADVANCE`.
- Loan with only an unpaid `PROCESSING_FEE` (no instalment due, no penalty/bounce) → `DUE`, in the default list.
- Loan foreclosed today: instalment rows still carry the rebate, but the row shows `instalmentOutstanding = 0.00`, `maxCollectible = 0.00`, `totalDue = 0.00`, `PAID_TODAY`, Collect hidden.
- Final payoff closing a loan today → `PAID_TODAY`, Collect hidden. `WRITTEN_OFF` stays excluded.
- `PENDING_CLEARANCE` receipts are excluded from `paidToday` and `collectedToday`.
- Back-dated receipt (`receipt_date = today − 2`) entered today → not in `collectedToday`; in History under its date (Differs D15).
- Same-day reversal → `paidToday = 0`, `totalDue` restored. Prior-day reversal posted today → `paidToday >= 0`, increases `priorDayReversedTodayAmount` / `reversedTodayAmount` (scoped loans only), reduces `netMovementToday` (and `cashCollectedByMeToday` if `CASH`).
- Reversal posted today on a loan outside the caller's scope → not in that caller's reversed totals.
- History `mode=CHEQUE` when `CHEQUE` is inactive in the lookup → accepted (enum value); `mode=FOO` → `400`.
- 2-digit numeric `q` (e.g. `"98"`) → `400 INVALID_FILTER`; a name matching > 500 borrowers → first 500 borrower ids searched, loan-number matches unaffected.
- User without `lookup.read` → Mode filter hidden; History still works.
- Past collector no longer holding `collection.record` is not in the "Collected by" options, but their receipts still show (search by `q`).
- `RecordReceiptForm` gets `409 CASH_LIMIT_EXCEEDED` (`T-37`) → error inside `CollectSheetDialog`, inputs kept.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CollectionDueStatusTest` | `paidToday > 0, totalDue == 0` → `PAID_TODAY`; `paidToday > 0, totalDue > 0` → `PARTIAL`; `overdueEarlierDue > 0` or `penaltyDue > 0` or `bounceDue > 0` → `OVERDUE`; **fee-only (`feeDue > 0`, nothing else) → `DUE`**; `todayEmiDue > 0` only → `DUE`; `totalDue == 0, paidToday == 0, hasFuturePaid` → `ADVANCE`; `!hasFuturePaid` → `NOT_DUE`; `today > endDate` → `pastTenure`; `FORECLOSED` row with rebate balance → all instalment figures, `totalDue`, `maxCollectible` = `0.00` |
| U2 | `CollectionQueryValidationTest` | `q` length `1` or `> 60`, all-digit `q` of length 2, `from > to`, span > 90 days, invalid `status`/`sort`, `mode=FOO`, invalid `size` → `400 INVALID_FILTER` / `INVALID_PAGE_SIZE`; `mode=cheque` → accepted (`PaymentMode.CHEQUE`); null workspace → `403 FORBIDDEN`; collectors without `branchId` → `400` |
| U3 | `CollectionScopeTest` | `OWN` with foreign `heldBy` / `collectedBy` → `403 SCOPE_NOT_ALLOWED`; `BRANCH` with foreign `branchId` → `403 FORBIDDEN`; `OWN` with any `branchId` → narrows, no `403` |
| U4 | `BusinessLoanOwnershipHeldPeriodsTest` | Rows PERMANENT `[D-20, D-6]`, TEMPORARY `[D-5, planned D-3]` (not yet ended by job), PERMANENT `[D-1, open]` for the same agent and loan; window `[D-10, D]` → clipped rows `[D-10, D-6]`, `[D-5, D-3]`, `[D-1, D]`; adjacent rows merge, so the result is `[D-10, D-3]`, `[D-1, D]` (`D-2` not held); for every `D'` in the window `D' ∈ period ⇔ holds(...)`; `GROUP` via composite → `List.of()` |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `sn_core.menu_item` has `collection-screen` (`sort_order = 400`, `phone_bar_allowed = 1`, `/app/collection`, permission `collection.view`); no `role_phone_bar` rows for it; `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /summary` & `/dues` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `collection.view` (`ALL` / `BRANCH` / `OWN`) | `ALL` sees all branches; `BRANCH` sees assigned branches (`403` foreign `branchId`); `OWN` sees loans held on `today` (`T-36`), **including a held loan in a branch outside the agent's `branchIds()`**; `cashCollectedByMeToday` = `CashInHand.onDate` (`CASH` only, excludes `UPI`, includes prior-day `CASH` reversal) |
| I3 | `/dues` math parity + no-N+1 | `collection.view` | Every row's `totalDue` and `maxCollectible` equal `GET /api/loans/{id}/dues`; overdue EMI + open penalty + partial receipt today → exact figures & `PARTIAL`; Hibernate `Statistics` shows bounded statements (`<= 12`) on a 100-row page |
| I4 | `/dues` & `/summary` on final payoff (`CLOSED` today), **foreclosure today (`FORECLOSED`, rebate left on rows)**, back-dated receipt, waiver, same-day & prior-day reversals | `collection.view` | Closed-today loan → `PAID_TODAY`, `totalDue = 0`; foreclosed-today loan → `instalmentOutstanding = 0.00`, `maxCollectible = 0.00`, `totalDue = 0.00`, `PAID_TODAY` (not `PARTIAL`); back-dated receipt (`receipt_date = today − 2`) stays out of `paidToday`/`collectedToday` and shows in `/history`; same-day reversal restores `totalDue`, nets `paidToday`/`collectedToday` to `0`; prior-day reversal increments `priorDayReversedTodayAmount` and reduces `netMovementToday` without negative `paidToday`; a reversal today on a loan in another branch is **not** in a `BRANCH` user's `reversedTodayAmount` |
| I5 | `/dues` `q`, multi-status, `NOT_DUE`/`ADVANCE`, fee-only, sorts | `collection.view` | `q` finds by `loanNumber`, customer name, phone (`phone_key`), customer number; `1`-char `q` and 2-digit `q` → `400`; weekly loan on non-due day → `NOT_DUE` (excluded by default, shown under `status=ALL`); loan whose next instalment is fully **`PAID`** in advance → `ADVANCE`; fee-only loan → `DUE` and in the default list; default order `totalDue,desc`; each sort & multi-status (`DUE,OVERDUE`) verified |
| I6 | `/summary` counts | `collection.view` | Fixture of 6 loans (2 `DUE`, 1 `OVERDUE`, 1 `PARTIAL`, 1 `PAID_TODAY`, 1 `NOT_DUE`) → `loansDueCount = 5` (= default `/dues` `totalElements`), `loansCollectedTodayCount = 2`, `loansPendingCount = 4`; with `heldBy` filter counts cover only that holder's loans |
| I7 | `/history` filters & `OWN` exact dates | `collection.view` | Ordered `receiptDate DESC, id DESC`; caller held Loan X only on `[D-5, D-3]` → office receipts on `D-5..D-3` appear, `D-6`/`D-1` do not; `collectedBy = callerId` receipts always appear (also on loans never held, and on held loans outside `branchIds()`); `includeReversed=false` omits reversed & reversing; `mode=CHEQUE` filters, `mode=FOO` → `400`; `OWN` with foreign `collectedBy` → `403 SCOPE_NOT_ALLOWED`; `BRANCH` with foreign `branchId` → `403`; `totalElements` equals the number of matching rows (count uses the same predicate) |
| I8 | `/history` `OWN` statement count | `collection.view` (`OWN`) | Branch has 5,000 receipts; caller holds 300 loans with 400 held periods in the window; Hibernate `Statistics`: page request issues `<= 12` statements (constant per page; amended from 8 by the owner 2026-12-23: §8.3 itself needs 11), `entityLoadCount` for `LoanReceipt` ≤ page size (no branch-wide load) |
| I9 | `/filters/collectors` | `BRANCH`, `ALL` with no branches, `OWN`, `GROUP` | `BRANCH` + own branch → active staff with `collection.record` in that branch (system user excluded, inactive user excluded); foreign branch → `403`; `ALL` user with no `user_branch` rows + any `branchId` → that branch's collectors; `/api/me/branches?permission=collection.view` for that user lists all active workspace branches; `OWN` → `[]`; no `branchId` → `400`; `GROUP` workspace → staff whose `collection.record` role is `GROUP` or `BOTH` (non-empty) |
| I10 | `GROUP` workspace queries | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns `sn_group` loans (`borrowerName`/`borrowerPhone`/`agentName` = `null`, `q` = loan number only); `heldBy` returns empty; `OWN` → empty dues/summary, only `collectedBy == callerId` in `/history` |
| I11 | 403/401 for all 4 `/api/collection/**` endpoints | unprivileged / anon | `403` without `collection.view`; `401` without token |
| I12 | `ArchitectureTest` | — | Passes (`ledger` clean of `business`/`group`; every endpoint `@PreAuthorize`) |

**Playwright (`frontend/e2e/T-20-collection-screen.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `collection.view` + `collection.record` + `penalty.view` + `lookup.read` (`ALL`) | Open Collection from menu at `1280×800` | Summary cards (incl. "Cash collected by me today" and the three counts), `FilterBar`, Dues table; default request has no `status` (server default) and rows sorted by `totalDue` desc; **Collect** hidden on `PAID_TODAY` `CLOSED` row |
| P2 | same | Filter Dues by `q`, Status (`DUE,OVERDUE`, `ALL`), Branch, **Held by**; switch to **History**, set date range, **Collected by**, Mode, Include reversed | Query params `heldBy` / `collectedBy` sent on the right tab; labels "Held by" / "Collected by"; people dropdown disabled until a branch is picked and auto-filled for a one-branch user; URL keeps filters; History links to `/app/receipts/:id` |
| P3 | same | **Collect** → submit; also mocked `409 CASH_LIMIT_EXCEEDED` | `requestId` sent; 409 keeps inputs and shows the error in `CollectSheetDialog`; success shows `ReceiptCard` and refreshes Dues & Summary |
| P4 | same | **Penalties** → waive | Embedded `PenaltyListPanel` calls `GET /penalties` & `POST /waive`; refreshes Dues & Summary |
| P5 | `collection.view` (`OWN`) at `390×844` | Open Dues & History | `DueLoanCard` stack + History cards (no desktop table); Branch, Held by, Collected by hidden; `tel:` link present when phone exists; full-screen Collect sheet works |
| P6 | `collection.view` only (no `collection.record`, `penalty.view`, `lookup.read`) | Open Dues and History | Collect and Penalties hidden; Mode filter hidden; History still links to `/app/receipts/:id` |
| P7 | `collection.view` in `GROUP` workspace (`BRANCH`) | Open Dues and History | "Held by" hidden on Dues; "Collected by" shown on History; borrower column shows "—" |
| P8 | no `collection.view` | Go to `/app/collection` | Redirected to `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On Android / mobile browser (`Capacitor` APK or 360 px viewport), tap **Call** (`tel:`) and complete a cash receipt end-to-end | `tel:` opens dialer; bottom bar + full-screen Collect sheet fit without horizontal scroll or keyboard overlap |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the `V25` row from `sn_core.flyway_schema_history`):
```sql
DELETE FROM sn_core.role_phone_bar
 WHERE menu_item_id IN (SELECT id FROM sn_core.menu_item WHERE item_key = 'collection-screen');
DELETE FROM sn_core.menu_item WHERE item_key = 'collection-screen';
```
(The first statement removes any shortcuts admins pinned after release.) Data impact: none (no domain/money tables modified).

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md`: `sn_core.menu_item` (`collection-screen`, `V25`)
- [x] `docs/base/api.md`: the 4 `/api/collection/*` endpoints
- [x] `docs/base/screens.md`: Collection screen (`/app/collection`, desktop & phone layout, filter visibility)
- [x] `docs/base/features.md`: `H4` (line 111) — group "centres the user holds" scope → `T-42` / `T-53`; `H12` (line 120) — today's due list in `T-20`, period due list → `T-26`
- [x] `docs/base/open-questions.md`: `B5` (line 137) — owner answer column → `T-53` (depends on `T-42`)
- [x] `docs/architecture.md` §4: `LoanOwnership.heldPeriods` (T-20); `StaffReadService.activeHoldersInBranch` as the collector source
- [x] `docs/KNOWN_GAPS.md`: scale threshold not reached; the chunked dues load is gap 54

## 14. Assumptions
1. `T-08`, `T-10`, `T-11`, `T-25`, `T-33`, `T-36`, `T-37`, `T-38`, `T-06` are MERGED on `develop`; `T-21` merges before `T-20` starts and provides exactly the D1 names cited in §6.
2. No new permission codes or role seeds; `collection.record` defines who appears as a collector.
3. Collection (`/dues`, `/summary`) is a `today` screen; historical / period lists belong to `T-26`.
4. `cashCollectedByMeToday` reads `CashInHand.onDate` (`T-37`), so agent handover totals match to the paise.
5. In `GROUP`, `ALL`/`BRANCH` work on `sn_group` loans with `null` borrower/holder fields; `OWN` fails closed until `T-41` (`member`) and `T-42` (`centre_agent`).
6. ≤ 2,000 open loans per scoped query (`< 300 ms` p95); an agent's held periods in a 90-day window stay in the hundreds, so the OR-of-periods predicate stays one statement.
7. GPS (`latitude`/`longitude` on `ReceiptRequestDto`) stays optional.
8. Migration `V25`; renumber to the next free `V` on `develop` if built out of order.
9. Size stays **XL**; estimate ~16 days (was 18): shared ports moved to `T-21`, `B5` moved to `T-53`, offset by `heldPeriods` and the SQL history predicate.

## 15. Open questions

1. **Default Dues filter.** Default `/app/collection` Dues tab to today's actionable & paid loans, keeping multi-select `status` with `ALL`?
   *Decided by the owner 2026-12-22:* default `DUE, OVERDUE, PARTIAL, PAID_TODAY`, sorted `totalDue` desc; fee-only loans map to `DUE` (rules 7, U1, I5).
2. **Group centre collection sheet (`B5`).** `docs/base/open-questions.md:137` assigns `B5` to `T-20`, before centres exist. Defer it?
   *Decided by the owner 2026-12-22:* deferred to new ticket **`T-53`** (depends on `T-42`); update `open-questions.md:137` and `features.md` `H4` (§13, Differs D14).
3. **Phone bottom bar pin (`T-06`).** `phone_bar_allowed = 1` with no `role_phone_bar` seed rows?
   *Decided by the owner 2026-12-22:* phone bar allowed, **no** `role_phone_bar` seeds; rely on `T-06` auto-fill + `T-24` pinning (§5, I1).
4. **`H12` "instalments due today or in a period".** Today-only, or add a future window?
   *Decided by the owner 2026-12-22:* today-only; period due lists go to `T-26`; update `features.md:120` `H12` (§13, Differs D13).

**Confirmed by the owner 2026-12-22 at approval** (choices made in the revision):
- Two filter parameters: `heldBy` ("Held by", Dues) and `collectedBy` ("Collected by", History).
- An OWN user sending `branchId` gets a narrower list, never a 403.
- `/filters/collectors` requires `branchId`; an all-branches user picks a branch first.
