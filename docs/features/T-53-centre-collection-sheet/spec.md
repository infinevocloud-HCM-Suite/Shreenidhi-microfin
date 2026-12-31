# T-53 — Group centre collection sheet: bulk collection per centre (`B5`)

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | F. Group loans |
| Loan type | Group |
| Branch | `feature/T-53-centre-collection-sheet` |
| PR | #144 (merged 2026-12-31) |
| Depends on | T-42 (MERGED), T-20 (MERGED) |
| Approved by / date | S Banerjee (owner), 2026-12-31 (spec and code reviewed together at the owner's request) |

## 1. Requirement

Group-loan collections happen at scheduled **centre meetings** (`sn_group.centre`), where a field agent collects repayments from multiple centre members during one visit and expects to post one receipt per loan from a single centre collection sheet rather than opening each loan individually on `/app/collection`.

In addition, T-20 (`Collection screen`) deferred **group-loan ownership** (`H4` — resolving which agent holds a group loan via the centre's agent assignment) to T-42 / T-53 because group centres and `centre_agent` did not exist yet when T-20 was built.

T-53 delivers:
1. **`GroupLoanOwnership`** (`implements LoanTypeOwnership` for `LoanType.GROUP`), wiring group loan ownership from `sn_group.loan_account` -> `sn_group.member_loan_application` -> `sn_group.centre_agent` so `OWN` scope and holder attribution (`holdersOf`, `heldLoanIds`, `heldPeriods`, `holdersBetween`) work across Collection, Dashboard, Period Due List, and Reports.
2. **Centre Collection Sheet API & Screen** (`/app/collection/centre-sheet`) inside the `GROUP` workspace: list centres with today's collection totals, open a centre's loan collection sheet showing member/leader dues, fill/adjust per-loan amounts and payment modes, and atomically post one receipt per non-zero loan through `PostingService.postReceipt`.

Users: field agents (`OWN` scope over their currently held centres), branch cashiers / branch managers (`BRANCH` scope over centres in their assigned branches), and group admins / accountants (`ALL` scope across all group branches).

---

## 2. Business rules

All money values use `BigDecimal` (scale 2, `RoundingMode.HALF_UP`) and DB `DECIMAL(15,2)`. All timestamps/dates use injected `Clock` via `AppTime` (IST). **Single ledger write path (`CLAUDE.md` rule 7):** every receipt posted from the centre collection sheet MUST call `PostingService.postReceipt(ReceiptCommand, CurrentUser)` — this feature never inserts or mutates `loan_receipt`, `loan_allocation`, `loan_installment`, `loan_account`, or `journal_entry` directly.

1. **Permission & workspace.**
   - Viewing the centre collection list and centre collection sheet requires **`collection.centre_sheet.view`** (`SCREEN`, `loan_type = 'GROUP'`, `sort_order = 405`, `scope_applies = 1`).
   - Submitting a bulk centre collection requires **`collection.record`** (`SCREEN`, `loan_type = 'BOTH'`, seeded by V12), enforcing its own data scope (`ALL`, `BRANCH`, or `OWN`) as well as existing sub-permissions inside `PostingService`:
     - `collection.emi_only` when any item sets `emiOnly = true`
     - `collection.backdate` (and non-blank `reason` 5..200 chars) when `receiptDate < today`
     - `collection.record_for_other` when `collectedBy` differs from `user.userId()`
   - The `GROUP` workspace is required:
     - `collection.centre_sheet.view` is `loan_type = 'GROUP'`, so non-`GROUP` workspaces do not receive it in JWT grants.
     - `POST /api/group/centre-collections/{centreId}` (`collection.record`, `BOTH`) validates the request body first and then rejects any `user.loanType() != LoanType.GROUP` with `403 FORBIDDEN` (`"Active GROUP workspace is required"`).

2. **Group loan ownership (`GroupLoanOwnership` / `H4`).**
   - A group loan `la` belongs to the centre recorded on its originating application: `sn_group.loan_account.application_id -> sn_group.member_loan_application.centre_id`.
   - On date `d`, a centre's agent rows overlapping `d` are `sn_group.centre_agent ca` where `ca.centre_id = centreId AND ca.start_date <= d AND (ca.end_date IS NULL OR ca.end_date >= d)`.
   - **Boundary handoff tie-break:** Because `CentreService.changeAgent` sets the outgoing row's `end_date = today` and the incoming row's `start_date = today, end_date = NULL` on handoff day, if multiple rows cover date `d`, the holder is chosen deterministically by:
     `ORDER BY (CASE WHEN ca.end_date IS NULL THEN 0 ELSE 1 END) ASC, ca.start_date DESC, ca.id DESC`.
   - If a centre has no overlapping `centre_agent` row on date `d`, its loans have **no holder** on date `d` (`holds = false`, excluded from `heldLoanIds`, omitted from `holdersOf`).
   - `heldPeriods(agentUserId, from, to)` and `holdersBetween(loanIds, from, to)` sweep disjoint day intervals `[segStart, segEnd]` inside `[from, to]` using the same winner precedence per segment and merge adjacent contiguous segments having the same `(loanId, agentUserId)`.

3. **Data scope on Centre Collection Sheet (`ALL`, `BRANCH`, `OWN`).**
   - **List (`GET /api/group/centre-collections`):**
     - `ALL`: all group branches; optional `branchId` narrows to that branch.
     - `BRANCH`: restricted to `user.branchIds()`. Passing `branchId` outside `user.branchIds()` throws `403 SCOPE_NOT_ALLOWED`. Empty `branchIds` returns an empty page.
     - `OWN`: restricted to centres where `user.userId()` is currently the active agent (`ca.end_date IS NULL AND ca.agent_user_id = :userId`); optional `branchId` narrows without throwing `403` (matching `CollectionQueryService`).
   - **Sheet detail (`GET /api/group/centre-collections/{centreId}`)** and **Bulk collect (`POST /api/group/centre-collections/{centreId}`):**
     - Out-of-scope or missing `centreId` returns `404 NOT_FOUND` (`CENTRE_NOT_FOUND`), preventing cross-branch / cross-agent centre enumeration.
     - For `POST`, `PostingService.postReceipt` additionally enforces `PostingSupport.assertLoanInScope` on `collection.record` using the effective `receiptDate` (so backdating across an agent handoff checks the agent holding the centre on that `receiptDate`).

4. **Centre list filtering & summary (`GET /api/group/centre-collections`).**
   - Includes centres whose `status IN ('ACTIVE', 'INACTIVE')` (never `CLOSED` unless a `CLOSED` centre still has an open loan, which `T-42` prevents for active members). Unless `includeInactive=true`, defaults to `ACTIVE` centres plus any `INACTIVE` centre that still has `>= 1` open loan (`ACTIVE`, `OVERDUE`, `NPA`).
   - Optional filters:
     - `branchId`: exact branch match (validated per rule 3).
     - `meetingDay`: exact `MeetingDay` (`MON..SUN`, `DAILY`) OR **`TODAY`** (matches `today.getDayOfWeek()` mapped to `MON..SUN` **plus** `DAILY` centres). Unknown token -> `400 INVALID_FILTER`.
     - `q`: optional search trimmed (2..60 chars, or >= 3 chars if all digits; blank ignored; invalid length -> `400 INVALID_FILTER`), case-insensitive substring match against `centre.name` or `centre.centre_number`.
   - Ordered by `centre.name ASC, centre.id ASC` (page `>= 0`, size `1..100` default `20`).
   - Per-centre summary counts & amounts (`openLoanCount`, `dueLoanCount`, `collectedTodayCount`, `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday`) use the same loan inclusion and due rules as rules 5–6.

5. **Loans included on a centre's sheet (`GET /api/group/centre-collections/{centreId}`).**
   - Includes every `sn_group.loan_account la` linked via `sn_group.member_loan_application app` (`app.centre_id = :centreId`) where:
     - `la.status IN ('ACTIVE', 'OVERDUE', 'NPA')`, **OR**
     - `la` is `CLOSED` / `FORECLOSED` and has at least one `POSTED` non-reversal receipt with `receipt_date = today` (so loans settled/closed earlier today still appear on today's sheet as `PAID_TODAY`, matching `T-20` rule 7 / `I4`).
   - Active centre leader (`sn_group.centre_member` where `centre_id = :centreId AND left_on IS NULL AND is_leader = 1`) sets `leader = true` on that member's row(s).
   - **Ordering:** `leader DESC, borrowerName ASC NULLS LAST, loanNumber ASC` — keeps rows stable while the user enters collection amounts.

6. **Per-loan dues, status, and centre header totals (shared calculation, zero drift vs T-20).**
   - Uses the exact same open-instalment, open-charge (`PENALTY`, `BOUNCE`, `PROCESSING_FEE`, `OTHER_FEE`), reversal/waiver exclusion, `FORECLOSED` / `WRITTEN_OFF` zero clamp, `pastTenure` (`today.isAfter(endDate)`), `paidToday` (non-reversal `POSTED` receipts today excluding receipts reversed today), and `DueLoanStatus` (`PAID_TODAY`, `OVERDUE`, `PARTIAL`, `DUE`, `NOT_DUE`, `ADVANCE`) derivation via `CollectionQueryService.dueRowsForLoans`.
   - Centre header totals (`todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `chargesDue`, `totalDue`, `collectedToday`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount`) aggregate across all included loans of that centre on `today`. `cashCollectedByMeToday` reports the acting user's `CASH` collections `today` in the `GROUP` ledger (via `CashInHand.onDate(LoanType.GROUP, userId, today)`), helping agents track proximity to `cash.limit_per_agent`.

7. **Bulk collection submission (`POST /api/group/centre-collections/{centreId}`).**
   - Accepts `receiptDate?`, `reason?`, `collectedBy?`, `latitude?`, `longitude?`, and non-empty `items` (`1..100` entries), each with `(loanId, requestId, amount > 0, mode, reference?, emiOnly?)`.
   - Rejects duplicate `loanId` (`DUPLICATE_LOAN`) or duplicate `requestId` (`DUPLICATE_REQUEST_ID`) within the same request (`400 VALIDATION_FAILED`).
   - Verifies every requested `loanId` exists in `sn_group.loan_account` and belongs to `centreId` via `sn_group.member_loan_application.centre_id == centreId`. Any loan missing or in a different centre throws `400 RuleViolationException("LOAN_NOT_IN_CENTRE", ...)` with `loanId` and `loanNumber` (if known) in ProblemDetail properties.
   - **Atomic batch & deadlock-free lock order:** Executes inside a single `@Transactional` boundary and processes items sorted by **`loanId ASC`** so all pessimistic locks inside `PostingService.postReceipt` are acquired in strictly ascending `loanId` order.
   - Any `ApiException` raised on a row (e.g. `AMOUNT_EXCEEDS_DUE`, `CASH_LIMIT_EXCEEDED`, `REFERENCE_ALREADY_USED`, `LOAN_NOT_OPEN`, `REQUEST_ID_REUSED`, `COLLECTOR_INVALID`, `RECEIPT_BACKDATED_TOO_FAR`, `BACKDATE_REASON_REQUIRED`) rolls back the **entire transaction** (including `NumberGenerator` receipt sequences), preserves the original HTTP status, error `code`, `detail`, and existing properties, and adds `loanId` and `loanNumber` to the RFC 9457 `ProblemDetail` properties so the UI highlights the exact failing row.
   - **Idempotent replay:** Client sends one unique `requestId` per loan row. If an identical retry reaches the server after commit, `PostingService.postReceipt` returns `replayed = true` for each matching row. The bulk response sets `replayed = true` when **every** item in the request had `replayed == true` (controller returns `200 OK`; otherwise `201 Created`). Results are returned in the caller's original `items` order.

8. **Audit & Journal.**
   - Every receipt creates its `sn_group.loan_receipt`, `loan_allocation`, updated `loan_installment` / `loan_account`, double-entry `journal_entry`/`journal_line`, and `sn_core.audit_log` inside `PostingService` (`T-08`). No separate batch table or extra journal rule is needed.

---

## 3. Legacy behaviour (reference)

> **Note:** Local legacy reference worktrees (`D:\shreenidhi-legacy-ref\`) are not mounted on this machine. References below reflect already-documented findings in `docs/base/features.md` (`H4`, `H12`) and `docs/base/open-questions.md` (`B5`).

| # | Rule as the legacy app does it | Source ref | Kept? |
|---|---|---|---|
| 1 | Centre-wise collection screen allows collecting across multiple members of a centre in one submission, creating one receipt per member loan | `docs/base/open-questions.md` (`B5`) | Yes — rebuilt on `PostingService` |
| 2 | Group collection list shows only centres assigned to the logged-in field agent for agents, and branch/all centres for managers | `docs/base/features.md` (`H4`) | Yes — via `GroupLoanOwnership` and `ALL`/`BRANCH`/`OWN` scopes |

---

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Role-name checks in controllers/UI (`AGENT`, `ADMIN`) | Action permissions `collection.centre_sheet.view` + `collection.record` with `ALL` / `BRANCH` / `OWN` scope from JWT | `CLAUDE.md` rule 5; T-03 / T-42 pattern |
| 2 | Direct collection inserts / balance overwrites | Atomic batch invoking `PostingService.postReceipt` per row in `loanId ASC` lock order with per-row `requestId` | `CLAUDE.md` rule 7 (one ledger write path, gap-free receipts, double-entry journal) |
| 3 | Whole-sheet cash-only assumption or single payment mode | Shared batch default mode + per-row `mode`, `reference`, and permission-gated `emiOnly` override | Supports mixed Cash / UPI member payments at the same meeting |
| 4 | Non-atomic loop leaving partial receipts on error | Single transaction rolls back all rows cleanly on failure and identifies the failing `loanId` / `loanNumber` | Prevents orphan receipt numbers and half-submitted batches |

---

## 5. Database

No table DDL changes are required: `sn_group.centre`, `centre_agent`, `centre_member`, `member`, `member_loan_application`, `loan_account`, `loan_installment`, `loan_charge`, `loan_allocation`, and `loan_receipt` already exist from `V26` (`T-54`).

| Schema.table | New / Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (seed row) | Adds `collection.centre_sheet.view` (`SCREEN`, `loan_type = 'GROUP'`, `sort_order = 405`, `scope_applies = 1`) |
| `sn_core.role_permission` | Changed (seed row) | Grants `collection.centre_sheet.view` (`scope = 'ALL'`) to `ADMIN` |
| `sn_core.menu_item` | Changed (seed row) | Adds `centre-collection` (`ITEM`, parent `collection`, `label_key = 'menu.centre-collection'`, `path = '/app/collection/centre-sheet'`, `icon = 'rupee'`, `loan_type = 'GROUP'`, `sort_order = 407`, `phone_bar_allowed = 0`) |

```sql
-- backend/src/main/resources/db/migration/V38__T-53_centre_collection_permissions_menu.sql
-- T-53: group centre collection sheet permission, ADMIN grant, and Collection menu entry.
-- No sn_group DDL changes: tables exist from V26 (T-54). created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'collection.centre_sheet.view', 'SCREEN', NULL,
       'Collection: view group centre collection sheet',
       'GROUP', 405, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'collection.centre_sheet.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'collection.centre_sheet.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu (under Collection group, GROUP workspace only)
INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id,
    loan_type, sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'centre-collection', 'ITEM', g.id, 'menu.centre-collection', 'Centre collection',
       '/app/collection/centre-sheet', 'rupee', p.id, 'GROUP', 407, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.centre_sheet.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'centre-collection');
```

Data from legacy: N/A — migrated centres (`03b-group-masters`) and loans (`04b-group-loans-replay`) already populate `sn_group.centre`, `centre_agent`, `centre_member`, `member_loan_application`, `loan_account`, and `loan_installment`.

---

## 6. Domain / DTOs

| Class / Record | Package | New / Changed | Role & Fields |
|---|---|---|---|
| `CentreCollectionPermissions` | `com.shreenidhi.microfin.group.collection` | New | `@PermissionDef` constant `VIEW = "collection.centre_sheet.view"` |
| `GroupLoanOwnership` | `com.shreenidhi.microfin.group.centres` | New | `implements LoanTypeOwnership` (`LoanType.GROUP`), backed by `sn_group.loan_account` -> `member_loan_application.centre_id` -> `centre_agent` |
| `CollectionQueryService` | `com.shreenidhi.microfin.ledger.collection` | Changed | Adds `dueRowsForLoans(LoanType, List<? extends LoanAccountBase>, LocalDate)` reusing `evaluateLoans` and `hydrateDueRows` so T-53 matches T-20 dues and status derivation without duplicating logic |
| `CollectionFilterSupport` | `com.shreenidhi.microfin.ledger.collection` | Changed | Class and `validateSearchQuery`, `validatePageParams`, `likeContainsPattern` made `public` so the centre list reuses T-20's `q` / page / size validation (behaviour unchanged) |
| `CentreCollectionService` | `com.shreenidhi.microfin.group.collection` | New | Read list/sheet queries + atomic bulk `collect(...)` delegating each row to `PostingService.postReceipt` |
| `CentreCollectionController` | `com.shreenidhi.microfin.group.collection.api` | New | REST endpoints under `/api/group/centre-collections` |
| `CentreCollectionSummaryRow` | `com.shreenidhi.microfin.group.collection.api` | New | `centreId`, `centreNumber`, `centreName`, `branchId`, `branchName`, `meetingDay`, `meetingTime`, `meetingPlace`, `status`, `currentAgentUserId`, `currentAgentName`, `activeMemberCount`, `openLoanCount`, `dueLoanCount`, `collectedTodayCount`, `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `totalDue`, `collectedToday` |
| `CentreCollectionLoanRow` | `com.shreenidhi.microfin.group.collection.api` | New | `loanId`, `loanNumber`, `borrowerId`, `borrowerName`, `borrowerPhone`, `leader`, `loanStatus`, `instalmentAmount`, `todayEmiDue`, `overdueEarlierDue`, `instalmentDue`, `instalmentOutstanding`, `penaltyDue`, `bounceDue`, `feeDue`, `chargesDue`, `totalDue`, `maxCollectible`, `overdueInstalments`, `nextDueDate`, `paidToday`, `collectionStatus`, `pastTenure` |
| `CentreCollectionSheetResponse` | `com.shreenidhi.microfin.group.collection.api` | New | `date`, `centreId`, `centreNumber`, `centreName`, `branchId`, `branchName`, `meetingDay`, `meetingTime`, `meetingPlace`, `status`, `currentAgentUserId`, `currentAgentName`, `activeMemberCount`, `todayEmiDue`, `overdueEarlierDue`, `penaltyDue`, `chargesDue`, `totalDue`, `collectedToday`, `cashCollectedByMeToday`, `openLoanCount`, `loansDueCount`, `loansCollectedTodayCount`, `loansPendingCount`, `paymentModes` (`List<LookupValueDto>`), `collectors` (`List<StaffRef>` when `collection.record_for_other` & scope != `OWN`), `rows` (`List<CentreCollectionLoanRow>`) |
| `CentreCollectionRequest` | `com.shreenidhi.microfin.group.collection.api` | New | `receiptDate` (`LocalDate?`), `reason` (`@Size(max = 200)`), `collectedBy` (`Long?`), `latitude` (`BigDecimal?`), `longitude` (`BigDecimal?`), `items` (`@NotEmpty @Size(max = 100) @Valid List<CentreCollectionItemRequest>`) |
| `CentreCollectionItemRequest` | `com.shreenidhi.microfin.group.collection.api` | New | `loanId` (`@NotNull`), `requestId` (`@NotBlank @Pattern("^[A-Za-z0-9-]{8,64}$")`), `amount` (`@NotNull @DecimalMin("0.01")`), `mode` (`@NotBlank`), `reference` (`@Size(max = 50)`), `emiOnly` (`Boolean?`) |
| `CentreCollectionSubmitResponse` | `com.shreenidhi.microfin.group.collection.api` | New | `centreId`, `centreNumber`, `centreName`, `receiptDate`, `collectedCount`, `totalCollectedAmount`, `replayed`, `receipts` (`List<ReceiptResponse>`) |
| `CentreCollectionRowException` | `com.shreenidhi.microfin.group.collection` | New | Internal `ApiException` wrapper preserving original `status`, `code`, `detail`, `errors`, `properties` plus `loanId` & `loanNumber` on batch row failure |

---

## 7. Endpoints

Acting user and workspace come from `CurrentUsers.require()`, never from headers or query/body parameters.

| Method | Path | Action (`hasAuthority`) | Request params / body | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/centre-collections` | `collection.centre_sheet.view` | `q?`, `branchId?`, `meetingDay?` (`MON..SUN\|DAILY\|TODAY`), `includeInactive?` (`false`), `page=0`, `size=20` | `200 Page<CentreCollectionSummaryRow>` | `400 INVALID_FILTER` / `INVALID_PAGE_SIZE`, `401 UNAUTHENTICATED`, `403 FORBIDDEN` / `SCOPE_NOT_ALLOWED` |
| `GET` | `/api/group/centre-collections/{centreId}` | `collection.centre_sheet.view` | Path `centreId` | `200 CentreCollectionSheetResponse` | `401 UNAUTHENTICATED`, `403 FORBIDDEN`, `404 CENTRE_NOT_FOUND` |
| `POST` | `/api/group/centre-collections/{centreId}` | `collection.record` | Path `centreId`, JSON `CentreCollectionRequest` | `201 CentreCollectionSubmitResponse` (`200` when `replayed == true`) | `400 VALIDATION_FAILED` / `LOAN_NOT_IN_CENTRE` / `AMOUNT_EXCEEDS_DUE` / `BACKDATE_REASON_REQUIRED` / `RECEIPT_BACKDATED_TOO_FAR` / `MODE_INVALID` / `REFERENCE_REQUIRED`, `401 UNAUTHENTICATED`, `403 FORBIDDEN`, `404 CENTRE_NOT_FOUND`, `409 LOAN_NOT_OPEN` / `CASH_LIMIT_EXCEEDED` / `REFERENCE_ALREADY_USED` / `REQUEST_ID_REUSED` |

---

## 8. Service logic

### `GroupLoanOwnership`
1. `holds(loanId, userId, on)` and `heldLoanIds(userId, on)`: join `sn_group.loan_account la -> sn_group.member_loan_application app -> sn_group.centre_agent ca` on `ca.centre_id = app.centre_id`, filtering `ca.start_date <= :on AND (ca.end_date IS NULL OR ca.end_date >= :on)`, applying rule 2 tie-break (`end_date IS NULL` first, then newest `start_date DESC, id DESC`).
2. `holdersOf(loanIds, onDate)`: process `loanIds` in chunks of 500; fetch `(la.id, app.centre_id, ca.agent_user_id, ca.start_date, ca.end_date, ca.id)` matching `onDate`; reduce to one winning `agent_user_id` per `loanId` via rule 2 tie-break; batch-load `staffReadService.displayNames(...)`.
3. `heldPeriods(agentUserId, from, to)` and `holdersBetween(loanIds, from, to)`: resolve contiguous winning holder segments per centre across boundary dates in `[from, to]` (preferring open `end_date IS NULL` when a segment is active on open tail, else newest `start_date DESC, id DESC`), map to each loan of the centre, and coalesce adjacent contiguous intervals (`prev.to().plusDays(1).equals(next.from())`).

### `CentreCollectionService`
1. **List (`listCentres`):**
   - Resolve `ScopeFilter scope = DataScopes.filter(CentreCollectionPermissions.VIEW)`.
   - Validate `branchId`, `meetingDay` (`TODAY` resolves to IST `today.getDayOfWeek()` code + `DAILY`), `q`, `page`, `size`. If `BRANCH` scope receives disallowed `branchId`, throw `403 SCOPE_NOT_ALLOWED`. Short-circuit empty `BRANCH` list or `OWN` with 0 held centres.
   - Fetch paged `Centre` rows (`ACTIVE`, or `INACTIVE` if `includeInactive` or having open loans, excluding `CLOSED` with 0 open loans).
   - Batch-load for page's centres (zero N+1): branch names (`BranchReadService.namesOf`), current open agents (`CentreAgentRepository.findByCentreIdInAndEndDateIsNull` + `StaffReadService.displayNames`), active member counts (`CentreMemberRepository.countActiveByCentreIdIn`), and group loans of those centres (`ACTIVE`/`OVERDUE`/`NPA` + closed/foreclosed with `receipt_date = today` posted receipts) aggregated via `CollectionQueryService.dueRowsForLoans`.
2. **Sheet detail (`getSheet`):**
   - Resolve `scope = DataScopes.filter(CentreCollectionPermissions.VIEW)`, look up `Centre` checking `scope` (`ALL`, `BRANCH` via `branchId`, `OWN` via current open `centre_agent.agent_user_id == userId`), else `404 CENTRE_NOT_FOUND`.
   - Load included loans of `centreId` + active leader member ids from `sn_group.centre_member`.
   - Compute per-loan dues/status/paidToday + header summary via `CollectionQueryService.dueRowsForLoans`, sort rows by `leader DESC, borrowerName ASC NULLS LAST, loanNumber ASC`, populate `paymentModes` (`LookupService`), `cashCollectedByMeToday` (`CashInHand.onDate`), and `collectors` (`StaffReadService.activeHoldersInBranch(LoanType.GROUP, CollectionPermissions.COLLECTION_RECORD, centre.getBranchId())` when permitted).
3. **Bulk submit (`collect`):**
   - Validate `user.loanType() == LoanType.GROUP` (else `403 FORBIDDEN`).
   - Resolve `recordScope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_RECORD)` and verify `centreId` exists and falls in `recordScope` (else `404 CENTRE_NOT_FOUND`).
   - Check duplicate `loanId` / `requestId` in `req.items()`.
   - Load all referenced `GroupLoanAccount`s and their `member_loan_application.centre_id`; reject missing loan or wrong centre before calling `PostingService`.
   - Sort items by `loanId ASC`, execute `postingService.postReceipt(cmd, user)` for each row (wrapping any `ApiException` via `CentreCollectionRowException` to attach `loanId` & `loanNumber` while rolling back `@Transactional`).
   - Re-order returned `ReceiptResponse` list to match caller's input order and build `CentreCollectionSubmitResponse`.

---

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/collection/CentreCollectionPage.tsx` (+ subcomponents) |
| Route & permission | `/app/collection/centre-sheet` (`appRoutes.ts` with `requiredAction: 'collection.centre_sheet.view'`, `fallbackLanding: true`) |
| Menu entry | `Collection` -> `Centre collection` (`/app/collection/centre-sheet`, `GROUP` workspace only) |
| Shortcut link | `CentreDetailPage.tsx` adds a `"Collect Sheet"` button (`/app/collection/centre-sheet?centreId={id}`) when `useCan('collection.centre_sheet.view')`; `CollectionPage.tsx` shows a `"Centre collection sheet"` shortcut button in `GROUP` workspace when `useCan('collection.centre_sheet.view')` |

UI elements:
- **Centre Finder panel/view** (shown when no `centreId` is selected, with quick `"Change centre"` back button when a sheet is open):
  - `FilterBar`: Search (`q`: centre # / name), Branch selector (`BranchField`, hidden for `OWN` scope), Meeting Day selector (`All`, `Today`, `Mon..Sun`, `Daily`).
  - Responsive centre list (desktop table / phone cards) showing Centre # & Name, Meeting Day & Time/Place, Agent, Due / Open Loans, Total Due, Collected Today, and `"Open Sheet"` action.
- **Selected Centre Sheet view** (`/app/collection/centre-sheet?centreId=<id>`):
  - **Header & Summary strip**: Centre name/number, meeting day/place, agent, `Total due`, `Collected today`, `Cash collected by me today`, `Due / Collected / Pending` loan counts.
  - **Batch Controls** (visible when `useCan('collection.record')`):
    - Default Payment Mode (`CASH`, `UPI`, `BANK_TRANSFER`, `CHEQUE`) with `"Apply to all rows"` / live default for unfilled modes.
    - Receipt Date + conditional Backdate Reason (visible only when `useCan('collection.backdate')`).
    - Collected By selector (visible only when `useCan('collection.record_for_other')` and scope != `OWN`).
    - Quick buttons: `"Fill Today Due"` (fills `totalDue > 0` into open rows not yet paid today) and `"Clear All"`.
  - **Sheet Rows** (Desktop table `>= md`, compact cards `< md`):
    - Member name (`Leader` chip if `leader`), phone (`tel:`), Loan #, Loan Status chip, Overdue / Today EMI / Penalty, Total Due, Paid Today, Collection Status chip.
    - Amount input (numeric decimal), row Mode select, row Reference input (required when row mode != `CASH`), row `EMI only` switch (only when `useCan('collection.emi_only')`).
    - Highlights the offending row if backend returns `properties.loanId`.
  - **Batch Footer & Submit**: live count of entered rows + sum of entered amounts + `"Submit Collection"` button.
  - **Submitted Receipts Summary**: banner + table/cards of posted receipts (`Receipt #` link to `/app/receipts/:id`, Borrower, Mode, Amount, `"Open Receipt"`), plus `"Back to centres"` / `"Reload sheet"`.
- Full `en` and `kn` translations (`centreCollection.json` + `menu.centre-collection` in `shell.json`, covered by `i18n.test.ts`).

---

## 10. Edge cases

- Calling `/api/group/centre-collections/{centreId}` (GET or POST) for a centre in another branch (`BRANCH` scope) or held by another agent (`OWN` scope) -> `404 CENTRE_NOT_FOUND`.
- Submitting a `loanId` belonging to another centre -> `400 LOAN_NOT_IN_CENTRE` with `loanId` in `ProblemDetail`; zero receipts posted.
- Submitting `loanIds` in descending order `[20, 10]` -> backend locks `10` before `20`, returns receipts in caller order `[20, 10]`.
- Item 1 succeeds validation and posts, Item 2 fails `AMOUNT_EXCEEDS_DUE` or `CASH_LIMIT_EXCEEDED` or `REFERENCE_ALREADY_USED` -> whole transaction rolls back; Item 1 has zero `loan_receipt`, zero `loan_allocation`, zero `journal_entry`, and zero wasted `number_sequence` increment; `ProblemDetail` identifies Item 2's `loanId` and `loanNumber`.
- Idempotent retry of the exact same batch (`requestId` per row) after commit -> returns `200 OK` with `replayed: true` and does not create duplicate receipts or double-count money.
- Partial reuse (same `requestId` for same loan with different `amount`) -> `409 REQUEST_ID_REUSED` and full rollback.
- Centre has an open `ACTIVE`/`OVERDUE`/`NPA` loan and another loan `CLOSED` today after earlier payment -> sheet shows both (`PAID_TODAY` row has disabled amount input; open row remains collectible).
- Centre has active members with no open loans -> shows `activeMemberCount > 0`, `openLoanCount = 0`, empty loan table with clear message (`noOpenLoans`).
- Centre handoff `today`: outgoing agent `end_date = today`, incoming agent `start_date = today, end_date = NULL` -> `GroupLoanOwnership` attributes the centre's loans today strictly to the incoming agent; outgoing agent's `OWN` collection list no longer shows it today.
- `BRANCH` user with zero assigned branches or `OWN` user with zero held centres -> `200` empty page with zero errors (never SQL `IN ()`).
- Caller enters amount `0` or leaves blank for 2 of 5 members in UI -> UI submits only positive-amount rows; members with `0`/blank are untouched.

---

## 11. Tests

**Backend unit** (`com.shreenidhi.microfin.group.centres` & `com.shreenidhi.microfin.group.collection` + `ArchitectureTest`)
| ID | Class / Test | Assertion |
|---|---|---|
| U1 | `GroupLoanOwnershipUnitTest` | Null/empty inputs return false/empty; handoff-day boundary precedence prefers open (`end_date IS NULL`) then newest `start_date, id`; chunking handles > 500 IDs. |
| U2 | `CentreCollectionFilterUnitTest` | `meetingDay=TODAY` matches `today.getDayOfWeek()` + `DAILY`; invalid `meetingDay` or 1-char `q` throws `INVALID_FILTER`; duplicate `loanId`/`requestId` detected cleanly. |
| U3 | `ArchitectureTest` (existing) | Passes all 31 rules (`group` / `ledger` isolation, `@PreAuthorize`, `@Table(catalog = ...)`, `Clock` / `AppTime`). |

**Backend integration (Testcontainers)** — `CentreCollectionControllerIntegrationTest` + `PermissionCatalogueConsistencyTest` + `EndpointSecurityTest` + `MenuSeedIntegrationTest`
| ID | Endpoint / Component | Scenario | Expected |
|---|---|---|---|
| I1 | Flyway `V38` & seeds (`PermissionCatalogueConsistencyTest`, `MenuSeedIntegrationTest`) | Seed check on startup | `collection.centre_sheet.view` (`GROUP`, `SCREEN`, `sort_order=405`, `scope=1`) granted `ALL` to `ADMIN`; menu item `'centre-collection'` (`sort_order=407`, `GROUP`, `phone_bar_allowed=0`) linked without `role_phone_bar` pins. |
| I2 | All new endpoints (`EndpointSecurityTest` + IT) | Anonymous / missing authority (`noPerm`) / wrong workspace (`LoanType.BUSINESS` on valid POST body) | `401` anonymous, `403` missing authority, `403` `BUSINESS` workspace on `POST`. |
| I3 | `GroupLoanOwnership` on Collection & Reports (`CollectionControllerIntegrationTest` / IT) | Group centre has `centre_agent` Agent1 (`BRANCH` vs `OWN` vs handoff `today` to Agent2) | `/api/collection/dues` and `/api/collection/summary` show `agentName = Agent1`, `OWN` Agent1 sees only Agent1's centres/loans, handoff transfers ownership immediately to Agent2, `heldPeriods` tracks both segments across dates. |
| I4 | `GET /api/group/centre-collections` | Scope `ALL` vs `BRANCH` (other branch -> 403 `SCOPE_NOT_ALLOWED`) vs `OWN` (only currently held centres), filter `meetingDay=TODAY` & `q` | Exact centres, counts (`openLoanCount`, `dueLoanCount`, `collectedTodayCount`), and `totalDue` match seed data. |
| I5 | `GET /api/group/centre-collections/{centreId}` | Mixed centre: leader (`ACTIVE` due today), `OVERDUE` with open penalty, waived penalty, `CLOSED` today receipt, foreign centre | Leader sorted first (`leader = true`), due amounts match `GET /api/loans/{id}/dues`, out-of-scope centre -> `404`. |
| I6 | `POST /api/group/centre-collections/{centreId}` | Bulk collection with mixed `CASH` + `UPI` + `emiOnly` across 2 loans in descending `loanId` order | `201`, 2 receipts in `sn_group.loan_receipt` with balanced journal entries, instalments/charges updated, receipts returned in request order, header `collectedToday` / `totalDue` updated. |
| I7 | `POST` Atomic rollback & row error | Row 1 valid, Row 2 exceeds collectible (`AMOUNT_EXCEEDS_DUE`), exceeds `cash.limit_per_agent` (`409 CASH_LIMIT_EXCEEDED`), or loan belongs to another centre (`LOAN_NOT_IN_CENTRE`) | `400` (`409` for `CASH_LIMIT_EXCEEDED`), `ProblemDetail` carries failing `loanId` & `loanNumber`; Row 1 has **0** receipts, **0** journal entries, and **0** `number_sequence` advance. |
| I8 | `POST` Idempotent retry vs mutated retry | Retry exact same `requestId`s -> retry with changed amount | Same retry returns `200` (`replayed = true`, no duplicate receipts); changed amount returns `409 REQUEST_ID_REUSED` + rollback. |
| I9 | `POST` Backdate & `collectedBy` | Without `collection.backdate` / `collection.record_for_other` vs with permissions | Rejected `403` without permission, succeeded `201` with permission and recorded `collectedBy` / `receiptDate`. |

**Frontend unit (Vitest)**
| ID | File | Assertion |
|---|---|---|
| FE-U1 | `frontend/src/shared/i18n/i18n.test.ts` (existing) | Passes `en` / `kn` parity for `centreCollection.json` and `shell.json`. |
| FE-U2 | `frontend/src/features/group/collection/centreCollectionUtils.test.ts` | Validates positive-row extraction, unique `requestId` generation per row, batch total computation, and `CASH` vs non-cash reference checks cleanly without float drift. |

**Playwright (`frontend/e2e/T-53-centre-collection-sheet.spec.ts`)**
| ID | User / Role | Steps | Expected |
|---|---|---|---|
| P1 | Group Collector (`GROUP` workspace, `OWN` scope) | Open `/app/collection/centre-sheet`, verify `Branch` filter hidden, pick centre, click `Fill Today Due`, change one row to `UPI` + ref, click `Submit Collection` | Bulk `POST` receives per-row `requestId`s and positive amounts only; receipt links rendered cleanly; zero console/5xx errors. |
| P2 | Group Branch Manager (`BRANCH` scope, `collection.backdate` + `collection.record_for_other` + `collection.emi_only`) | Open centre with `?centreId=10`, filter by meeting day `TODAY`, enter custom amount, set backdate + reason + collector + EMI only, submit | `POST` payload includes `receiptDate`, `reason`, `collectedBy`, and row `emiOnly=true`; updated balances shown. |
| P3 | Error handling (`CASH_LIMIT_EXCEEDED` / `AMOUNT_EXCEEDS_DUE`) | Submit bulk batch where API returns `400` with `properties.loanId` | Error banner shown and offending row highlighted cleanly; amounts preserved so user can fix and retry. |
| P4 | View-only user & missing permission guard & `BUSINESS` workspace guard | User with `collection.centre_sheet.view` only (no `collection.record`); user without permission visits `/app/collection/centre-sheet` | View-only hides inputs/submit button; missing permission redirects to `/unauthorized`. |
| P5 | Phone viewport (`390x844`) | Open `/app/collection/centre-sheet?centreId=10`, fill and submit using mobile card layout | Mobile card list (`data-testid="centre-sheet-card-list"`) renders cleanly with `>= 44px` tap targets and zero horizontal page overflow. |
| P6 | Kannada (`kn`) locale | Render `/app/collection/centre-sheet` with `sn.lang = kn` | Headings, status chips, and labels render in Kannada cleanly. |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Visually inspect desktop and phone views in English and Kannada against live MySQL container | Clear spacing, accurate totals, clickable receipt links, responsive scrolling. |

---

## 12. Rollback

- **Code:** revert the PR commit(s) on `develop`.
- **DB:**
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'centre-collection';
DELETE rp FROM sn_core.role_permission rp
  JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code = 'collection.centre_sheet.view';
DELETE FROM sn_core.permission WHERE code = 'collection.centre_sheet.view';
DELETE FROM sn_core.flyway_schema_history WHERE version = '38';
```
- **Data impact:** None — posted receipts remain normal `sn_group.loan_receipt` rows with full double-entry journals managed by T-08/T-38.

---

## 13. Docs to update (docs-sync)

- [x] `docs/base/features.md` (`H4` / `B5` -> `T-53`)
- [x] `docs/base/open-questions.md` (`B5` marked resolved by `T-53`)
- [x] `docs/base/api.md` (`/api/group/centre-collections*`)
- [x] `docs/base/screens.md` (`/app/collection/centre-sheet`)
- [x] `docs/tracker.md` (`T-53`)

---

## 14. Assumptions

- `D:\shreenidhi-legacy-ref\` is absent in this workspace, so legacy citations rely on `docs/base/features.md` (`H4`, `H12`) and `docs/base/open-questions.md` (`B5`).
- `T-20`'s existing `/app/collection` `DuesTab.tsx` currently hides the `Held by` dropdown in `GROUP` workspace (`T-20-collection-screen.spec.ts` `P7`). T-53 enables `GroupLoanOwnership` on the backend (`H4` for `/api/collection/*`, Reports, Dashboard, and Period Due List) while keeping `DuesTab.tsx`'s `P7` frontend toggle untouched unless requested separately in review.
- Bulk submission is **atomic per centre submission** (`@Transactional` wrapping `PostingService.postReceipt` in `loanId ASC` order) rather than partial-commit, so `NumberGenerator` never burns gap receipt numbers and agents never face half-posted batches.
- Menu item `phone_bar_allowed` defaults to `0` (matching `centres` V34 and `members` V30), accessible via the `Collection` menu group in `GROUP` workspace and via shortcut buttons on `CollectionPage` / `CentreDetailPage`.

---

## 15. Open questions

1. **Atomic vs partial batch commit:** Should a failure on one member (e.g. `AMOUNT_EXCEEDS_DUE` or `CASH_LIMIT_EXCEEDED`) roll back the whole centre batch so the agent fixes that row and submits cleanly (current design), or commit valid rows and return per-row statuses?
2. **`DuesTab.tsx` `Held by` filter in `GROUP` workspace:** Now that `GroupLoanOwnership` resolves `centre_agent` holders for group loans, should `/app/collection` `Dues` tab also enable the `Held by` filter in `GROUP` workspace (updating T-20 `P7`), or leave T-20 `P7` unchanged?
3. **Mobile bottom bar:** Should `centre-collection` allow pinning (`phone_bar_allowed = 1`) for roles in `GROUP` workspace, or stay `0` (`Collection` / `More` menu + button links)?
4. **`INACTIVE` centres with open loans:** Current design hides `INACTIVE` centres that have zero open loans, while still showing `INACTIVE` centres that have active/overdue/NPA loans needing collection. Should `INACTIVE` centres always require `includeInactive=true`, or always stay collectible when open loans exist?
