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
   - `OWN`: only loans held by `CurrentUser.userId()` on the effective date (`asOf` for `summary`/`dues`; `receipt_date` for `history`) via `LoanAssignmentLookupPort.loanIdsHeldBy(...)`, intersecting `CurrentUser.branchIds()`. Passing `branchId` outside `branchIds()` → 403 `FORBIDDEN`. Passing `agentUserId` != `CurrentUser.userId()` → 403 `SCOPE_NOT_ALLOWED`.
   - When `GROUP` workspace has no group centre-agent provider yet (before `T-42`), `OWN` scope fails closed (empty loan set).

**Dues list & summary (`GET /api/collection/dues`, `GET /api/collection/summary`)**
3. **Open loans only.** Evaluates `loan_account` rows with `status IN ('ACTIVE', 'OVERDUE', 'NPA')` in the active workspace schema within scope. (`CLOSED`, `FORECLOSED`, `WRITTEN_OFF` loans do not appear in Dues.)
4. **Effective date (`asOf`).** Defaults to `today` (`AppTime.today(clock)`). Cannot be in the future beyond `today` (if `asOf > today` → 400 `INVALID_FILTER`).
5. **Batch dues calculation (no N+1, same math as `DuesCalculator`).** For all open loans matching scope/branch/agent/search:
   - Load non-`PAID` `loan_installment` rows (`IN (:loanIds)`):
     - `todayEmiDue` = sum of `(amount_due - paid_amount)` for rows with `due_date = asOf`.
     - `overdueEarlierDue` = sum of `(amount_due - paid_amount)` for rows with `due_date < asOf`.
     - `instalmentDue` = `todayEmiDue + overdueEarlierDue` (`due_date <= asOf`).
     - `instalmentOutstanding` = sum of `(amount_due - paid_amount)` across all unpaid instalments (past, today, and future).
     - `nextDueDate` = earliest `due_date` among unpaid instalments (null if none).
     - `overdueInstalments` = count of unpaid instalments with `due_date < asOf`.
   - Load open `loan_charge` rows (`IN (:loanIds)`): `chargesDue` = sum of positive `(amount - SUM(allocations))` (`PENALTY` + `PROCESSING_FEE` + `OTHER_FEE` + `BOUNCE`, reduced by `WAIVER`/`REBATE` allocations, same as `PostingSupport`). Also expose `penaltyDue` (open `PENALTY` balance) separately so the UI can show EMI + Penalties clearly.
   - `totalDue` = `instalmentDue + chargesDue`; `maxCollectible` = `instalmentOutstanding + chargesDue`.
   - `paidToday` = sum of `loan_receipt.amount` where `loan_id = loan.id`, `status = 'POSTED'`, `receipt_date = asOf`, and `reverses_receipt_id IS NULL` and not reversed by another receipt on `asOf` (see rule 8).
   - `pastTenure` = `asOf.isAfter(loan.getEndDate())`.
6. **Collection status chip (derived, never stored).**
   - `PAID_TODAY`: `paidToday > 0` and `totalDue == 0` (or `todayEmiDue == 0 && overdueEarlierDue == 0 && chargesDue == 0`).
   - `PARTIAL`: `paidToday > 0` and `totalDue > 0`.
   - `OVERDUE`: `paidToday == 0` and (`overdueEarlierDue > 0` or `chargesDue > 0`).
   - `DUE`: `paidToday == 0` and `overdueEarlierDue == 0 && chargesDue == 0 && todayEmiDue > 0`.
   - Loans with `totalDue == 0` and `paidToday == 0` (fully paid ahead / advance) are excluded when `status` filter is `DUE`, `OVERDUE`, `PARTIAL`, or `PAID_TODAY`, and shown only under `ALL` (or `status` = `ADVANCE`? Excluded from `DUE`/`OVERDUE`; included under `ALL`).
7. **Summary cards (`GET /api/collection/summary`).** Computed over **all** open loans matching the caller's scope + filters (`branchId`, `agentUserId`), never just the current page:
   - `todayEmiDue`: sum of `todayEmiDue` across matching open loans.
   - `overdueEarlierDue`: sum of `overdueEarlierDue` across matching open loans.
   - `penaltyDue`: sum of `penaltyDue` across matching open loans.
   - `totalDue`: sum of `totalDue` across matching open loans.
   - `collectedToday`: net `POSTED` receipts dated `asOf` across all loans in scope (`SUM(loan_receipt.amount)` where `status = 'POSTED'` and `receipt_date = asOf`, including negative `T-38` reversals posted on `asOf` so the day's net collection matches the journal).
   - `loansDueCount`: count of matching open loans with `totalDue > 0` or `paidToday > 0`.
   - `loansCollectedTodayCount`: distinct loans in scope with a non-reversed `POSTED` receipt dated `asOf`.
   - `loansPendingCount`: count of matching open loans with `totalDue > 0`.
8. **Search (`q`) and sorting (`dues`).** `q` (when ≥ 2 chars, trimmed; 1 char → 400 `INVALID_FILTER`) matches `loan_number` prefix/substring OR borrower name/phone via `BorrowerDirectoryPort.matchingBorrowerIds(loanType, q)`. Sort supports `totalDue,desc` (default: highest due first, then `loanNumber,asc`), `loanNumber,asc`, or `overdueInstalments,desc`.

**Collection history (`GET /api/collection/history`)**
9. **Cross-loan receipt history.** Returns paged `CollectionHistoryRow` ordered `receiptDate DESC, id DESC`:
   - Filters: `from` & `to` (default: `today - 30 days` to `today`; if `from > to` or span > 90 days → 400 `INVALID_FILTER`), `branchId` (asserted in scope), `agentUserId` (filters by `collected_by`, or rejected with 403 `SCOPE_NOT_ALLOWED` if `OWN` scope and != caller), `mode` (`PAYMENT_MODE` code), `includeReversed` (default `true`; when `false`, excludes reversing rows and reversed original rows), `q` (matches `receipt_number`, `loan_number`, or borrower name/phone).
   - Uses `T-08`/`T-38` status derivation (`reversedIds` set marks original receipts `REVERSED`; reversing rows carry `reversal = true`).
   - `OWN` scope on `history`: includes receipts where the caller held the loan on `receipt.receiptDate` **or** `receipt.collectedBy == caller.userId()` (consistent with `T-08` & `T-36` so an agent always sees receipts they personally collected even after a cover ended).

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
| `CustomerBorrowerDirectoryPort` | `business.customers` | New | Implements `BorrowerDirectoryPort` for `LoanType.BUSINESS` (batch query on `sn_business.customer`; empty for `GROUP`) |
| `LoanAssignmentLookupPort` | `ledger.posting` | New | SPI port: `Set<Long> loanIdsHeldBy(LoanType, Long agentUserId, LocalDate onDate)`, `Map<Long, AgentHolder> holdersOf(LoanType, Collection<Long> loanIds, LocalDate onDate)`, `List<CollectorOption> listCollectors(LoanType, Collection<Long> branchIds)` |
| `BusinessLoanAssignmentLookupPort` | `business.agents` | New | Implements `LoanAssignmentLookupPort` for `LoanType.BUSINESS` via `agent_loan_assignment` + `StaffReadService` |
| `CollectionQueryService` | `ledger.collection` | New | Scoped `summary`, `dues`, `history`, `listAgents` using batch SQL/JPA queries |
| `CollectionController` | `ledger.collection.api` | New | REST controller at `/api/collection` (`@PreAuthorize("hasAuthority('collection.view')")`) |
| `CollectionSummaryDto` | `ledger.collection.api` | New | `asOf`, `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount` |
| `DueLoanRow`, `DueLoanStatus` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `loanStatus`, `agentUserId`, `agentName`, `instalmentAmount`, `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `penaltyDue`, `chargesDue`, `totalDue`, `maxCollectible`, `overdueInstalments`, `nextDueDate`, `paidToday`, `collectionStatus` (`DUE`, `OVERDUE`, `PARTIAL`, `PAID_TODAY`, `ADVANCE`), `pastTenure`, `endDate` |
| `CollectionHistoryRow` | `ledger.collection.api` | New | `receiptId`, `receiptNumber`, `loanId`, `loanNumber`, `borrowerName`, `branchName`, `receiptDate`, `recordedAt`, `amount`, `mode`, `modeLabel`, `reference`, `emiOnly`, `status`, `collectedBy`, `collectedByName`, `penaltyApplied`, `feeApplied`, `interestApplied`, `principalApplied`, `reversal` |
| `CollectorOption` | `ledger.collection.api` | New | `userId`, `name` |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | Add batch query methods `IN :loanIds` / scoped receipt history filter query (`@NoRepositoryBean` + concrete repositories) |

## 7. Endpoints

Base path `/api/collection`. All endpoints check `CollectionPermissions.COLLECTION_VIEW` (`collection.view`) and active workspace; acting user & branches come from `CurrentUser`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/collection/summary` | `collection.view` | `?asOf=&branchId=&agentUserId=` | `200 CollectionSummaryDto` | 400 `INVALID_FILTER`, 403 `FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| GET | `/api/collection/dues` | `collection.view` | `?asOf=&branchId=&agentUserId=&status=&q=&page=&size=&sort=` | `200 Page<DueLoanRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/history` | `collection.view` | `?from=&to=&branchId=&agentUserId=&mode=&includeReversed=&q=&page=&size=` | `200 Page<CollectionHistoryRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/filters/agents` | `collection.view` | `?branchId=` | `200 List<CollectorOption>` (`[]` for `OWN` scope) | 403 |

Existing endpoints reused directly by the Collection screen:
- `GET /api/loans/{loanId}/dues` & `POST /api/loans/{loanId}/receipts` (`collection.record`, `T-08`)
- `GET /api/loans/{loanId}/penalties` & `POST /api/loans/{loanId}/penalties/{chargeId}/waive` (`penalty.view` / `penalty.waive`, `T-10`)
- `GET /api/receipts/{id}` (`collection.view`, `T-08`) & `POST /api/receipts/{receiptId}/reversal-requests` (`collection.reversal.request`, `T-38`)
- `GET /api/me/branches?permission=collection.view` (`account.branches`, `T-25`)
- `GET /api/lookups/PAYMENT_MODE` (`lookup.read`, `T-32`)

## 8. Service logic

1. **Resolve scope (`resolveCollectionScope`):** Read `DataScopes.filter(CollectionPermissions.COLLECTION_VIEW)`.
   - If `branchId != null`: call `scope.assertBranch(branchId)` (403 if outside allowed branches) and narrow target branch set to `{branchId}`.
   - If `scope.isOwn()`: if `agentUserId != null && !agentUserId.equals(user.userId())` → 403 `SCOPE_NOT_ALLOWED`; resolve held loan ids via `LoanAssignmentLookupPort.loanIdsHeldBy(loanType, user.userId(), effectiveDate)`.
   - If not `OWN` and `agentUserId != null`: resolve held loan ids via `LoanAssignmentLookupPort.loanIdsHeldBy(loanType, agentUserId, effectiveDate)`.
2. **Dues & summary (`dues`, `summary`):** `@Transactional(readOnly = true)`:
   - Validate `asOf <= today` (400 `INVALID_FILTER`).
   - Query open `loan_account` rows (`ACTIVE`, `OVERDUE`, `NPA`) filtered by target branches, optional held `loanIds`, and optional `q` (`loanNumber` match OR `borrowerId IN matchingBorrowerIds`). If `loanIds` filter is empty → return empty page / zero summary immediately.
   - Batch-load in 5 queries (by `loanIds`):
     1. Non-`PAID` `loan_installment` rows;
     2. Open `loan_charge` rows + allocations (`ChargeBalanceSupport`);
     3. `POSTED` `loan_receipt` rows dated `asOf` (plus reversed receipt ids for `asOf`);
     4. `BorrowerDirectoryPort.infoOf` + `BranchReadService.namesOf`;
     5. `LoanAssignmentLookupPort.holdersOf(loanType, loanIds, asOf)`.
   - Compute per-loan figures in memory (`DuesCalculator` rules); filter by `status` when provided; aggregate `summary` across all matching open loans; sort and slice `Page<DueLoanRow>` (`size` 1–100).
3. **History (`history`):** `@Transactional(readOnly = true)`:
   - Validate `from` / `to` (default `today.minusDays(30)..today`, span ≤ 90 days), `mode` (`LookupService.exists("PAYMENT_MODE", mode)` when set), `page >= 0`, `1 <= size <= 100`.
   - Query `loan_receipt` joined with `loan_account` filtered by branches, `receiptDate BETWEEN from AND to`, optional `agentUserId` (`collectedBy`), optional `mode`, `includeReversed`, `q`, and for `OWN` scope `(loan_id IN heldLoanIdsOnDate OR collected_by = callerId)` (using `receipt_date` or `today` ownership — note: for `OWN` scope on history across a date range, check `collectedBy = callerId` OR `loanId IN loanIdsHeldBy(callerId, to)` / per-receipt date check if few rows; let's check `loanIdsHeldByAnyDateIn(userId, from, to)` on `LoanAssignmentLookupPort` so `OWN` history across 30 days is a single batch query!).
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
- Same-day receipt reversed via `T-38` (`receipt_date = asOf`): net `collectedToday` in `summary` reflects the reversal; `paidToday` on `DueLoanRow` excludes reversed receipts and recomputed `totalDue` immediately shows the balance due again.
- `RecordReceiptForm` embedded in `CollectSheetDialog` receives a `409 CASH_LIMIT_EXCEEDED` (`T-37`) or `409 CONFLICT` → displayed cleanly inside the sheet without losing form inputs; `requestId` stays stable across retry of identical inputs (`T-08`).
- `q` of 1 character or date span > 90 days on `history` → 400 `INVALID_FILTER`.
- User holds `collection.view` without `collection.record` or `penalty.view` → Dues list and History tab open read-only; **Collect** and **Penalties** buttons are hidden (`<Can>`).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CollectionDueStatusTest` | Derived status: `paidToday > 0, totalDue == 0` → `PAID_TODAY`; `paidToday > 0, totalDue > 0` → `PARTIAL`; `overdueEarlierDue > 0` → `OVERDUE`; `todayEmiDue > 0` only → `DUE`; `asOf > endDate` → `pastTenure = true` |
| U2 | `CollectionQueryValidationTest` | `asOf > today`, `q` length 1, `from > to`, span > 90 days, invalid `status`/`mode` → 400 `INVALID_FILTER` |
| U3 | `CollectionScopeTest` | `OWN` with another `agentUserId` → 403 `SCOPE_NOT_ALLOWED`; `BRANCH` with out-of-scope `branchId` → 403 `FORBIDDEN` |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `sn_core.menu_item` contains `collection-screen` (`sort_order = 400`, `phone_bar_allowed = 1`, `/app/collection`); `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/collection/summary` & `/dues` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `collection.view` (`ALL` / `BRANCH` / `OWN`) | `ALL` sees all branches; `BRANCH` sees only assigned branch; `OWN` sees only loans assigned via `T-36` on `asOf` (temporary cover ending yesterday excluded, active cover today included); summary totals match sum across all scoped open loans |
| I3 | `GET /api/collection/dues` math & status chips | `collection.view` | Loan with overdue instalment + open penalty + partial receipt today returns exact `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `paidToday`, `collectionStatus = PARTIAL`, `borrowerName`, `borrowerPhone`, `agentName`; closed/written-off loans excluded |
| I4 | `GET /api/collection/dues` after `T-08` receipt & `T-10` waiver & `T-38` reversal | `collection.view` | Full payment flips `collectionStatus` → `PAID_TODAY`, `totalDue = 0`; same-day reversal nets `collectedToday` to `0` and restores `totalDue` |
| I5 | `GET /api/collection/dues` search `q` & `status` filter & paging | `collection.view` | `q` finds by `loanNumber`, `borrowerName`, and `borrowerPhone`; `status=OVERDUE` filters accurately across pages |
| I6 | `GET /api/collection/history` (date range, `agentUserId`, `mode`, `includeReversed`, `OWN` scope) | `collection.view` | Returns paged receipts across loans ordered `receiptDate DESC, id DESC`; `OWN` returns receipts on loans held in `[from, to]` or `collectedBy = callerId`; `includeReversed=false` omits reversed & reversing rows |
| I7 | `GET /api/collection/filters/agents` | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns branch collectors; `OWN` returns `[]` |
| I8 | `GROUP` workspace queries | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns `sn_group` loans; `OWN` returns empty (fail-closed until `T-42`) |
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
3. In `GROUP` workspace, `ALL` and `BRANCH` scopes work immediately on `sn_group` loans; `OWN` scope fails closed (empty) until `T-42` adds centre-agent ownership (`LoanTypeOwnership` + `LoanAssignmentLookupPort`).
4. Group bulk centre-collection sheet (`open-questions.md` `B5`) is deferred until `T-42` centres exist (Open Question 4).
5. GPS coordinates (`latitude`/`longitude` on `ReceiptRequestDto`, `C10`) remain optional and are only attached when browser geolocation is available/permitted without blocking receipt entry.
6. Migration is drafted as `V21`; the builder renumbers to the next free version after unmerged `T-37`, `T-12`, and `T-34` if they land first.

## 15. Open questions

1. **Same-day vs prior-day reversals in `collectedToday` (`T-38`):** `POST /api/collection/summary` computes `collectedToday` as `SUM(loan_receipt.amount)` for `POSTED` receipts dated `asOf` (so a `T-38` reversal dated today reduces `collectedToday`). Should `collectedToday` include prior-day receipts reversed today (true net movement for today, can go negative if nothing else was collected) OR net only today's receipts against today's reversals and show reversals separately?
   *Suggestion:* show true net movement for `asOf` (`SUM(amount)` for `receipt_date = asOf`, matching the journal) and add `reversedTodayAmount` if helpful.
2. **Dues list default filter (`ALL` vs `DUE` + `OVERDUE`):** Should `/app/collection` Dues tab open with `status = ALL` (showing all open loans, including paid today and advance loans, sorted by `totalDue DESC`) or default to pending (`DUE` + `OVERDUE` + `PARTIAL`)?
   *Suggestion:* default `ALL` sorted by `totalDue DESC` so paid-today loans stay visible with a green `PAID TODAY` chip (matching legacy `AgentCollection.jsx`).
3. **History tab `OWN` scope (`T-08` vs `T-36`):** Should `OWN` scope on `GET /api/collection/history` show receipts where `receipt.collectedBy == callerId` **OR** the loan was held by `callerId` on `receipt.receiptDate` (so an agent sees both receipts they collected themselves and receipts posted by office staff on their assigned loans)?
   *Suggestion:* `collectedBy = callerId OR heldOn(receiptDate) = callerId`.
4. **Group centre-collection sheet (`B5`):** Confirm deferring multi-loan centre-sheet bulk posting (`B5` in `open-questions.md`) to a post-`T-42` ticket once centres exist in `sn_group`, keeping `T-20` focused on the shared per-loan Collection screen + phone layout.
5. **Phone bottom bar pin (`T-06`):** `V21` sets `phone_bar_allowed = 1` on `collection-screen` (`sort_order = 400`, right before `record-receipt` `401`). Confirm whether any existing role's `role_phone_bar` needs updating, or leave admins to pin it via `T-24` Roles screen (while `T-06`'s auto-fill already picks it by menu order when unpinned).
