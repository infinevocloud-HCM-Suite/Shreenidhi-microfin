# T-20 — Collection screen with scope, receipts, penalty list; phone layout

| Field | Value |
|---|---|
| Status | DRAFT |
| Phase | C. Business loans (C5) — `docs/order-of-work.md` |
| Loan type | Both (shared `ledger` query APIs and React screen for `BUSINESS` and `GROUP`) |
| Branch | `feature/T-20-collection-screen` (from `develop`) |
| PR | #… |
| Depends on | `T-08` (#50), `T-10` (#56), `T-11` (#66), `T-25` (#61), `T-33` (#68), `T-36` (#59), `T-37` (#75), `T-38` (#73), `T-06` (#43) (all MERGED) · *proposed `T-21` ships shared `BorrowerNamePort`, `LoanOwnership.holdersOf`, and `PostingSupport.loadOpenChargesByLoan` first — `OWNER DECISION PENDING`* · decisions: `Q8a`, `N2` (all DECIDED) |
| Approved by / date | |

## 1. Requirement

Field agents and branch office staff need **one Collection screen** (`/app/collection`) that shows what is due today (and overdue earlier), lets them record receipts, inspect and waive penalties, and search past collection receipts — all governed by the user's data scope (`OWN`, `BRANCH`, `ALL`), with a **phone-friendly layout** for field agents (`N2`).

Today the repo has the posting engine and `RecordReceiptForm` (`T-08`), `PenaltyListPanel` (`T-10`), `LoanStatusPanel` (`T-11`), `CashInHand` (`T-37`), agent-to-loan ownership (`T-36` + `LoanOwnership`), borrower name resolution (`BorrowerNamePort`), and the server-driven menu and phone bottom bar (`T-06`), **but no unified Collection list/dues/history screen**: agents can only search one loan at a time by exact loan number on `/app/collection/receipt`. In legacy, business loans split collection across two redundant screens (`Collections.jsx` and `AgentCollection.jsx`) and group loans have a separate `LoanCollectionPage.jsx`.

`T-20` delivers:
- Scoped `ledger` read APIs (`/api/collection/summary`, `/api/collection/dues`, `/api/collection/history`, `/api/collection/filters/agents`) using SQL aggregation and batch queries (no N+1) over existing `ledger.posting` ports (`BorrowerNamePort`, `LoanOwnership` / `LoanTypeOwnership`, `PostingSupport`) so `ledger` never imports `business` or `group`;
- One responsive `/app/collection` screen with **Dues** (default) and **History** tabs, shared `FilterBar` (`T-25`), embedded `RecordReceiptForm` + `ReceiptCard` (`T-08`), embedded `PenaltyListPanel` (`T-10`), and status link (`T-11`);
- Phone layout (`xs`/`sm`, Capacitor-ready per `N2`) with card list, `tel:` call button, ≥44 px touch targets, full-screen collect sheet, and `collection-screen` menu item (`phone_bar_allowed = 1`).

Users: field agents (`OWN` scope, phone layout), branch cashiers and managers (`BRANCH` scope, desktop & phone), admins (`ALL` scope).

Out of scope: recording money outside `PostingService` (`T-08`), offline queue (`T-50`, waits on `T-20`), centre-level bulk collection (`B5`, deferred to a post-`T-42` ticket — Open Question 2), cash handover declaration (`T-37`), legacy monthly collection view and periodic reports (`T-26`).

## 2. Business rules

All money values are `BigDecimal` (scale 2, `HALF_UP`). All dates use IST (`AppTime.today(clock)`). Acting user and workspace (`BUSINESS` / `GROUP`) come solely from `CurrentUsers.require()`.

**Scope & filters (`Q8a`)**
1. **Action & workspace.** All endpoints in `CollectionController` require `CollectionPermissions.COLLECTION_VIEW` (`collection.view`, seeded in `V12`) and an active workspace (`CurrentUser.loanType()` = `BUSINESS` or `GROUP`; null workspace → `403 FORBIDDEN`).
2. **Data scope (`collection.view`).** Resolved via `DataScopes.filter(CollectionPermissions.COLLECTION_VIEW)`:
   - `ALL`: all loans in the active workspace schema (`sn_business` or `sn_group`); optional `branchId` and `agentUserId` filters narrow the result.
   - `BRANCH`: only loans whose `branch_id` is in `CurrentUser.branchIds()`; passing a `branchId` outside `branchIds()` → `403 FORBIDDEN`; optional `agentUserId` narrows within those branches.
   - `OWN`:
     - On `summary` & `dues`: only loans held by `CurrentUser.userId()` on `today` (`AppTime.today(clock)`) via `LoanOwnership.heldLoanIds(loanType, userId, today)`, intersecting `CurrentUser.branchIds()`.
     - On `history`: receipts where `receipt.collectedBy == CurrentUser.userId()` **or** the caller held the loan on `receipt.receiptDate` via `LoanOwnership.heldDatesByLoan(loanType, userId, loanIds, from, to)`, within `CurrentUser.branchIds()`.
     - Passing `branchId` outside `branchIds()` → `403 FORBIDDEN`. Passing `agentUserId` != `CurrentUser.userId()` → `403 SCOPE_NOT_ALLOWED` across `summary`, `dues`, and `history`.
   - `agentUserId` semantics: on `summary` and `dues`, `agentUserId` filters by **current loan holder** (`LoanOwnership`); on `history`, `agentUserId` filters by **`loan_receipt.collected_by`** (the collector recorded on the receipt).
   - When `GROUP` workspace has no group `LoanTypeOwnership` provider yet (before `T-42`), `CompositeLoanOwnership` fails closed (`false`, `Set.of()`, `Map.of()`, `List.of()`): `OWN` gets empty `summary`/`dues` and only `collectedBy == callerId` receipts on `history`.

**Dues list & summary (`GET /api/collection/dues`, `GET /api/collection/summary`)**
3. **Open loans + loans closed/foreclosed by today's receipt.** Evaluates `loan_account` rows in the active workspace schema within scope where `status IN ('ACTIVE', 'OVERDUE', 'NPA')` **or** (`status IN ('CLOSED', 'FORECLOSED')` **and** the loan has at least one `POSTED` `loan_receipt` dated `today`). Because `T-11` / `T-12` close/foreclose a loan immediately upon final settlement, including today's receipted closed/foreclosed loans keeps them visible as `PAID_TODAY` for the rest of today. `WRITTEN_OFF` loans do not accept `T-08` receipts (`LOAN_NOT_OPEN`) and are excluded (recoveries on written-off loans are outside `T-20` scope).
4. **Today-only operational dues (no `asOf` parameter).** Both `/api/collection/summary` and `/api/collection/dues` evaluate live balances as of server `today` (`AppTime.today(clock)`), because `loan_installment.paid_amount`, `loan_allocation`, and `loan_account.status` reflect current balances rather than historical snapshots. *(Conflict with `docs/base/features.md:120` `H12` period due list — see Differs D13 & Open Question 4, `OWNER DECISION PENDING`.)*
5. **SQL aggregation + shared `PostingSupport` / `DuesCalculator` math (no N+1).** For all matching candidate loans:
   - Aggregate non-`PAID` `loan_installment` rows in **SQL `GROUP BY loan_id`** (one query instead of streaming ~400k rows for 2,000 daily loans):
     - `todayEmiDue` = `SUM(CASE WHEN due_date = :today THEN amount_due - paid_amount ELSE 0 END)`
     - `overdueEarlierDue` = `SUM(CASE WHEN due_date < :today THEN amount_due - paid_amount ELSE 0 END)`
     - `instalmentDue` = `todayEmiDue + overdueEarlierDue` (`due_date <= today`, matching `DuesCalculator.compute`)
     - `instalmentOutstanding` = `SUM(amount_due - paid_amount)` across all non-`PAID` instalments
     - `nextDueDate` = `MIN(due_date)` among non-`PAID` instalments (`NULL` if none)
     - `overdueInstalments` = `COUNT(CASE WHEN due_date < :today THEN 1 END)`
     - `hasFuturePaid` = `MAX(CASE WHEN due_date > :today AND paid_amount > 0 THEN 1 ELSE 0 END) = 1`
   - Batch-load open charges via shared **`PostingSupport.loadOpenChargesByLoan(repos, loanIds)`** (batch equivalent of `PostingSupport.loadOpenCharges(repos, loanId)` `PostingSupport.java:86-133`, shared with `T-21` — excludes charges whose IDs appear in `reverses_charge_id` and subtracts all `loan_allocation` amounts on each active `charge_id`):
     - `penaltyDue` = open balance sum where `chargeType == ChargeType.PENALTY`
     - `bounceDue` = open balance sum where `chargeType == ChargeType.BOUNCE`
     - `feeDue` = open balance sum where `chargeType IN (PROCESSING_FEE, OTHER_FEE)`
     - `chargesDue` = `penaltyDue + bounceDue + feeDue`.
   - `totalDue` = `instalmentDue + chargesDue` (must match `GET /api/loans/{id}/dues` `DuesCalculator.compute` `totalDue` identically); `maxCollectible` = `instalmentOutstanding + chargesDue` (matches `Dues.maxCollectible()`).
   - **Receipts & reversals (`T-38`):** Let `todayReceipts` be `POSTED` `loan_receipt` rows with `receipt_date = today` (`PENDING_CLEARANCE` rows are excluded from `paidToday` and `collectedToday`), and `reversedReceiptIds` be the set of `reverses_receipt_id` values present on `POSTED` reversal rows (`reverses_receipt_id IS NOT NULL`).
     - `paidToday` (per loan) = `SUM(r.amount)` over `todayReceipts` for that loan where `r.reverses_receipt_id IS NULL` **and** `r.id NOT IN reversedReceiptIds`. Same-day payments reversed today cancel out (`paidToday = 0`, restoring `totalDue` and status); prior-day receipts reversed today never make `paidToday` negative on the loan row (their reopened balance appears in `overdueEarlierDue` / `totalDue`).
   - `pastTenure` = `today.isAfter(loan.getEndDate())`.
6. **Collection status chip (derived, never stored).**
   - `PAID_TODAY`: `paidToday > 0` and `totalDue == 0` (includes loans closed today by final payment).
   - `PARTIAL`: `paidToday > 0` and `totalDue > 0`.
   - `OVERDUE`: `paidToday == 0` and (`overdueEarlierDue > 0` or `penaltyDue + bounceDue > 0`) — unpaid `PROCESSING_FEE`/`OTHER_FEE` alone does **not** mark a loan `OVERDUE`.
   - `DUE`: `paidToday == 0` and `overdueEarlierDue == 0 && penaltyDue == 0 && bounceDue == 0 && todayEmiDue > 0`.
   - `ADVANCE`: `totalDue == 0`, `paidToday == 0`, and `hasFuturePaid == true` (borrower paid ahead on a future instalment).
   - `NOT_DUE`: `totalDue == 0`, `paidToday == 0`, and `hasFuturePaid == false` (up-to-date `WEEKLY`/`FORTNIGHTLY`/`MONTHLY` loan on a non-due date, or `DAILY` loan on a skipped holiday/Sunday).
   - `status` query parameter accepts **multiple comma-separated or repeated** `DueLoanStatus` values (or `ALL` to include `NOT_DUE` and `ADVANCE`). **Default when omitted = `DUE,OVERDUE,PARTIAL,PAID_TODAY`** (`totalDue > 0 || paidToday > 0`, Open Question 1).
7. **Summary cards (`GET /api/collection/summary`).** Computed over **all** candidate loans (rule 3) matching caller's scope + filters (`branchId`, `agentUserId`), never just the current page:
   - `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`: sums across all matching candidate loans.
   - `collectedToday`: sum of `paidToday` across all matching candidate loans (net non-reversed collections across all payment modes originally dated `today`, `>= 0`).
   - `priorDayReversedTodayAmount`: sum of `-r.amount` for all `POSTED` `T-38` reversal receipts (`reverses_receipt_id IS NOT NULL`) with `r.receipt_date = today` whose target original receipt has `orig.receipt_date < today`.
   - `reversedTodayAmount`: sum of `-r.amount` for all `POSTED` reversal receipts dated `today` (both same-day and prior-day reversals posted today).
   - `netMovementToday`: `collectedToday - priorDayReversedTodayAmount` = net `SUM(r.amount)` over all `POSTED` receipts dated `today` across scoped loans.
   - `cashCollectedByMeToday`: **`CashInHand.onDate(loanType, caller.userId(), today)`** (`T-37` — net `CASH_IN_HAND` journal lines for the logged-in user by `entry_date = today`, **cash only**, including prior-day cash reversals posted today, **without** a `branchIds()` restriction so `ALL`-scope users without branches see their true cash). Labeled **"Cash collected by me today"** so it matches `T-37` cash handover.
   - `loansDueCount`: count of matching loans with `totalDue > 0` or `paidToday > 0`.
   - `loansCollectedTodayCount`: count of matching loans with `paidToday > 0` (`PAID_TODAY` + `PARTIAL`).
   - `loansPendingCount`: count of matching loans with `totalDue > 0`.
8. **Search (`q`), `GROUP` fallback, and sorting (`dues`).** `q` (trimmed; length `1` or `> 60` → `400 INVALID_FILTER`; length `>= 2`) matches `loan_number` prefix/substring OR borrower name/phone/number via **`BorrowerNamePort.matchingIds(loanType, q)`**. For `LoanType.GROUP` before `T-41`, `BorrowerNamePort` (`NoBorrowerNamePort` or `CustomerBorrowerNamePort`) returns empty (`borrowerName`/`borrowerPhone` are `null`, and `q` matches `loan_number` only). Sort supports `totalDue,desc` (default: highest due first, tie-break `loanNumber,asc`), `loanNumber,asc`, or `overdueInstalments,desc`.

**Collection history (`GET /api/collection/history`)**
9. **Cross-loan receipt history.** Returns paged `CollectionHistoryRow` ordered `receiptDate DESC, id DESC`:
   - Filters: `from` & `to` (default: `today - 30 days` to `today`; if `from > to` or span > 90 days → `400 INVALID_FILTER`), `branchId` (asserted in scope), `agentUserId` (`collected_by`, or `403 SCOPE_NOT_ALLOWED` if `OWN` scope and `!= caller`), `mode` (`PAYMENT_MODE` code validated via `LookupService`), `includeReversed` (default `true`; `false` excludes reversing rows and reversed originals), `q` (matches `receipt_number`, `loan_number`, or `BorrowerNamePort.matchingIds`; for `GROUP` before `T-41`, `receipt_number` / `loan_number` only).
   - Reuses `PostingSupport`'s `ReceiptSummary` assembly / `REVERSED` status derivation shared with `ReceiptQueryService` (never drifting from `GET /api/loans/{id}/receipts`).
   - `OWN` scope on `history`: a receipt is included iff `receipt.collectedBy == caller.userId()` **or** `caller.userId()` held `receipt.loanId` on `receipt.receiptDate` via `LoanOwnership.heldDatesByLoan(...)`.

**Recording, penalties & phone layout (UI rules)**
10. **Reuse `T-08`, `T-10`, and `T-11` components — one write path.**
    - **Collect** button is enabled **only for open loans** (`loanStatus IN ('ACTIVE', 'OVERDUE', 'NPA')`) — **hidden** on `CLOSED` / `FORECLOSED` rows shown as `PAID_TODAY` (`T-08` `LOAN_NOT_OPEN`). Clicking **Collect** opens `CollectSheetDialog` embedding `RecordReceiptForm` (`T-08`) with live `useDues` preview, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, and `requestId` idempotency; on `T-37` `409 CASH_LIMIT_EXCEEDED`, keeps form inputs and displays the server detail cleanly. On success, shows `ReceiptCard` (`T-08`) and refreshes `summary` + `dues`.
    - Clicking **Penalties** opens `PenaltyDrawer` embedding `PenaltyListPanel` (`T-10`, `penalty.view` + `penalty.waive` `WaiveDialog`) and refreshes `summary` + `dues` on waiver.
    - Loan row / header shows `LoanStatusChip` (`T-11`) linking to `/app/loans/status?loanId={id}` when the user holds `loan.status.view` (keeping Collection focused on 2 mobile drawers rather than embedding a third full `LoanStatusPanel` — update `T-11` docs in `§13`).
    - History row receipt numbers link to `/app/receipts/:id` (`<Can action="collection.view">` — always satisfied here). No money math is done in the browser; formatting uses `shared/format`.
11. **Phone layout (`N2`).** Below breakpoint `md`, switches automatically to compact summary strip + `FilterBar` filter drawer, `DueLoanCard` stack (≥44 px touch targets, large `Total Due`, `tel:` call link hidden when phone missing, status chip, **Collect** + **Penalties**), phone History cards (`Receipt #`, date, amount, mode, collector, status chip), and full-screen `CollectSheetDialog` / bottom `PenaltyDrawer`.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `JG` = `be-gl/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`, `FG` = `fe-gl/src`. *(Rules from `be-gl` / `fe-gl` come from **untested** legacy group code.)*

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Agent sees own loans only; AM sees own branches; Admin sees all + agent/branch/`UNASSIGNED` filters | `J/serviceimpl/collection/LoanAccessGuard.java:87-134`; `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:936-945`; `F/pages/AgentCollection.jsx:262-286` | Yes via `collection.view` `DataScopes` + `T-36`; `UNASSIGNED` filter dropped (Differs D10) |
| 2 | Business switches between `"daily"` and `"monthly"` modes on `AgentCollection.jsx` alongside redundant `Collections.jsx`; Group has separate `LoanCollectionPage.jsx` | `F/pages/Collections.jsx:53-120`; `F/pages/AgentCollection.jsx:358-418`; `FG/.../LoanCollectionPage.jsx:43-105` | Changed: one shared screen (`T-20`) without monthly toggle (Differs D1, D11) |
| 3 | Summary cards: Today's EMI, Pending Earlier, Collected Today (EMI part), Customers Pending + Monthly cards | `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:751-810`; `F/pages/AgentCollection.jsx:325-347` | Changed: ledger totals + total `paidToday` + `CashInHand.onDate`; monthly cards dropped (Differs D7, D11) |
| 4 | Dues list shows customer name, phone (`tel:`), today EMI, earlier pending, penalty due, total due, `pastTenure`, status chip (`Paid`, `Partial`, `Due`) | `F/pages/AgentCollection.jsx:115-120,370-399`; `J/serviceimpl/collection/CollectionDueCalculator.java:58-97`; `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:923-988` | Changed: `PAID_TODAY` requires charges cleared, `PARTIAL` counts any `paidToday > 0`, adds `OVERDUE` / `NOT_DUE` / `ADVANCE` (Differs D6) |
| 5 | Collect dialog records payment (`handleMarkAsPaid`) with payment mode, reference validation, EMI-only toggle, and inline receipt breakdown card | `F/pages/AgentCollection.jsx:84-101,568-634` | Yes, by embedding `T-08` `RecordReceiptForm` + `ReceiptCard` |
| 6 | History dialog with date range, agent/`loanId` filters, pagination (`ADMIN`/`AM` unrestricted across branches; agents own `createBy` only) | `J/controller/collection/PaymentCollectionController.java:72-87` (`:79`); `J/serviceimpl/collection/PaymentCollectionServiceImpl.java:2115-2126`; `F/pages/Collections.jsx:78-120` | Changed: `OWN` also includes held-on-date receipts; `BRANCH` branch-limited; 90d cap; `loanId` dropped in favor of `q` (Differs D8, D9) |
| 7 | Penalty list + waive embedded inside collection | `F/components/collections/PenaltySection.jsx`; `FG/.../GroupPenaltyList.jsx` | Yes, via `T-10` `PenaltyListPanel` |
| 8 | Group dues endpoint filters EMIs by `DueLoanFilter` (state/region/centre/dates/frequency) and reads `roleName`/`loanType` params | `JG/controller/groupLoans/LoanEmiController.java:31-57`; `JG/serviceimpl/groupLoans/LoanEmiServiceImpl.java:163-210`; `JG/dto/groupLoans/LoanEmi/DueLoanFilter.java:1-25` | No: workspace/scope come from JWT (`T-03`); group filters simplified/deferred (Differs D3, D12) |
| 9 | Legacy edits `payment_collection` status directly (`/collections/status`) and imports Excel payments (`/import-excel`) | `J/controller/collection/PaymentCollectionController.java:231-244,271-276` | No: removed; reversals use `T-38` |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | 3 separate collection screens (`Collections`, `AgentCollection`, `LoanCollectionPage`) | One shared `/app/collection` screen for both loan types and all roles | `architecture.md` §2 & §9 |
| D2 | Reads stored `payment_collection` / `loan_schedule` cached totals | Derives dues from `loan_installment`, `loan_charge`, `loan_allocation`, and `loan_receipt` | `T-07`, `T-08`: single source of truth |
| D3 | Group `/api/loan-emi/due` reads `roleName` and `loanType` from query params | Uses `CurrentUser.loanType()` and `DataScopes.filter('collection.view')` | `T-03`, `CLAUDE.md` rule 5 |
| D4 | `AgentCollection` uses bespoke filter pop-ups and modals | Uses shared `FilterBar` (`T-25`) and `T-06` menu + phone bar | `T-25`, `T-06`, `architecture.md` §9 |
| D5 | Business has no printable receipt from collection | Embeds `T-08` `ReceiptCard` + `/app/receipts/:id` + `T-38` reversal flow | `T-08`, `T-38`, `H5` |
| D6 | Status meaning: `"Paid"` ignores open penalty; `"Partial"` checks EMI collected today (`CollectionDueCalculator.java:58-97`) | `PAID_TODAY` requires EMIs through today **and** all charges cleared (`totalDue == 0`); `PARTIAL` counts any `paidToday > 0` (incl. penalty/bounce payments); adds `OVERDUE`, `ADVANCE`, `NOT_DUE` | Ensures agents see overdue penalties and non-due weekly/holiday schedules accurately |
| D7 | Collected Today card sums only the EMI-applied portion (`PaymentCollectionServiceImpl.java:766-770,795`) | `collectedToday` sums total `paidToday` (EMI + penalty + fee), plus `cashCollectedByMeToday` reads `CashInHand.onDate` (`T-37` journal cash) | Reconciles total collection and daily cash handover separately |
| D8 | History: agents see only `createBy`; `ADMIN`/`AM` see all branches unfiltered; `loanId` query filter (`PaymentCollectionController.java:79`, `PaymentCollectionServiceImpl.java:2115-2126`) | `OWN` history includes `collectedBy == callerId OR heldOn(receiptDate)`; `BRANCH` is branch-limited; `q` search replaces `loanId` | Prevents agents losing receipts after temporary cover; enforces branch isolation (`Q8a`) |
| D9 | No max date span on history and no min length on `search` | History caps date span at `90 days` and `q` requires `>= 2` characters (`400 INVALID_FILTER`) | Protects query performance |
| D10 | `LoanAccessGuard.java:126-128` supports `agentFilter=UNASSIGNED` | Dropped from Collection screen | Unassigned loans are managed on `/app/business/agent-allocation` (`T-36`) |
| D11 | Monthly view `/payment-collection/monthly/details` & monthly target/collected cards (`AgentCollection.jsx:333-346`) | Dropped from Collection screen | Periodic efficiency and monthly analytics belong in Reports (`T-26`) |
| D12 | Group `DueLoanFilter` has state/region/centre cascade, `emiStartDate`/`emiEndDate`, and `emiFrequency` (`DueLoanFilter.java:1-25`) | Uses shared `FilterBar` (`Branch` only per `KNOWN_GAPS #2`); centre filter waits for `T-42` | Shared UI consistency; no centre model yet |
| D13 | Legacy Group `H12` supported period due window (`open-questions.md` `B5` also assigned centre sheet to `T-20`) | Focuses `T-20` on **today** per-loan dues (`H12` period due list & `B5` centre sheet deferred — Open Questions 2 & 4) | Live balances cannot rebuild historical dates (`T-26`); centres wait for `T-42` |

## 5. Database

No new domain or money tables are created. `T-20` adds one `sn_core.menu_item` row for the Collection screen.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.menu_item` | Changed (seed) | Insert `'collection-screen'` (`ITEM`, parent `'collection'`, path `'/app/collection'`, permission `'collection.view'`, `loan_type = 'BOTH'`, `sort_order = 400`, `phone_bar_allowed = 1`) |

> **Flyway version note:** Drafted as `V23` (latest on `main` is `V22__T-12_foreclosure.sql`, after `V21__T-37_cash_handover.sql`). Unmerged specs `T-21` and `T-34` may land earlier — renumber to the next free `V<n>` at `/build` time.

```sql
-- backend/src/main/resources/db/migration/V23__T-20_collection_menu.sql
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

Action seeds: **none** (`collection.view`, `collection.record`, `collection.emi_only`, `collection.backdate`, `collection.record_for_other`, `penalty.view`, `penalty.waive`, `collection.reversal.request`, `loan.status.view` already exist from `V12`, `V15`, `V18`, `V20`). Unlike `T-08` spec line 410 (`"T-20 may seed its collector roles"`), `T-20` adds **no** named-role permission or phone-bar seeds — admins grant permissions and pin phone shortcuts via Roles (`T-24`, `CLAUDE.md` rule 5).

Data from legacy: N/A (UI & query screen over existing ledger tables).

## 6. Domain / DTOs

No new JPA entities. Reuses and extends existing `ledger.posting` SPI ports (`BorrowerNamePort`, `LoanOwnership` / `LoanTypeOwnership`, `PostingSupport`) agreed identically with `T-21` (**`OWNER DECISION PENDING`: reviewer suggests `T-21` delivers shared port extensions first, and `T-20` cites it; `T-20` adds `heldDatesByLoan` and `listCollectors` on `LoanOwnership` / `LoanTypeOwnership`**).

| Class | Package | New/Changed | Fields / Methods |
|---|---|---|---|
| `BorrowerNamePort`, `BorrowerSummary`, `CustomerBorrowerNamePort`, `NoBorrowerNamePort` | `ledger.posting` / `business.customers` | Changed (shared w/ `T-21`) | Extend `BorrowerNamePort` with `record BorrowerSummary(Long id, String customerNumber, String name, String phone)`, batch `Map<Long, BorrowerSummary> detailsOf(LoanType, Collection<Long> borrowerIds)` (implemented via `findAllByIdIn`, zero N+1), and `Set<Long> matchingIds(LoanType, String q)`; `NoBorrowerNamePort` & `GROUP` fallback return empty collections until `T-41` |
| `LoanOwnership`, `LoanTypeOwnership`, `CompositeLoanOwnership`, `BusinessLoanOwnership`, `LoanHolder` | `ledger.posting` / `business.agents` | Changed (shared w/ `T-21`) | Extend existing `LoanOwnership` (already has `holds` and `heldLoanIds`) with `record LoanHolder(Long agentUserId, String agentName)`, `Map<Long, LoanHolder> holdersOf(LoanType, Collection<Long> loanIds, LocalDate onDate)` (`T-21`), plus `Map<Long, Set<LocalDate>> heldDatesByLoan(LoanType, Long agentUserId, Collection<Long> loanIds, LocalDate from, LocalDate to)` and `List<CollectorOption> listCollectors(LoanType, Collection<Long> branchIds)` (`T-20`); `CompositeLoanOwnership` fails closed (`false`, empty) for `GROUP` until `T-42` |
| `PostingSupport` | `ledger.posting` | Changed (shared w/ `T-21`) | Add `Map<Long, List<ChargeBalance>> loadOpenChargesByLoan(LedgerRepositorySet, Collection<Long> loanIds)` (reusing `PostingSupport.loadOpenCharges` rules) and extract shared `ReceiptSummary` / `REVERSED` assembly reused by `ReceiptQueryService` & `CollectionQueryService` |
| `CollectionQueryService` | `ledger.collection` | New | Scoped `summary`, `dues`, `history`, `listAgents` using SQL `GROUP BY`, batch ports, and `CashInHand.onDate` |
| `CollectionController` | `ledger.collection.api` | New | REST controller at `/api/collection` (`@PreAuthorize("hasAuthority('collection.view')")`) |
| `CollectionSummaryDto` | `ledger.collection.api` | New | `date` (`today`), `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday`, `priorDayReversedTodayAmount`, `reversedTodayAmount`, `netMovementToday`, `cashCollectedByMeToday`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount` |
| `DueLoanRow`, `DueLoanStatus` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerName`, `borrowerPhone`, `branchId`, `branchName`, `loanStatus`, `agentUserId`, `agentName`, `instalmentAmount`, `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `penaltyDue`, `bounceDue`, `feeDue`, `chargesDue`, `totalDue`, `maxCollectible`, `overdueInstalments`, `nextDueDate`, `paidToday`, `collectionStatus` (`DUE`, `OVERDUE`, `PARTIAL`, `PAID_TODAY`, `NOT_DUE`, `ADVANCE`), `pastTenure`, `endDate` |
| `CollectionHistoryRow` | `ledger.collection.api` | New | `loanId`, `loanNumber`, `borrowerName`, `branchName`, `ReceiptSummary receipt` (reuses `ledger.posting.api.ReceiptSummary` directly) |
| `CollectorOption` | `ledger.collection.api` | New | `userId`, `name` |
| `LoanAccountRepository`, `LoanInstallmentRepository`, `LoanChargeRepository`, `LoanReceiptRepository`, `LoanAllocationRepository` | `ledger.domain` | Changed | Add SQL `GROUP BY loan_id` instalment aggregate query, batch `IN :loanIds` open charge/receipt queries, and scoped receipt history filter (`@NoRepositoryBean` + concrete repositories) |

## 7. Endpoints

Base path `/api/collection`. All endpoints check `CollectionPermissions.COLLECTION_VIEW` (`collection.view`) and require an active workspace (`CurrentUser.loanType() != null`, else `403 FORBIDDEN`); acting user & branches come from `CurrentUser`.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/collection/summary` | `collection.view` | `?branchId=&agentUserId=` *(holder filter)* | `200 CollectionSummaryDto` | 400 `INVALID_FILTER`, 403 `FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| GET | `/api/collection/dues` | `collection.view` | `?branchId=&agentUserId=&status=&q=&page=&size=&sort=` *(`agentUserId` = holder; multi-valued `status`)* | `200 Page<DueLoanRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/history` | `collection.view` | `?from=&to=&branchId=&agentUserId=&mode=&includeReversed=&q=&page=&size=` *(`agentUserId` = `collectedBy`)* | `200 Page<CollectionHistoryRow>` | 400 `INVALID_FILTER` / `INVALID_PAGE_SIZE`, 403 |
| GET | `/api/collection/filters/agents` | `collection.view` | `?branchId=` | `200 List<CollectorOption>` (`[]` for `OWN` scope or `GROUP` before `T-42`) | 403 |

Existing endpoints reused directly by the Collection screen:
- `GET /api/loans/{loanId}/dues` & `POST /api/loans/{loanId}/receipts` (`collection.record`, `T-08`)
- `GET /api/loans/{loanId}/penalties` & `POST /api/loans/{loanId}/penalties/{chargeId}/waive` (`penalty.view` / `penalty.waive`, `T-10`)
- `GET /api/loans/{loanId}/receipts` & `GET /api/receipts/{id}` (`collection.view`, `T-08`) & `POST /api/receipts/{receiptId}/reversal-requests` (`collection.reversal.request`, `T-38`)
- `GET /api/me/branches?permission=collection.view` (`account.branches`, `T-25`)
- `GET /api/lookups/PAYMENT_MODE` (`lookup.read`, `T-32`)

## 8. Service logic

1. **Resolve scope (`resolveCollectionScope`):** Check `user.loanType() != null` (`403` if null). Read `DataScopes.filter(CollectionPermissions.COLLECTION_VIEW)` with `today = AppTime.today(clock)`.
   - If `branchId != null`: call `scope.assertBranch(branchId)` (`403`) and narrow target branches to `{branchId}`.
   - If `scope.isOwn()`: if `agentUserId != null && !agentUserId.equals(user.userId())` → `403 SCOPE_NOT_ALLOWED`; for `summary`/`dues` resolve `LoanOwnership.heldLoanIds(loanType, user.userId(), today)`.
   - If not `OWN` and `agentUserId != null`: for `summary`/`dues` resolve `LoanOwnership.heldLoanIds(loanType, agentUserId, today)`.
   - `GROUP` fallback: when no `LoanTypeOwnership` or borrower implementation exists for `GROUP`, `CompositeLoanOwnership` and `BorrowerNamePort` return empty collections (failing closed for `OWN` dues/summary, `null` borrower/agent metadata, and `[]` collector dropdown).
2. **Dues & summary (`dues`, `summary`):** `@Transactional(readOnly = true)`:
   - Candidate loans: `loan_account` rows in target branches (and optional held `loanIds`) matching optional `q` (`loanNumber` OR `borrowerId IN BorrowerNamePort.matchingIds(loanType, q)`) where `status IN ('ACTIVE', 'OVERDUE', 'NPA')` **or** (`status IN ('CLOSED', 'FORECLOSED')` **and** `EXISTS (SELECT 1 FROM loan_receipt r WHERE r.loan_id = loan.id AND r.status = 'POSTED' AND r.receipt_date = :today)`). If `loanIds` filter is empty → return empty page / zero summary immediately (still computing `cashCollectedByMeToday = CashInHand.onDate(loanType, user.userId(), today)` on `/summary`!).
   - **Scale & query fast-path:** Designed for up to **2,000 open loans** per scoped query (`< 300 ms` target p95).
     - When `dues` is called with explicit `status=ALL` and `sort=loanNumber,asc`, fetch the `COUNT` + `LIMIT/OFFSET` page of candidate `loan_account` rows directly in SQL and execute detail queries only for that single page's `<= 100` `loanIds`.
     - Otherwise, aggregate candidate loans in **SQL `GROUP BY loan_id`** + batch queries (never loading 400k individual instalment rows):
       1. One SQL `GROUP BY loan_id` projection over non-`PAID` `loan_installment` rows (`IN :loanIds` / scoped predicate) returning `(loanId, todayEmiDue, overdueEarlierDue, instalmentOutstanding, nextDueDate, overdueInstalments, hasFuturePaid)`;
       2. `PostingSupport.loadOpenChargesByLoan(repos, loanIds)` (grouped by `ChargeType`: `penaltyDue`, `bounceDue`, `feeDue`);
       3. `POSTED` `loan_receipt` rows dated `today` (`IN :loanIds`) + `reversedReceiptIds` + original `receipt_date` check for `priorDayReversedTodayAmount`, plus `CashInHand.onDate(loanType, user.userId(), today)` on `/summary`;
       4. `BorrowerNamePort.detailsOf`, `BranchReadService.namesOf`, `LoanOwnership.holdersOf` for the paged slice (or summary/sort set).
   - Compute `collectionStatus` (rule 6); filter by requested `statuses` (default `DUE,OVERDUE,PARTIAL,PAID_TODAY`); sort & slice `Page<DueLoanRow>` (`size` 1–100). If a deployment's open loans per scope grow past ~2,000, log a follow-up in `docs/KNOWN_GAPS.md` to move `totalDue` filtering/sorting into SQL.
3. **History (`history`):** `@Transactional(readOnly = true)`:
   - Validate `from` / `to` (default `today.minusDays(30)..today`, span ≤ 90 days), `mode` (`LookupService.exists("PAYMENT_MODE", mode)` when set → `400 INVALID_FILTER`), `page >= 0`, `1 <= size <= 100`.
   - Query `POSTED` `loan_receipt` rows joined with `loan_account` filtered by target branches, `receiptDate BETWEEN from AND to`, optional `agentUserId` (`collected_by`), optional `mode`, `includeReversed` (via `reversedIds` / `reversesReceiptId IS NULL`), and optional `q`.
   - For `OWN` scope: batch-load `heldDates = loanOwnership.heldDatesByLoan(loanType, callerId, candidateLoanIds, from, to)` once per call and include a receipt iff `receipt.collectedBy.equals(callerId)` **or** `heldDates.getOrDefault(receipt.loanId, Set.of()).contains(receipt.receiptDate)` before paginating.
   - Reuse `PostingSupport` `ReceiptSummary` / `REVERSED` derivation alongside `BorrowerNamePort.detailsOf` and `BranchReadService.namesOf`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/ledger/collection/CollectionPage.tsx`, `DuesTab.tsx`, `DueLoanCard.tsx`, `CollectionSummaryCards.tsx`, `CollectSheetDialog.tsx`, `PenaltyDrawer.tsx`, `HistoryTab.tsx`, `collectionApi.ts`, `frontend/src/shared/i18n/en/collection.json` |
| Route + required action | `/app/collection` (`collection.view`, `fallbackLanding: true`) in `appRoutes.ts` & `routes.tsx` |
| Menu entry | `collection-screen` under `collection` group (`sort_order = 400`, `phone_bar_allowed = 1`, `V23`). Existing `record-receipt` (`V12`, `sort_order = 401`, `/app/collection/receipt`) **stays** as the direct quick-collect route (`collection.record`-only users) |
| Replaces legacy screens | `Collections.jsx`, `AgentCollection.jsx`, `LoanCollectionPage.jsx` |

## 10. Edge cases

- `OWN` user with `agentUserId` != self on `/summary`, `/dues`, or `/history` → `403 SCOPE_NOT_ALLOWED`.
- `BRANCH` user passing foreign `branchId` → `403 FORBIDDEN`.
- `ALL`-scope user with empty `branchIds()` → `cashCollectedByMeToday` still returns their true `CashInHand.onDate` balance (not forced to `0`).
- `OWN` user holds `0` loans → `dues` returns empty page; `summary` loan dues are `0`, while `cashCollectedByMeToday` still reflects any cash they collected/reversed today; `filters/agents` returns `[]`.
- `GROUP` workspace before `T-41`/`T-42`: `ALL` and `BRANCH` return `sn_group` loans with `borrowerName = null`, `borrowerPhone = null`, `agentName = null` (`tel:` button hidden, `q` matches `loanNumber`/`receiptNumber` only, `filters/agents` = `[]`); `OWN` fails closed (`summary`/`dues` empty; `history` returns `collectedBy == callerId` only).
- Up-to-date `WEEKLY` / `MONTHLY` loan on a non-due day or `DAILY` loan on a skipped holiday: `collectionStatus = NOT_DUE` (or `ADVANCE` only if a future instalment has `paid_amount > 0`), excluded from the default today's list, visible when `status=ALL` or `status=NOT_DUE`.
- Loan with unpaid `PROCESSING_FEE` only (`todayEmiDue = 0`, `overdueEarlierDue = 0`, `penaltyDue = 0`, `bounceDue = 0`) → does **not** trigger `OVERDUE`.
- Final payoff / foreclosure closing a loan today (`CLOSED` / `FORECLOSED` with `POSTED` receipt today) → shown as `PAID_TODAY`, and **Collect** button hidden (`loanStatus` not open). `WRITTEN_OFF` loans stay excluded.
- `PENDING_CLEARANCE` receipts are excluded from `paidToday` and `collectedToday`.
- Same-day vs prior-day reversal (`T-38`): same-day reversal sets `paidToday = 0` and restores `totalDue`; prior-day reversal keeps per-loan `paidToday >= 0` while incrementing `priorDayReversedTodayAmount` / `reversedTodayAmount` and reducing `netMovementToday` (and `cashCollectedByMeToday` if `CASH`).
- `RecordReceiptForm` receives `409 CASH_LIMIT_EXCEEDED` (`T-37`) → error shown inside `CollectSheetDialog` preserving form inputs.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CollectionDueStatusTest` | `paidToday > 0, totalDue == 0` → `PAID_TODAY`; `paidToday > 0, totalDue > 0` → `PARTIAL`; `overdueEarlierDue > 0` or `penaltyDue > 0` or `bounceDue > 0` → `OVERDUE`; unpaid `PROCESSING_FEE` alone → not `OVERDUE`; `todayEmiDue > 0` only → `DUE`; `totalDue == 0, paidToday == 0, hasFuturePaid` → `ADVANCE`; `totalDue == 0, paidToday == 0, !hasFuturePaid` → `NOT_DUE`; `today > endDate` → `pastTenure = true` |
| U2 | `CollectionQueryValidationTest` | `q` length `1` or `> 60`, `from > to`, span > 90 days, invalid `status`/`mode`/`sort`, invalid `size` → `400 INVALID_FILTER` / `INVALID_PAGE_SIZE`; null workspace → `403 FORBIDDEN` |
| U3 | `CollectionScopeTest` | `OWN` with foreign `agentUserId` → `403 SCOPE_NOT_ALLOWED`; `BRANCH` with foreign `branchId` → `403 FORBIDDEN` |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migration on empty DB | — | `sn_core.menu_item` contains `collection-screen` (`sort_order = 400`, `phone_bar_allowed = 1`, `/app/collection`); `MenuSeedIntegrationTest` & `PermissionCatalogueConsistencyTest` pass |
| I2 | `GET /api/collection/summary` & `/dues` (`ALL`, `BRANCH`, `OWN` on `BUSINESS`) | `collection.view` (`ALL` / `BRANCH` / `OWN`) | `ALL` sees all branches (including `cashCollectedByMeToday` even with empty `branchIds()`); `BRANCH` sees assigned branches (`403` foreign `branchId`); `OWN` sees loans assigned on `today` (`T-36`); `cashCollectedByMeToday` matches `CashInHand.onDate` (`CASH` only, excludes `UPI`, includes prior-day `CASH` reversal) |
| I3 | `GET /api/collection/dues` math parity with `GET /api/loans/{id}/dues` & no-N+1 query count | `collection.view` | Every row's `totalDue` and `maxCollectible` equals `GET /api/loans/{id}/dues`; loan with overdue EMI + open penalty + partial receipt today returns exact figures & `PARTIAL`; Hibernate `Statistics` proves constant bounded SQL statements (`<= 12`) on a **100-row** page |
| I4 | `GET /api/collection/dues` & `/summary` on final payoff (`CLOSED` today), back-dated receipt today, waiver, same-day & prior-day reversals | `collection.view` | Final payment closing loan today still shows in `dues` as `PAID_TODAY` with `totalDue = 0`; back-dated receipt (`receipt_date = today - 2`) recorded today stays out of `paidToday`/`collectedToday` and shows in `history`; same-day reversal restores `totalDue` & nets `paidToday`/`collectedToday` to `0`; prior-day reversal increments `priorDayReversedTodayAmount` and reduces `netMovementToday` without negative `paidToday` |
| I5 | `GET /api/collection/dues` `q`, multi-status, `NOT_DUE`/`ADVANCE`, weekly non-due loan, & all sort options | `collection.view` | `q` finds by `loanNumber`, customer `name`, `phone`, `customerNumber`; `1`-char `q` → `400`; weekly loan on non-due day → `NOT_DUE` (excluded by default today's list, shown under `status=ALL`); advance-paid loan → `ADVANCE`; each sort (`totalDue,desc`, `loanNumber,asc`, `overdueInstalments,desc`) & multi-status (`DUE,OVERDUE`) verified |
| I6 | `GET /api/collection/history` (`from/to`, `agentUserId`, `mode`, `includeReversed`, `OWN` exact `receiptDate` scope) | `collection.view` | Ordered `receiptDate DESC, id DESC`; if caller held Loan X only on `[D-5, D-3]`, office receipts on `D-5..D-3` appear while `D-6`/`D-1` do **not**, and `collectedBy = callerId` always appears; `includeReversed=false` omits reversed & reversing; invalid `mode` → `400`; `OWN` with foreign `agentUserId` on `/history` & `/summary` → `403 SCOPE_NOT_ALLOWED`; `BRANCH` with foreign `branchId` on `/history` & `/summary` → `403 FORBIDDEN` |
| I7 | `GET /api/collection/filters/agents` | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns branch collectors; `OWN` returns `[]` |
| I8 | `GROUP` workspace queries | `collection.view` (`BRANCH` vs `OWN`) | `BRANCH` returns `sn_group` loans (`borrowerName = null`, `borrowerPhone = null`, `agentName = null`, `q` matches `loanNumber` only, `filters/agents = []`); `OWN` returns empty dues/summary and only `collectedBy == callerId` in `/history` |
| I9 | 403/401 for all 4 `/api/collection/**` endpoints | unprivileged / anon | `403` without `collection.view` / `401` without token |
| I10 | `ArchitectureTest` | — | Passes (`ledger` clean of `business`/`group`; all endpoints `@PreAuthorize`) |

**Playwright (`frontend/e2e/T-20-collection-screen.spec.ts`)** (mocked APIs)
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | `collection.view` + `collection.record` + `penalty.view` (`ALL`) | Open Collection from menu at desktop (`1280×800`) | Summary cards (incl. `Cash collected by me today`), `FilterBar`, and Dues table rendered; default shows today's actionable/paid rows (`NOT_DUE` excluded); **Collect** hidden on `PAID_TODAY` `CLOSED` row |
| P2 | same | Filter Dues by `q`, multi-select Status (`DUE,OVERDUE`, `ALL`), Branch, Agent; switch to **History** tab and test date range, `mode`, `includeReversed` filters | Query params updated cleanly; URL preserves filters; History links to `/app/receipts/:id` |
| P3 | same | Click **Collect** → submit receipt; also test mocked `409 CASH_LIMIT_EXCEEDED` | `RecordReceiptForm` sends `requestId`; `409 CASH_LIMIT_EXCEEDED` keeps inputs and shows limit error inside `CollectSheetDialog`; success renders `ReceiptCard` and refreshes Dues & Summary |
| P4 | same | Click **Penalties** → waive penalty in `PenaltyDrawer` | Embedded `PenaltyListPanel` calls `GET /penalties` & `POST /waive`; refreshes Dues & Summary |
| P5 | `collection.view` (`OWN` scope) | Open Dues & **History** tabs on **phone viewport (`390×844`)** | `DueLoanCard` stack + History phone cards rendered (no desktop table); Branch & Agent filters hidden; `tel:` call button present when phone exists; full-screen **Collect** sheet works |
| P6 | `collection.view` only (no `collection.record`, no `penalty.view`) | Open Dues and History tabs | **Collect** and **Penalties** buttons hidden; History tab still links to `/app/receipts/:id` |
| P7 | no `collection.view` | Navigate to `/app/collection` | Redirected to `/unauthorized` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | On Android / mobile browser (`Capacitor` APK or 360 px viewport), tap **Call** (`tel:`) and complete a cash receipt end-to-end | `tel:` opens dialer; bottom bar + full-screen Collect sheet fit without horizontal scroll or keyboard overlap |

## 12. Rollback

Code: revert the PR. DB (run as `sn_migrate`, then delete the `V23` row from `sn_core.flyway_schema_history`):
```sql
DELETE FROM sn_core.role_phone_bar
 WHERE menu_item_id IN (SELECT id FROM sn_core.menu_item WHERE item_key = 'collection-screen');
DELETE FROM sn_core.menu_item WHERE item_key = 'collection-screen';
```
Data impact: none (no domain/money tables modified).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `sn_core.menu_item` (`collection-screen`, `V23`)
- [ ] `docs/base/api.md`: the 4 `/api/collection/*` endpoints
- [ ] `docs/base/screens.md`: Collection screen (`/app/collection`, desktop & phone layout)
- [ ] `docs/base/features.md`: `H4`, and `H12` if deferred to `T-26` (Open Question 4); `T-11` doc note that Collection links to `/app/loans/status`
- [ ] `docs/base/open-questions.md`: `B5` (update deferral to post-`T-42` ticket — Open Question 2)
- [ ] `docs/architecture.md` §4: shared `BorrowerNamePort` / `LoanOwnership` extensions and `PostingSupport.loadOpenChargesByLoan`
- [ ] `docs/KNOWN_GAPS.md`: scale threshold (> 2,000 open loans) if triggered

## 14. Assumptions
1. All listed dependencies (`T-08`, `T-10`, `T-11`, `T-25`, `T-33`, `T-36`, `T-37`, `T-38`, `T-06`) are `MERGED` on `main`. Shared `BorrowerNamePort`, `LoanOwnership.holdersOf`, and `PostingSupport.loadOpenChargesByLoan` are built in `T-21` first and reused here (`OWNER DECISION PENDING`).
2. Reuses `T-08`'s `collection.view` / `collection.record` permissions without adding new permission codes or named-role seeds.
3. Collection (`/dues` and `/summary`) is strictly a `today` operational screen; historical as-of-date balance reconstruction belongs to `T-26`.
4. `cashCollectedByMeToday` reads `CashInHand.onDate` (`T-37` journal cash lines, `CASH` only, any branch of caller) so agent handover totals match to the paise.
5. In `GROUP` workspace, `ALL` and `BRANCH` work on `sn_group` loans with `null` borrower/agent fields, while `OWN` fails closed (`[]` dues/summary, `collectedBy`-only history) until `T-41` (`member`) and `T-42` (`centre_agent`).
6. Open-loan volume per scoped query stays `<= 2,000` loans (`< 300 ms` p95 via SQL `GROUP BY`); exceeding this triggers moving computed due sorting/filtering into SQL (`docs/KNOWN_GAPS.md`).
7. GPS coordinates (`latitude`/`longitude` on `ReceiptRequestDto`) remain optional when browser geolocation is permitted.
8. Migration is drafted as `V23`; builder renumbers at `/build` time if `T-21` or `T-34` merges first.

## 15. Open questions

1. **Default Dues filter ("Today's list" vs `ALL`):** Default `/app/collection` Dues tab to **today's actionable & paid loans** (`DUE`, `OVERDUE`, `PARTIAL`, `PAID_TODAY`, i.e., `totalDue > 0 || paidToday > 0`, sorted `totalDue,desc`), keeping multi-select `status` with `ALL` (which also includes `NOT_DUE` and `ADVANCE`)?
   *Proposed / recommended:* Default to `DUE,OVERDUE,PARTIAL,PAID_TODAY` (`totalDue > 0 || paidToday > 0`), sorted `totalDue,desc` (matching legacy where paid-today loans stay visible in green without cluttering the list with `NOT_DUE` weekly/holiday loans).
2. **Deferring Group centre-collection sheet (`B5`):** `docs/base/open-questions.md:137` currently assigns `B5` (centre-level bulk collection) to `T-20`, before centres exist in `sn_group`. Confirm deferring `B5` to a dedicated post-`T-42` ticket and updating `docs/base/open-questions.md` + Differs D13?
   *Proposed / recommended:* Yes — defer `B5` to a new post-`T-42` ticket (`T-52`), keeping `T-20` on per-loan Collection + phone layout.
3. **Phone bottom bar pin (`T-06`):** `V23` sets `phone_bar_allowed = 1` on `collection-screen` (`sort_order = 400`, right before `record-receipt` `401`) with **no** `role_phone_bar` seed rows (seeding named roles violates `CLAUDE.md` rule 5), relying on `T-06` auto-fill and `T-24` admin pinning. Confirm.
   *Proposed / recommended:* Yes — no `role_phone_bar` seeds; rely on `T-06` auto-fill + `T-24` pinning.
4. **Feature `H12` ("instalments due today or in a period"):** `docs/base/features.md:120` maps `H12` (`"Due list: instalments due today or in a period"`) to `T-20`, whereas rule 4 evaluates **today** only because live balances cannot reconstruct past due dates. Should `T-20` stay today-only (moving period due lists to `T-26` and updating `features.md`), **or** add an optional future window (`dueFrom..dueTo` for upcoming `due_date > today` instalments on live balances)?
   *Proposed / recommended:* Keep `T-20` today-only on `/dues`, move period due lists to `T-26`, and update `H12` in `docs/base/features.md` (Differs D13).
