# T-20 — Collection screen with scope, receipts, penalty list; phone layout

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans (C5) — `docs/order-of-work.md` |
| Loan type | Both (shared `ledger` query APIs and React screen for `BUSINESS` and `GROUP`) |
| Branch | `feature/T-20-collection-screen` (from `develop`) |
| PR | #… |
| Depends on | `T-08` (MERGED #50), `T-10` (MERGED #56), `T-36` (MERGED #59), `T-06` (MERGED #43); decisions `Q8a`, `N2`, `D-03`, `D-10`, `A1`, `A2`, `A4` (all DECIDED) |
| Approved by / date | |

## 1. Requirement

Field agents and branch office staff need **one Collection screen** (`/app/collection`) that shows what is due today (and overdue earlier), lets them record receipts, inspect and waive penalties, and search past collection receipts — all governed by the user's data scope (`OWN`, `BRANCH`, `ALL`), with a **phone-friendly layout** for field agents (`N2`).

Today the repo has the posting engine and `RecordReceiptForm` (`T-08`), `PenaltyListPanel` (`T-10`), agent-to-loan ownership (`T-36`), and the server-driven menu and phone bottom bar (`T-06`), **but no unified Collection list/dues/history screen**: agents can only search one loan at a time by exact loan number on `/app/collection/receipt`. In legacy, business loans split collection across two redundant screens (`Collections.jsx` and `AgentCollection.jsx`) and group loans have a separate `LoanCollectionPage.jsx`.

`T-20` delivers:
- Scoped `ledger` read APIs (`/api/collection/summary`, `/api/collection/dues`, `/api/collection/history`, `/api/collection/filters/agents`) using batch queries (no N+1) and `ledger` SPI ports (`BorrowerDirectoryPort`, `LoanAssignmentLookupPort`) so `ledger` never imports `business` or `group`;
- One responsive `/app/collection` screen with **Dues** (default) and **History** tabs, shared `FilterBar` (`T-25`), embedded `RecordReceiptForm` + `ReceiptCard` (`T-08`), and embedded `PenaltyListPanel` (`T-10`);
- Phone layout (`xs`/`sm`, Capacitor-ready per `N2`) with card list, `tel:` call button, ≥44 px touch targets, full-screen collect sheet, and `collection-screen` menu item (`phone_bar_allowed = 1`).

Users: field agents (`OWN` scope, phone layout), branch cashiers and managers (`BRANCH` scope, desktop & phone), admins (`ALL` scope).

Out of scope: recording money outside `PostingService` (`T-08`), offline queue (`T-50`, waits on `T-20`), centre-level bulk collection (`B5`, after `T-42`), cash handover (`T-37`), legacy `agent-month` / `by-agent` reporting (`T-26`).

## 2. Business rules

All money values are `BigDecimal` (scale 2, `HALF_UP`). All dates use IST (`AppTime.today(clock)`). Acting user and workspace (`BUSINESS` / `GROUP`) come solely from `CurrentUsers.require()`.

**Scope & filters (Q8a)**
1. **Action & workspace.** All endpoints in `CollectionController` require `CollectionPermissions.COLLECTION_VIEW` (`collection.view`, seeded in `V12`) and an active workspace (`BUSINESS` or `GROUP`; null workspace → 403).
2. **Data scope (`collection.view`).** Resolved via `DataScopes.filter(CollectionPermissions.COLLECTION_VIEW)`:
   - `ALL`: all loans in the active workspace schema (`sn_business` or `sn_group`); optional `branchId` and `agentUserId` filters narrow the result.
   - `BRANCH`: only loans whose `branch_id` is in `CurrentUser.branchIds()`; passing a `branchId` outside `branchIds()` → 403 `FORBIDDEN`; optional `agentUserId` narrows within those branches.
   - `OWN`: for `summary`/`dues`, only loans held by `CurrentUser.userId()` on `today` (`AppTime.today(clock)`) via `LoanAssignmentLookupPort.loanIdsHeldBy(...)`, intersecting `CurrentUser.branchIds()`; for `history`, receipts where `receipt.collectedBy == CurrentUser.userId()` **or** the caller held the loan on `receipt.receiptDate` via `LoanAssignmentLookupPort.heldDatesByLoan(...)`, within `CurrentUser.branchIds()`. Passing `branchId` outside `branchIds()` → 403 `FORBIDDEN`. Passing `agentUserId` != `CurrentUser.userId()` → 403 `SCOPE_NOT_ALLOWED`.
   - When `GROUP` workspace has no group centre-agent provider yet (before `T-42`), `LoanAssignmentLookupPort` returns empty collections: `OWN` fails closed on `summary`/`dues` (empty loan set) and returns only `collectedBy == CurrentUser.userId()` receipts on `history`.

**Dues list & summary (`GET /api/collection/dues`, `GET /api/collection/summary`)**
3. **Open loans + loans with activity today.** Evaluates `loan_account` rows in the active workspace schema within scope where `status IN ('ACTIVE', 'OVERDUE', 'NPA')` **or** the loan has at least one `POSTED` `loan_receipt` dated `today` (`T-11` closes a loan immediately upon final payment, so including today's receipted loans keeps fully paid-off loans visible as `PAID_TODAY` for the rest of the day). (`CLOSED`, `FORECLOSED`, `WRITTEN_OFF` loans with no `POSTED` receipt dated `today` remain excluded.)
4. **Today-only operational snapshot (no `asOf` parameter).** Both `/api/collection/summary` and `/api/collection/dues` always evaluate as of server `today` (`AppTime.today(clock)`), because `loan_installment.paid_amount`, `loan_allocation`, and `loan_account.status` reflect live balances rather than historical snapshots (historical as-of-date reporting belongs to `T-26`).
5. **Batch dues calculation & receipt math (no N+1, same math as `DuesCalculator`).** For all matching candidate loans:
   - Load non-`PAID` `loan_installment` rows (`IN (:loanIds)`):
     - `todayEmiDue` = sum of `(amount_due - paid_amount)` for rows with `due_date = today`.
     - `overdueEarlierDue` = sum of `(amount_due - paid_amount)` for rows with `due_date < today`.
     - `instalmentDue` = `todayEmiDue + overdueEarlierDue` (`due_date <= today`).
     - `instalmentOutstanding` = sum of `(amount_due - paid_amount)` across all unpaid instalments (past, today, and future).
     - `nextDueDate` = earliest `due_date` among unpaid instalments (null if none).
     - `overdueInstalments` = count of unpaid instalments with `due_date < today`.
   - Load open `loan_charge` rows (`IN (:loanIds)`): `chargesDue` = sum of positive `(amount - SUM(allocations))` (`PENALTY` + `PROCESSING_FEE` + `OTHER_FEE` + `BOUNCE`, reduced by `WAIVER`/`REBATE` allocations, same as `ChargeBalanceSupport`). Also expose `penaltyDue` (open `PENALTY` balance) separately so the UI can show EMI + Penalties clearly.
   - `totalDue` = `instalmentDue + chargesDue`; `maxCollectible` = `instalmentOutstanding + chargesDue`.
   - **Unified receipt & reversal definitions (`T-38`):** Let `todayReceipts` be all `POSTED` `loan_receipt` rows with `receipt_date = today`, and let `reversedReceiptIds` be the set of `reverses_receipt_id` values present on `POSTED` reversal rows (`reverses_receipt_id IS NOT NULL`, whether created today or earlier).
     - `paidToday` (per loan) = sum of `r.amount` over `todayReceipts` for that loan where `r.reverses_receipt_id IS NULL` **and** `r.id NOT IN reversedReceiptIds`. Same-day payments reversed today cancel out (`paidToday = 0`, restoring `totalDue` and reverting status from `PAID_TODAY` to `DUE`/`OVERDUE`); prior-day receipts reversed today do **not** make `paidToday` negative on the loan row (their reopened balance appears in `overdueEarlierDue` / `totalDue`).
   - `pastTenure` = `today.isAfter(loan.getEndDate())`.
6. **Collection status chip (derived, never stored).**
   - `PAID_TODAY`: `paidToday > 0` and `totalDue == 0` (includes loans closed today by final payment).
   - `PARTIAL`: `paidToday > 0` and `totalDue > 0`.
   - `OVERDUE`: `paidToday == 0` and (`overdueEarlierDue > 0` or `chargesDue > 0`).
   - `DUE`: `paidToday == 0` and `overdueEarlierDue == 0 && chargesDue == 0 && todayEmiDue > 0`.
   - `ADVANCE`: `totalDue == 0` and `paidToday == 0` (paid ahead); included only when `status` is `ALL` (or omitted), excluded under `DUE`, `OVERDUE`, `PARTIAL`, and `PAID_TODAY`.
7. **Summary cards (`GET /api/collection/summary`).** Computed over **all** candidate loans (rule 3) matching the caller's scope + filters (`branchId`, `agentUserId`), never just the current page:
   - `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`: sums across all matching candidate loans.
   - `collectedToday`: sum of `paidToday` across all matching candidate loans — i.e., net non-reversed collections whose original `receipt_date = today` (always `>= 0`; same-day reversals reduce it to `0`).
   - `reversedTodayAmount`: sum of `-r.amount` for all `POSTED` `T-38` reversal receipts (`reverses_receipt_id IS NOT NULL`) dated `today` across scoped loans (shown as secondary indicator when `> 0`, covering both same-day and prior-day receipts reversed today).
   - `netMovementToday`: `collectedToday - priorDayReversedTodayAmount` = exact `SUM(r.amount)` over all `POSTED` receipts dated `today` across scoped loans (matches the daily journal movement).
   - `collectedByMeToday`: `SUM(r.amount)` over non-reversed `POSTED` receipts originally dated `today` with `r.collected_by = CurrentUser.userId()` within `CurrentUser.branchIds()` (matches what the caller physically collected today for `T-37` cash handover, regardless of loan assignment).
   - `loansDueCount`: count of matching loans with `totalDue > 0` or `paidToday > 0`.
   - `loansCollectedTodayCount`: count of matching loans with `paidToday > 0` (equals `PAID_TODAY` + `PARTIAL` loans).
   - `loansPendingCount`: count of matching loans with `totalDue > 0`.
8. **Search (`q`), `GROUP` fallback, and sorting (`dues`).** `q` (when ≥ 2 chars, trimmed; 1 char → 400 `INVALID_FILTER`) matches `loan_number` prefix/substring OR borrower name/phone via `BorrowerDirectoryPort.matchingBorrowerIds(loanType, q)`. For `LoanType.GROUP` (before `T-41` exists), `BorrowerDirectoryPort` returns empty collections (`borrowerName` and `borrowerPhone` are `null`, and `q` matches `loan_number` only). Sort supports `totalDue,desc` (default: highest due first, then `loanNumber,asc`), `loanNumber,asc`, or `overdueInstalments,desc`.

**Collection history (`GET /api/collection/history`)**
9. **Cross-loan receipt history.** Returns paged `CollectionHistoryRow` ordered `receiptDate DESC, id DESC`:
   - Filters: `from` & `to` (default: `today - 30 days` to `today`; if `from > to` or span > 90 days → 400 `INVALID_FILTER`), `branchId` (asserted in scope), `agentUserId` (filters by `collected_by`, or rejected with 403 `SCOPE_NOT_ALLOWED` if `OWN` scope and != caller), `mode` (`PAYMENT_MODE` code), `includeReversed` (default `true`; when `false`, excludes reversing rows and reversed original rows), `q` (matches `receipt_number`, `loan_number`, or borrower name/phone; for `GROUP` before `T-41`, matches `receipt_number` or `loan_number` only).
   - Uses `T-08`/`T-38` status derivation (`reversedIds` set marks original receipts `REVERSED`; reversing rows carry `reversal = true`).
   - `OWN` scope on `history`: a receipt is included iff `receipt.collectedBy == caller.userId()` **or** `caller.userId()` held `receipt.loanId` on that exact `receipt.receiptDate` (via `LoanAssignmentLookupPort.heldDatesByLoan(...)`). An agent never sees office receipts from before or after an assignment window on that loan.

**Recording, penalties & phone layout (UI rules)**
10. **Reuse `T-08` and `T-10` components — one write path.**
    - Clicking **Collect** opens `CollectSheetDialog` embedding `RecordReceiptForm` (`T-08`) with live `useDues` preview, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, and `requestId` idempotency. On success, shows `ReceiptCard` (`T-08`) with Print/Done and refreshes `summary` + `dues`.
    - Clicking **Penalties** opens `PenaltyDrawer` embedding `PenaltyListPanel` (`T-10`, `penalty.view` + `penalty.waive` `WaiveDialog`) and refreshes `summary` + `dues` when a penalty is waived.
    - No money math is done in the browser; all figures come from the server and format via `shared/format` (`formatMoney`, `formatDate`).
11. **Phone layout (`N2`).** Below breakpoint `md`, the screen switches automatically (via `useMediaQuery(theme.breakpoints.down('md'))`) to:
    - Single-column compact summary strip + `FilterBar` search + filter drawer;
    - `DueLoanCard` stack with ≥44 px touch targets, large `Total Due`, tap-to-call `tel:` button (digits sanitised, hidden when phone missing), status chip, and full-width **Collect** + **Penalties** buttons;
    - Full-screen (`fullScreen`) `CollectSheetDialog` and bottom `PenaltyDrawer`.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `JG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`, `FG` = `fe-gl/src`. *(Group legacy rules are untested in legacy.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Agent sees own loans only; branch manager sees own branches; admin sees all + agent/branch filters | `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:936-945`; `F/pages/AgentCollection.jsx:262-286` | Yes, via `collection.view` `DataScopes` + `T-36` (rule 2) |
| 2 | Two separate business screens (`Collections.jsx` & `AgentCollection.jsx`) + separate group screen (`LoanCollectionPage.jsx`) | `F/pages/Collections.jsx:53-120`; `F/pages/AgentCollection.jsx:358-428`; `FG/.../LoanCollectionPage.jsx:43-105` | Changed: one screen for both loan types and all roles |
| 3 | Summary cards: Today's EMI, Pending Earlier, Collected Today, Customers Pending | `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:751-780`; `F/pages/AgentCollection.jsx:325-347` | Yes, computed from ledger tables (rule 7) |
| 4 | Dues list shows customer name, phone (`tel:` call link), today EMI, earlier pending, penalty due, total due, `pastTenure`, status chip (`Paid`, `Partial`, `Due`) | `F/pages/AgentCollection.jsx:115-120,370-399`; `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:923-980` | Yes, adding `OVERDUE` chip and batch dues (rules 5–6, 11) |
| 5 | Collect sheet opens on the row with breakdown, payment mode, reference requirement, EMI-only toggle, and success card | `F/pages/AgentCollection.jsx:84-101,384-390` | Yes, by embedding `T-08` `RecordReceiptForm` + `ReceiptCard` |
| 6 | History dialog with date range, agent filter, and pagination (`/payment-collection/history`) | `J/controller/collection/PaymentCollectionController.java:72-87`; `F/pages/Collections.jsx:78-120` | Yes, as History tab via `GET /api/collection/history` (rule 9) |
| 7 | Penalty list + waive embedded inside collection | `F/components/collections/PenaltySection.jsx`; `FG/.../GroupPenaltyList.jsx` | Yes, by embedding `T-10` `PenaltyListPanel` |
| 8 | Group dues endpoint accepts `roleName` and `loanType` as query parameters | `JG/controller/groupLoans/LoanEmiController.java:31-57` | No: workspace and scope come solely from JWT (`T-03`) |
| 9 | Legacy edits `payment_collection` status directly (`/collections/status`) and imports Excel payments (`/import-excel`) | `J/controller/collection/PaymentCollectionController.java:231-244,271-276` | No: removed; reversals use `T-38` |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | 3 separate collection screens (`Collections`, `AgentCollection`, `LoanCollectionPage`) | One shared `/app/collection` screen for both loan types and all roles | `architecture.md` §2 & §9: shared screens, responsive phone layout (`N2`) |
| D2 | Reads stored `payment_collection` / `loan_schedule` cached totals | Derives dues in batch from `loan_installment`, `loan_charge`, `loan_allocation`, and `loan_receipt` | `T-07`, `T-08`: single source of truth for money |
| D3 | Group `/api/loan-emi/due` reads `roleName` and `loanType` from query params | Uses `CurrentUser.loanType()` and `DataScopes.filter('collection.view')` | `T-03`, `CLAUDE.md` rule 5 |
| D4 | `AgentCollection` uses bespoke filter pop-ups and modals | Uses shared `FilterBar` (`T-25`) and `T-06` menu + phone bar | `T-25`, `T-06`, `architecture.md` §9 |
| D5 | Business has no printable receipt from collection | Embeds `T-08` `ReceiptCard` + `/app/receipts/:id` + `T-38` reversal flow | `T-08`, `T-38`, `H5` |

## 5. Database

No new domain or money tables are created. `T-20` adds one `sn_core.menu_item` row for the Collection screen.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.menu_item` | Changed (seed) | Insert `'collection-screen'` (`ITEM`, parent `'collection'`, path `'/app/collection'`, permission `'collection.view'`, `loan_type = 'BOTH'`, `sort_order = 400`, `phone_bar_allowed = 1`) |

> **Flyway version note:** Drafted as `V21` (latest on `main` is `V20__T-38_receipt_reversal_request.sql`). Unmerged branches `T-37`, `T-12`, and `T-34` may land earlier — renumber to the next free `V<n>` at `/build` time.

```sql
-- backend/src/main/resources/db/migration/V21__T-20_collection_menu.sql
-- T-20: Collection screen menu entry under the Collection group (phone-bar eligible, sort 400 before Record receipt).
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

Action seeds: none (`collection.view`, `collection.record`, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, `penalty.view`, `penalty.waive`, `collection.reversal.request` already exist from `V12`, `V15`, `V20`).

Data from legacy: N/A (UI & query screen over existing ledger tables).

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `BorrowerDirectoryPort` | `ledger.posting` | New | SPI port: `Map<Long, BorrowerInfo> infoOf(LoanType, Collection<Long> borrowerIds)` (`BorrowerInfo(id, name, phone)`) and `Set<Long> matchingBorrowerIds(LoanType, String q)` |
| `CustomerBorrowerDirectoryPort` | `business.customers` | New | Implements `BorrowerDirectoryPort` for `LoanType.BUSINESS` (batch query on `sn_business.customer`; returns empty collections for `GROUP` until `T-41`) |
| `LoanAssignmentLookupPort` | `ledger.posting` | New | SPI port: `Set<Long> loanIdsHeldBy(LoanType, Long agentUserId, LocalDate onDate)`, `Map<Long, Set<LocalDate>> heldDatesByLoan(LoanType, Long agentUserId, Collection<Long> loanIds, LocalDate from, LocalDate to)`, `Map<Long, AgentHolder> holdersOf(LoanType, Collection<Long> loanIds, LocalDate onDate)`, `List<CollectorOption> listCollectors(LoanType, Collection<Long> branchIds)` |
| `BusinessLoanAssignmentLookupPort` | `business.agents` | New | Implements `LoanAssignmentLookupPort` for `LoanType.BUSINESS` via `agent_loan_assignment` + `StaffReadService`; returns empty collections for `GROUP` until `T-42` |
| `CollectionQueryService` | `ledger.collection` | New | Scoped `summary`, `dues`, `history`, `listAgents` using batch SQL/JPA queries |
| `CollectionController` | `ledger.collection.api` | New | REST controller at `/api/collection` (`@PreAuthorize("hasAuthority('collection.view')")`) |
| `CollectionSummaryDto` | `ledger.collection.api` | New | `date` (`today`), `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday`, `reversedTodayAmount`, `netMovementToday`, `collectedByMeToday`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount` |
| `DueLoanRow`, `DueLoanStatus` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `loanStatus`, `agentUserId`, `agentName`, `instalmentAmount`, `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `penaltyDue`, `chargesDue`, `totalDue`, `maxCollectible`, `overdueInstalments`, `nextDueDate`, `paidToday`, `collectionStatus` (`DUE`, `OVERDUE`, `PARTIAL`, `PAID_TODAY`, `ADVANCE`), `pastTenure`, `endDate` |
| `CollectionHistoryRow` | `ledger.collection.api` | New | `receiptId`, `receiptNumber`, `loanId`, `loanNumber`, `borrowerName`, `branchName`, `receiptDate`, `recordedAt`, `amount`, `mode`, `modeLabel`, `reference`, `emiOnly`, `status`, `collectedBy`, `collectedByName`, `penaltyApplied`, `feeApplied`, `interestApplied`, `principalApplied`, `reversal` |
| `CollectorOption` | `ledger.collection.api` | New | `userId`, `name` |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | Add batch projection/filter queries `IN :loanIds`, today-receipted loan candidates, and scoped receipt history queries (`@NoRepositoryBean` + concrete repositories) |

## 7. Endpoints

Base path `/api/collection`. All endpoints check `CollectionPermissions.COLLECTION_VIEW` (`collection.view`) and active workspace; acting user & branches come from `CurrentUser`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/collection/summary` | `collection.view` | `?branchId=&agentUserId=` | `200 CollectionSummaryDto` | 400 `INVALID_FILTER`, 403 `FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| GET | `/api/collection/dues` | `collection.view` | `?branchId=&agentUserId=&status=&q=&page=&size=&sort=` | `200 Page<DueLoanRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/history` | `collection.view` | `?from=&to=&branchId=&agentUserId=&mode=&includeReversed=&q=&page=&size=` | `200 Page<CollectionHistoryRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/filters/agents` | `collection.view` | `?branchId=` | `200 List<CollectorOption>` (`[]` for `OWN` scope or `GROUP` before `T-42`) | 403 |

Existing endpoints reused directly by the Collection screen:
- `GET /api/loans/{loanId}/dues` & `POST /api/loans/{loanId}/receipts` (`collection.record`, `T-08`)
- `GET /api/loans/{loanId}/penalties` & `POST /api/loans/{loanId}/penalties/{chargeId}/waive` (`penalty.view` / `penalty.waive`, `T-10`)
- `GET /api/receipts/{id}` (`collection.view`, `T-08`) & `POST /api/receipts/{receiptId}/reversal-requests` (`collection.reversal.request`, `T-38`)
- `GET /api/me/branches?permission=collection.view` (`account.branches`, `T-25`)
- `GET /api/lookups/PAYMENT_MODE` (`lookup.read`, `T-32`)

## 8. Service logic

1. **Resolve scope (`resolveCollectionScope`):** Read `DataScopes.filter(CollectionPermissions.COLLECTION_VIEW)` with `today = AppTime.today(clock)`.
   - If `branchId != null`: call `scope.assertBranch(branchId)` (403 if outside allowed branches) and narrow target branch set to `{branchId}`.
   - If `scope.isOwn()`: if `agentUserId != null && !agentUserId.equals(user.userId())` → 403 `SCOPE_NOT_ALLOWED`; for `summary`/`dues` resolve held loan ids via `LoanAssignmentLookupPort.loanIdsHeldBy(loanType, user.userId(), today)`.
   - If not `OWN` and `agentUserId != null`: for `summary`/`dues` resolve held loan ids via `LoanAssignmentLookupPort.loanIdsHeldBy(loanType, agentUserId, today)`.
   - `GROUP` fallback: `BusinessLoanAssignmentLookupPort` and `CustomerBorrowerDirectoryPort` serve `LoanType.BUSINESS`; for `LoanType.GROUP` (prior to `T-41`/`T-42`), all `LoanAssignmentLookupPort` and `BorrowerDirectoryPort` methods return empty sets/maps/lists (fail-closed for `OWN`, `null` borrower/agent metadata and `[]` agent dropdown for `BRANCH`/`ALL`).
2. **Dues & summary (`dues`, `summary`):** `@Transactional(readOnly = true)`:
   - Candidate loans: `loan_account` rows in target branches (and optional held `loanIds`) matching optional `q` (`loanNumber` OR `borrowerId IN matchingBorrowerIds`) where `status IN ('ACTIVE', 'OVERDUE', 'NPA')` **or** `EXISTS (SELECT 1 FROM loan_receipt r WHERE r.loan_id = loan.id AND r.status = 'POSTED' AND r.receipt_date = :today)`. If `loanIds` filter is empty → return empty page / zero summary immediately.
   - **Scale & query fast-path:** Designed for up to **2,000 open loans** per scoped query (< 300 ms target p95).
     - When `dues` is called with `(status == null || status == ALL)` and `sort == loanNumber,asc`, fetch the `COUNT` + `LIMIT/OFFSET` page of `loan_account` rows directly in SQL and execute the 5 batch detail queries only for that single page's `loanIds` (`<= 100`).
     - For `summary` and derived `status` filters / computed sorts (`totalDue,desc`, `overdueInstalments,desc`), load light scalar projections across candidate loans in 5 batch queries (`IN :loanIds`, max 2,000 rows per chunk):
       1. Non-`PAID` `loan_installment` balance projection (`loanId, dueDate, amountDue - paidAmount`);
       2. Open `loan_charge` rows + allocations (`ChargeBalanceSupport`);
       3. `POSTED` `loan_receipt` rows dated `today` + `reversedReceiptIds` (`reverses_receipt_id IS NOT NULL` across `loanIds`), plus `collectedByMeToday` (`collected_by = callerId` across `CurrentUser.branchIds()`, originally dated `today` and not in `reversedReceiptIds`);
       4. `BorrowerDirectoryPort.infoOf` + `BranchReadService.namesOf`;
       5. `LoanAssignmentLookupPort.holdersOf(loanType, loanIds, today)`.
   - Compute per-loan figures in memory (rule 5); filter by derived `collectionStatus`; sort and slice `Page<DueLoanRow>` (`size` 1–100). If a deployment's open loans per scope grow past ~2,000, log a follow-up in `docs/KNOWN_GAPS.md` to move `totalDue` aggregation into SQL.
3. **History (`history`):** `@Transactional(readOnly = true)`:
   - Validate `from` / `to` (default `today.minusDays(30)..today`, span ≤ 90 days), `mode` (`LookupService.exists("PAYMENT_MODE", mode)` when set), `page >= 0`, `1 <= size <= 100`.
   - Fetch `POSTED` `loan_receipt` rows joined with `loan_account` filtered by target branches, `receiptDate BETWEEN from AND to`, optional `agentUserId` (`collectedBy`), optional `mode`, `includeReversed` (via `reversedIds` / `reversesReceiptId IS NULL`), and optional `q`.
   - For `OWN` scope: collect candidate `(loanId)` values in `[from, to]` (or batch-load `Map<Long, Set<LocalDate>> heldDates = loanAssignmentLookupPort.heldDatesByLoan(loanType, callerId, branchCandidateLoanIds, from, to)` once per call) and include a receipt iff `receipt.collectedBy.equals(callerId)` **or** `heldDates.getOrDefault(receipt.loanId, Set.of()).contains(receipt.receiptDate)` — applying exact per-receipt-date ownership before paginating in SQL/keyset or bounded slice.
   - Batch-load allocations, reversed receipt ids, staff names (`StaffReadService`), borrower names (`BorrowerDirectoryPort`), branch names (`BranchReadService`), and payment mode labels (`LookupService`).

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/collection/CollectionPage.tsx`, `DuesTab.tsx`, `DueLoanCard.tsx`, `CollectionSummaryCards.tsx`, `CollectSheetDialog.tsx`, `PenaltyDrawer.tsx`, `HistoryTab.tsx`, `collectionApi.ts`, `frontend/src/shared/i18n/en/collection.json` |
| Route + required action | `/app/collection` (`collection.view`, `fallbackLanding: true`) in `appRoutes.ts` & `routes.tsx` |
| Menu entry | `collection-screen` under `collection` group (`sort_order = 400`, `phone_bar_allowed = 1`, `V21`) |
| Replaces legacy screens | `Collections.jsx`, `AgentCollection.jsx`, `LoanCollectionPage.jsx` |

## 10. Edge cases

- `OWN` user with `agentUserId` of another agent in query → 403 `SCOPE_NOT_ALLOWED`.
- `BRANCH` user passing another branch's `branchId` → 403 `FORBIDDEN`.
- `OWN` user holds 0 loans → `summary` returns all zeros; `dues` returns empty page; `filters/agents` returns `[]`.
- `GROUP` workspace before `T-42` centres exist: `ALL` and `BRANCH` scopes work for any `sn_group` loans; `OWN` returns empty (fail-closed).
- Borrower phone missing/null → `tel:` call button hidden on phone card (never `tel:null`).
- Same-day vs prior-day receipts reversed via `T-38` (`receipt_date = today`): same-day reversal reduces `paidToday`, `collectedToday`, and `loansCollectedTodayCount` to `0` and restores `totalDue`; prior-day reversal posted today keeps `paidToday >= 0` for the loan while reducing `netMovementToday` and raising `reversedTodayAmount`.
- `GROUP` workspace before `T-41`/`T-42`: `ALL` and `BRANCH` scopes return `sn_group` loans with `borrowerName = null`, `borrowerPhone = null`, `agentName = null` (`tel:` call button hidden; `q` matches `loanNumber`/`receiptNumber` only; `filters/agents` returns `[]`). `OWN` fails closed (`dues`/`summary` empty; `history` returns `collectedBy == callerId` only).
- `RecordReceiptForm` embedded in `CollectSheetDialog` receives a `409 CASH_LIMIT_EXCEEDED` (`T-37`) or `409 CONFLICT` → displayed cleanly inside the sheet without losing form inputs; `requestId` stays stable across retry of identical inputs (`T-08`).
- `q` of 1 character or date span > 90 days on `history` → 400 `INVALID_FILTER`.
- User holds `collection.view` without `collection.record` or `penalty.view` → Dues list and History tab open read-only; **Collect** and **Penalties** buttons are hidden (`<Can>`).
- `OWN` summary displays `collectedByMeToday` (receipts personally collected by caller, matching `T-37` handover) alongside `collectedToday` (collections on scoped loans) so office payments on held loans and collections on covered loans are never conflated.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CollectionDueStatusTest` | Derived status: `paidToday > 0, totalDue == 0` → `PAID_TODAY`; `paidToday > 0, totalDue > 0` → `PARTIAL`; `overdueEarlierDue > 0` → `OVERDUE`; `todayEmiDue > 0` only → `DUE`; `today > endDate` → `pastTenure = true` |
| U2 | `CollectionQueryValidationTest` | `q` length 1, `from > to`, span > 90 days, invalid `status`/`mode`, invalid `size` → 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE` |
| U3 | `CollectionScopeTest` | `OWN` with another `agentUserId` → 403 `SCOPE_NOT_ALLOWED`; `BRANCH` with out-of-scope `branchId` → 403 `FORBIDDEN` |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `sn_core.menu_item` contains `collection-screen` (`sort_order = 400`, `phone_bar_allowed = 1`, `/app/collection`); `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/collection/summary` & `/dues` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `collection.view` (`ALL` / `BRANCH` / `OWN`) | `ALL` sees all branches; `BRANCH` sees only assigned branch; `OWN` sees only loans assigned via `T-36` on `today` (temporary cover ending yesterday excluded, active cover today included); `collectedByMeToday` reflects `collected_by = callerId` independently of held-loan `collectedToday` |
| I3 | `GET /api/collection/dues` math & status chips | `collection.view` | Loan with overdue instalment + open penalty + partial receipt today returns exact `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `paidToday`, `collectionStatus = PARTIAL`, `borrowerName`, `borrowerPhone`, `agentName`; older `CLOSED`/`WRITTEN_OFF` loans with no receipt today excluded |
| I4 | `GET /api/collection/dues` & `/summary` on final payoff (`CLOSED` today) + waiver + same-day & prior-day reversals | `collection.view` | Final payment that transitions `loan_account.status` to `CLOSED` today still shows in `dues` with `totalDue = 0`, `collectionStatus = PAID_TODAY`; same-day reversal sets `paidToday = 0`, `collectedToday = 0`, `loansCollectedTodayCount = 0` and restores `totalDue`; prior-day receipt reversed today increments `reversedTodayAmount` and reduces `netMovementToday` without making `paidToday` negative |
| I5 | `GET /api/collection/dues` search `q` & `status` filter & paging | `collection.view` | `q` finds by `loanNumber`, `borrowerName`, and `borrowerPhone`; `status=OVERDUE` filters accurately across pages; `status=ALL` + `sort=loanNumber,asc` pages cleanly |
| I6 | `GET /api/collection/history` (date range, `agentUserId`, `mode`, `includeReversed`, `OWN` exact `receiptDate` scope) | `collection.view` | Returns paged receipts across loans ordered `receiptDate DESC, id DESC`; if `callerId` held a loan only on `[D-5, D-3]`, office receipts on `D-5..D-3` appear while office receipts on `D-6` or `D-1` do **not**, and receipts with `collectedBy = callerId` always appear; `includeReversed=false` omits reversed & reversing rows |
| I7 | `GET /api/collection/filters/agents` | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns branch collectors; `OWN` returns `[]` |
| I8 | `GROUP` workspace queries | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns `sn_group` loans with `borrowerName = null`, `borrowerPhone = null`, `agentName = null`, `q` matching `loanNumber` only, and `filters/agents` returning `[]`; `OWN` returns empty dues/summary (fail-closed until `T-42`) |
| I9 | 403 for each of the 4 `/api/collection/**` endpoints without `collection.view`; 401 without token | unprivileged user / anon | `403` / `401` |
| I10 | `ArchitectureTest` | — | Passes (`ledger` does not depend on `business` or `group`) |

**Playwright (`frontend/e2e/T-20-collection-screen.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `collection.view` + `collection.record` + `penalty.view` (`ALL`) | Open Collection from menu at desktop (`1280×800`) | Summary cards, `FilterBar` (Search, Branch, Agent, Status), and Dues table rendered; money formatted in ₹ |
| P2 | same | Filter by Search, Status `OVERDUE`, Branch, Agent; clear filters | Requests carry query params; URL preserves filters |
| P3 | same | Click **Collect** on a due row → submit receipt in `CollectSheetDialog` | Embedded `RecordReceiptForm` calls `GET /dues` & `POST /receipts` with `requestId`; `ReceiptCard` renders with receipt number; closing refreshes Dues & Summary |
| P4 | same | Click **Penalties** → waive penalty in `PenaltyDrawer` | Embedded `PenaltyListPanel` calls `GET /penalties` & `POST /waive`; Dues & Summary refresh |
| P5 | `collection.view` (`OWN` scope) | Open Collection on **phone viewport (`390×844`)** | Card list (`DueLoanCard`) shown (no desktop table); Branch & Agent filters hidden; `tel:` call button present when phone exists; full-screen **Collect** sheet works; `Collection` appears in phone bottom bar / More drawer |
| P6 | `collection.view` only (no `collection.record`, no `penalty.view`) | Open Dues and History tabs | **Collect** and **Penalties** buttons hidden; History tab loads and links to `/app/receipts/:id` |
| P7 | no `collection.view` | Navigate to `/app/collection` | Redirected to `/unauthorized` (`RequireAction`) |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On a real Android / mobile browser (`Capacitor` APK or 360 px viewport), tap **Call** (`tel:`) and complete a cash receipt end-to-end | `tel:` opens dialer; bottom bar + full-screen Collect sheet fit without horizontal scroll or keyboard overlap |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the migration row from `sn_core.flyway_schema_history`):
```sql
DELETE FROM sn_core.role_phone_bar
 WHERE menu_item_id IN (SELECT id FROM sn_core.menu_item WHERE item_key = 'collection-screen');
DELETE FROM sn_core.menu_item WHERE item_key = 'collection-screen';
```
Data impact: none (no domain/money tables modified).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `sn_core.menu_item` note (`collection-screen`)
- [ ] `docs/base/api.md`: the 4 `/api/collection/*` endpoints
- [ ] `docs/base/screens.md`: Collection screen (`/app/collection`, desktop & phone layout)
- [ ] `docs/base/features.md`: H4, H12 → `T-20`
- [ ] `docs/architecture.md` §4: `BorrowerDirectoryPort` & `LoanAssignmentLookupPort` in `ledger.posting`
- [ ] `docs/KNOWN_GAPS.md`: any non-blocking gaps found during build

## 14. Assumptions
1. All dependencies (`T-08`, `T-10`, `T-36`, `T-06`) are `MERGED` on `main`.
2. Reuses `T-08`'s `collection.view` / `collection.record` permissions without adding new permission codes (`ADMIN` already holds `collection.view`).
3. Collection (`/dues` and `/summary`) is strictly a `today` operational screen; historical as-of-date balance reconstruction belongs to `T-26`.
4. In `GROUP` workspace, `ALL` and `BRANCH` scopes work immediately on `sn_group` loans with nullable borrower/agent directory fields (`null`), while `OWN` scope fails closed on dues/summary (`[]`) until `T-41` (`member`) and `T-42` (`centre_agent`) add implementations for `BorrowerDirectoryPort` and `LoanAssignmentLookupPort`.
5. Active open-loan volume in a single branch/scoped query stays within `<= 2,000` loans (`< 300 ms` p95); exceeding this triggers moving computed due sorting/filtering into SQL (`docs/KNOWN_GAPS.md`).
6. Group bulk centre-collection sheet (`open-questions.md` `B5`) is deferred until `T-42` centres exist (Open Question 2).
7. GPS coordinates (`latitude`/`longitude` on `ReceiptRequestDto`, `C10`) remain optional and are only attached when browser geolocation is available/permitted without blocking receipt entry.
8. Migration is drafted as `V21`; the builder renumbers to the next free version after unmerged `T-37`, `T-12`, and `T-34` if they land first.

## 15. Open questions

1. **Dues list default filter (`ALL` vs `DUE` + `OVERDUE`):** Should `/app/collection` Dues tab open with `status = ALL` (showing all open loans, including paid today and advance loans, sorted by `totalDue DESC`) or default to pending (`DUE` + `OVERDUE` + `PARTIAL`)?
   *Suggestion:* default `ALL` sorted by `totalDue DESC` so paid-today loans stay visible with a green `PAID TODAY` chip (matching legacy `AgentCollection.jsx`).
2. **Group centre-collection sheet (`B5`):** Confirm deferring multi-loan centre-sheet bulk posting (`B5` in `open-questions.md`) to a post-`T-42` ticket once centres exist in `sn_group`, keeping `T-20` focused on the shared per-loan Collection screen + phone layout.
3. **Phone bottom bar pin (`T-06`):** `V21` sets `phone_bar_allowed = 1` on `collection-screen` (`sort_order = 400`, right before `record-receipt` `401`). Confirm whether any existing role's `role_phone_bar` needs updating, or leave admins to pin it via `T-24` Roles screen (while `T-06`'s auto-fill already picks it by menu order when unpinned).
