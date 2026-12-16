# T-36 — Agent-to-loan assignment

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | B5 (`docs/order-of-work.md`, B. Money) |
| Loan type | Business (group loans get the same link through the centre's agent in T-42) |
| Branch | `feature/T-36-agent-loan-assignment` (from `develop`) |
| PR | #59 (merged 2026-12-16) |
| Depends on | T-07 (MERGED), T-03 (MERGED); decisions Q7, Q8a, Q9a, D-09 (DECIDED). Uses T-24's `UserAccessChangeGuard` and T-08's `LoanOwnership` port, both already on `develop` |
| Approved by / date | Owner, 2026-12-14 |

## 1. Requirement

Every running business loan is collected by one field agent. The branch manager decides who: they give
unassigned loans to an agent, move loans from one agent to another (for good, or as a temporary cover while an
agent is on leave), and take loans back into the unassigned pool. A temporary cover ends by itself on its end date
and the loan returns to its usual agent; the manager can end it sooner. Every change is kept as history.

The record is also what the **OWN** data scope reads: "my loans" for an agent means the loans assigned to them on
that date (architecture 8a). Today `LoanOwnership` always answers "no" (KNOWN_GAPS 21), so an agent with an
OWN-scoped `collection.record` grant cannot post anything. This ticket supplies the real answer, the reusable
own-predicate for loan lists (T-20, T-22, T-26), the guard that stops an agent leaving a branch while holding its
loans (KNOWN_GAPS 18, legacy G-35), and the nightly job that ends covers.

Users: branch managers and admins (screen, desktop); agents only through the OWN scope of other screens.

Not in this ticket: the disbursement screen that picks the first agent (T-35 calls the service method defined
here), the Collection screen (T-20), the centre agent for group loans (T-42), copying legacy rows (T-13).

## 2. Business rules

Dates are business dates in IST (`AppTime.today(clock)`). "Today" below means that date.

1. **One holder at a time.** A loan has at most one *current* assignment row (`ended_at IS NULL`). The database
   enforces it with a unique key on a generated column (rule 20).
2. **Assignable loans.** Only business loans whose `loan_account.status` is `ACTIVE`, `OVERDUE`, `NPA` or
   `WRITTEN_OFF` can be assigned, moved or removed (legacy: any disbursed loan whose schedule is not `CLOSED`).
   `CLOSED` and `FORECLOSED` loans → 400 `LOAN_NOT_ACTIVE`.
3. **Eligible agent.** The receiving user must be active, not the system user, linked to the loan's branch
   (`sn_core.user_branch`) and hold the permission `agent_assignment.hold` through an active role. Otherwise 400
   `AGENT_NOT_ELIGIBLE`. The permission replaces legacy's role-name check (no role names in code, CLAUDE.md rule 5).
4. **Who may change assignments (Q7).** Only holders of `agent_assignment.manage`. Its scope must be `BRANCH` or
   `ALL`; the loan's branch must be inside it, else 403. A `manage` grant with `OWN` scope allows nothing (403
   `SCOPE_NOT_ALLOWED`): agents ask the manager, they never move loans themselves.
5. **Kinds.** `PERMANENT` (no planned end) or `TEMPORARY` (cover with `planned_end_date`, required, today or later,
   else 400 `COVER_END_DATE_INVALID`). `planned_end_date` is null for `PERMANENT`.
6. **Effective dates.** A change made through the API takes effect **today**: the replaced row gets
   `end_date = today − 1` and the new row `start_date = today`. A row ended on (or before) its own start day gets
   `end_date = start_date − 1`, so it never counted (legacy `AllocationSupport.endRow`). The acting user and
   `ended_at` are stamped on the ended row.
7. **Assign from the pool.** Only for loans without a current row; a loan that already has one → 409
   `ALREADY_ASSIGNED` ("use Move"). A `TEMPORARY` assign has `revert_to_agent_user_id = null`: at its end the loan
   returns to the pool.
8. **Move.** Only for loans with a current row; a loan without one → 400 `NOT_ASSIGNED`; moving to the same agent →
   400 `SAME_AGENT`. For a `TEMPORARY` move, `revert_to_agent_user_id` is the replaced row's agent when that row is
   `PERMANENT`, or the replaced row's own `revert_to_agent_user_id` when it is `TEMPORARY` (a cover of a cover still
   returns to the permanent holder). A `PERMANENT` move clears any revert target.
9. **Move all.** Instead of loan ids, the caller may give `fromAgentUserId`: every loan the agent currently holds
   **inside the caller's scope** is moved; loans outside it are left alone (legacy).
10. **Remove (to the pool).** Ends the current row with `end_reason = REMOVED`; no new row. Loans with no current
    row are reported back in `notAssignedLoanIds` and do not fail the call (legacy).
11. **End a cover early (Q9a).** For a loan whose current row is `TEMPORARY`: the row ends with `end_date = today − 1`
    (rule 6), `end_reason = COVER_ENDED`; then the revert step (rule 13) runs with start date today.
12. **All or nothing.** Assign, move and remove validate every loan first and then write all rows in one
    transaction; any failure writes nothing. Batch size 1–500 loans, else 400 `BATCH_SIZE`.
13. **Revert step** (nightly job and rule 11). If `revert_to_agent_user_id` is set and that user is still eligible
    for the loan's branch (rule 3), a `PERMANENT` row starts for them on the revert date with `reason = 'Cover
    ended'`. Otherwise the loan goes to the pool and a warning is logged (user id and loan id only).
14. **Nightly cover end (I2, K3).** Job `agent-cover-end`, 00:15 IST, through `JobRunner.runOnce(name, today)`.
    It picks current `TEMPORARY` rows with `planned_end_date < today` (a missed night catches up), ends each with
    `end_date = planned_end_date`, `end_reason = REVERTED`, `ended_by` = system user, then runs rule 13 with revert
    date `planned_end_date + 1`. Each row is handled in its own transaction (`REQUIRES_NEW`); one failing row is
    logged and retried on the next run, the rest go on. The job returns the number of rows ended.
15. **Closed loans.** The same job ends the current row of every loan whose status is `CLOSED` or `FORECLOSED`, with
    `end_date = loan_account.closed_on` (or `status_changed_at` date when `closed_on` is null), `end_reason =
    LOAN_CLOSED`. (Legacy did this on close; here the job does it so T-36 does not depend on T-11. T-11 may also call
    `AgentAssignmentService.endOnClose` directly.)
16. **"Who holds the loan on date D"** = the row with `start_date ≤ D` and `(end_date IS NULL OR end_date ≥ D)` and
    `(planned_end_date IS NULL OR planned_end_date ≥ D)`. The last clause makes a cover stop counting on its end date
    even before the nightly job runs ("ends by date with no manual step", architecture 8a). Newest `start_date`, then
    highest `id`, wins if rows overlap (they should not).
17. **OWN scope.** `LoanOwnership.holds(BUSINESS, loanId, userId, D)` is true exactly when rule 16 gives `userId`.
    For lists, `BusinessOwnLoans.spec(filter, D)` returns the JPA predicate "an assignment row of `filter.userId()`
    covers D" for `ScopeSpecifications.of(filter, "branchId", …)`, which also keeps the branch condition (T-03
    rule 11). Managers see their branch through `BRANCH` scope (Q8a); agents see only their own loans.
18. **Leaving a branch / deactivation (G-35).** `BusinessAgentAccessGuard implements UserAccessChangeGuard`:
    - `beforeBranchRemoved(userId, branchId)`: violation `AGENT_HOLDS_LOANS` ("Holds N loans in this branch; move them
      first") when the user has any current or future-dated row on a loan of that branch.
    - `beforeDeactivate(userId)`: the same check across all branches.
    Rows where the user is only the `revert_to` target do not block; at revert time rule 13 sends those loans to the
    pool.
19. **Disbursement hook (D-09, E6).** `AgentAssignmentService.assignAtDisbursement(loanId, agentUserId,
    disbursedOn)` (called by T-35 inside its transaction): checks rule 3, refuses a loan that already has a current
    row, and writes a `PERMANENT` row with `start_date = disbursedOn + 1` (legacy: collection starts the next day).
    `suggestAgent(borrowerId, branchId)` returns the agent of the borrower's latest loan (highest `disbursed_on`, then
    `id`) whose current row is held by a still-eligible agent of that branch, else empty. The acting user comes from
    `CurrentUser`.
20. **Database guards.** `open_loan_id` (generated `IF(ended_at IS NULL, loan_id, NULL)`) unique →
    one current row per loan; a concurrent second write fails with a duplicate key → 409 `CONCURRENT_CHANGE`
    ("assigned by someone else just now; refresh"). CHECKs on `kind`, `end_reason`, the planned end date and the
    end/ended_at pairing (section 5).
21. **Audit.** Every assign, move, remove and early end writes one `sn_core.audit_log` row per call (`AuditAction.INSERT`
    for assign; `AuditAction.UPDATE` for move, remove and early end), entity `agent_loan_assignment`, with
    `operation = AGENT_ASSIGNMENT_<ASSIGN|MOVE|REMOVE|END_COVER>`, the loan ids and counts in `after_json` (no names).
    The nightly job writes one `AuditAction.UPDATE` row per run (`operation = AGENT_ASSIGNMENT_COVER_END_JOB`) with counts.
22. **No money.** This ticket never writes money tables. Who collected a receipt stays on `loan_receipt.collected_by`
    (T-08); this table only decides who may collect.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| L1 | Per-loan rows, `PERMANENT`/`TEMPORARY`, `ACTIVE`/`ENDED`, `valid_from`/`valid_to`, `temp_end_date`, `revert_to_agent_user_id`, end reasons MOVED, REMOVED, REVERTED, LOAN_CLOSED | `J/model/AgentCustomerAssignment.java:10-75`, `J/serviceimpl/allocation/AllocationSupport.java:24-32` | Yes (status derived from `ended_at`) |
| L2 | One active row per loan via a generated `active_loan_id` unique key; a duplicate → 409 | `J/model/AgentCustomerAssignment.java:74`, `J/serviceimpl/AgentAssignmentServiceImpl.java:620-627` | Yes |
| L3 | Only active loans: Disbursement/Completed and schedule not CLOSED | `J/serviceimpl/AgentAssignmentServiceImpl.java:160-171` | Yes, via `loan_account.status` |
| L4 | Allowed agent = business user with role `agent` linked to the loan's branch | `J/serviceimpl/allocation/AllocationSupport.java:57-63` | Rule kept; role name → permission |
| L5 | Admin = all branches, Approval Manager = own branches, others 403; manager may read the agent list | `J/serviceimpl/AgentAssignmentServiceImpl.java:99-115` | Yes, as scope on two permissions |
| L6 | Branch filter only narrows; outside scope → 403 | `J/serviceimpl/AgentAssignmentServiceImpl.java:118-131` | Yes (`ScopeFilter.narrowToBranch`) |
| L7 | Temporary needs an end date of today or later | `J/serviceimpl/AgentAssignmentServiceImpl.java:190-194` | Yes |
| L8 | Assign only from the pool; already assigned → 409 "use Move"; temporary from pool reverts to the pool | `J/serviceimpl/AgentAssignmentServiceImpl.java:411-422` | Yes |
| L9 | Move: validate all first, then write; old row ends today−1, new row from today; temp move reverts to the permanent owner even over a temp row; same agent → 400 | `J/serviceimpl/AgentAssignmentServiceImpl.java:453-488` | Yes |
| L10 | Move all of an agent's loans, only those in the caller's branches | `J/serviceimpl/AgentAssignmentServiceImpl.java:443-460` | Yes |
| L11 | Remove ends the row (REMOVED); loans without agent reported as failed ids | `J/serviceimpl/AgentAssignmentServiceImpl.java:506-529` | Yes |
| L12 | Row replaced on its first day gets `valid_to = valid_from − 1` | `J/serviceimpl/allocation/AllocationSupport.java:86-96` | Yes |
| L13 | Disbursement allocates a PERMANENT row from disbursement date + 1; already allocated → error | `J/serviceimpl/AgentAssignmentServiceImpl.java:543-560` | Yes (T-35 calls it) |
| L14 | Nightly 00:15 IST, IST date, catch-up on missed nights; temp rows with `temp_end_date < today` | `J/Scheduler/TemporaryAllocationReversionScheduler.java:28-37`, `J/repository/AgentCustomerAssignmentRepository.java:25-31` | Yes |
| L15 | Revert per row in its own transaction; ends with `valid_to = temp_end_date`, by SYSTEM; new PERMANENT from end + 1 if revert agent still allowed, else pool with a warning | `J/serviceimpl/allocation/AllocationRevertWorker.java:44-90` | Yes |
| L16 | Closing a loan ends the row with LOAN_CLOSED on the close date | `J/serviceimpl/AgentAssignmentServiceImpl.java:577-586` | Yes, by the job and an optional call |
| L17 | "Agent on date" = `valid_from ≤ d ≤ valid_to` (or open), newest first | `J/repository/AgentCustomerAssignmentRepository.java:37-47`, `J/serviceimpl/AgentAssignmentServiceImpl.java:589-596` | Yes, plus the planned end (D3) |
| L18 | Agent scope on collection = loans whose allocation today is theirs | `J/serviceimpl/collection/LoanAccessGuard.java:35,104-110` | Yes, via `LoanOwnership` and `BusinessOwnLoans` |
| L19 | History newest first with who assigned, who ended, why | `J/serviceimpl/AgentAssignmentServiceImpl.java:314-343` | Yes |
| L20 | Agent list with total and temporary counts; eligible agents for a loan or branch | `J/serviceimpl/AgentAssignmentServiceImpl.java:200-235,345-389` | Yes |
| L21 | An agent still holding loans of a branch cannot be unlinked from it (G-35) | `J/serviceimpl/branch/BusinessBranchServiceImpl.java:273-283` | Yes, via the T-24 hook; also on deactivation |
| L22 | Search by customer name, phone, Aadhaar, loan id or agent name | `J/serviceimpl/AgentAssignmentServiceImpl.java:274-281` | Partly (D7) |
| L23 | Screen: agent list with counts, an agent's portfolio, add from pool, move selected / all, remove, history | `fe-main/src/pages/AgentAllocation.jsx:640-840` | Yes |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Agent found by role name `agent` | Permission `agent_assignment.hold` | CLAUDE.md rule 5; T-24 rule 19 |
| D2 | Two hard-coded roles decide access | `agent_assignment.view` / `.manage` with BRANCH/ALL scope; OWN on manage allows nothing | Rule 5; Q7 (manager moves, agents request) |
| D3 | Expired cover counts until the 00:15 job runs | The "holds on date" rule also checks `planned_end_date` | Architecture 8a: ends by date with no manual step |
| D4 | No way to end a cover early except moving the loan | `POST …/end-cover` with revert | Q9a (manager can end it earlier) |
| D5 | `status` column ACTIVE/ENDED, plus copies of agent name, customer name, phone, loan amount | Status derived from `ended_at`; no copied names or amounts (read from users / loan / borrower port) | One source for each fact; no personal data copied |
| D6 | Unlink guard on branch removal only | Also on user deactivation | A deactivated agent would keep loans no one can collect |
| D7 | Search also by Aadhaar and phone | Search by loan number and borrower name only (via `BorrowerNamePort`); phone/Aadhaar search comes with T-33's customer table | Customer table does not exist yet (T-33) |
| D8 | Loan close ends the row inside the close service | Nightly job sweeps closed/foreclosed loans; T-11 may call `endOnClose` | Keeps T-36 independent of T-11 |
| D9 | Remove of a non-active loan → 400 per legacy `requireActiveLoan` | Same, plus a batch limit of 500 | Bounded transactions |
| D10 | Any-time `System.out`/log text with names | Logs carry ids only | PII masking (T-00) |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_business.agent_loan_assignment` | New | `id` PK · `loan_id` FK→loan_account · `agent_user_id` (sn_core.users, no cross-schema FK) · `kind` (PERMANENT, TEMPORARY) · `start_date` DATE · `end_date` DATE ∅ (last day counted) · `planned_end_date` DATE ∅ (TEMPORARY only) · `revert_to_agent_user_id` ∅ · `reason` VARCHAR(200) ∅ · `ended_at` DATETIME(3) ∅ · `ended_by` ∅ · `end_reason` ∅ (MOVED, REMOVED, REVERTED, COVER_ENDED, LOAN_CLOSED, MIGRATED) · `open_loan_id` generated, U · `migrated_from` ∅ · who-did-it (`created_by` = assigned by) |
| `sn_core.permission`, `role_permission`, `menu_item` | Seed rows | 3 permissions, ADMIN grants, 1 menu item |

The `docs/base/database.md` row is updated to these columns at docs-sync (it lists `assigned_by`, which is
`created_by` here).

```sql
-- backend/src/main/resources/db/migration/V16__T-36_agent_loan_assignment.sql
-- T-36: agent-to-loan assignment (features I1, I2, K3), its permissions and menu item.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

CREATE TABLE sn_business.agent_loan_assignment (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id                 BIGINT       NOT NULL,
    agent_user_id           BIGINT       NOT NULL,              -- sn_core.users (no cross-schema FK)
    kind                    VARCHAR(20)  NOT NULL,              -- PERMANENT, TEMPORARY
    start_date              DATE         NOT NULL,
    end_date                DATE         NULL,                  -- last day counted; start_date - 1 = never counted
    planned_end_date        DATE         NULL,                  -- TEMPORARY only
    revert_to_agent_user_id BIGINT       NULL,                  -- TEMPORARY only; NULL = back to the pool
    reason                  VARCHAR(200) NULL,
    ended_at                DATETIME(3)  NULL,
    ended_by                BIGINT       NULL,
    end_reason              VARCHAR(20)  NULL,
    open_loan_id            BIGINT AS (IF(ended_at IS NULL, loan_id, NULL)) STORED,
    migrated_from           VARCHAR(50)  NULL,                  -- legacy agent_customer_assignments.id (T-13)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_loan_assignment_open (open_loan_id),
    KEY ix_agent_loan_assignment_loan (loan_id, start_date),
    KEY ix_agent_loan_assignment_agent (agent_user_id, start_date, end_date),
    KEY ix_agent_loan_assignment_cover (kind, ended_at, planned_end_date),
    CONSTRAINT fk_agent_loan_assignment_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT ck_agent_loan_assignment_kind CHECK (kind IN ('PERMANENT','TEMPORARY')),
    CONSTRAINT ck_agent_loan_assignment_planned CHECK (
        (kind = 'PERMANENT' AND planned_end_date IS NULL AND revert_to_agent_user_id IS NULL)
     OR (kind = 'TEMPORARY' AND planned_end_date IS NOT NULL AND planned_end_date >= start_date)),
    CONSTRAINT ck_agent_loan_assignment_ended CHECK (
        (ended_at IS NULL AND ended_by IS NULL AND end_reason IS NULL)
     OR (ended_at IS NOT NULL AND ended_by IS NOT NULL AND end_reason IS NOT NULL AND end_date IS NOT NULL)),
    CONSTRAINT ck_agent_loan_assignment_end_date CHECK (
        end_date IS NULL OR end_date >= DATE_SUB(start_date, INTERVAL 1 DAY)),
    CONSTRAINT ck_agent_loan_assignment_end_reason CHECK (
        end_reason IS NULL OR end_reason IN ('MOVED','REMOVED','REVERTED','COVER_ENDED','LOAN_CLOSED','MIGRATED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('agent_assignment.view', 'SCREEN', NULL, 'Agent allocation: view agents, loans and history', 'BUSINESS', 420, 1, @now, 1),
 ('agent_assignment.hold', 'API',    NULL, 'Agent allocation: can hold loans (field agent)',    'BUSINESS', 423, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'agent_assignment.manage', 'BUTTON', p.id, 'Agent allocation: assign, move, remove, end cover', 'BUSINESS', 421, 1, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'agent_assignment.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('agent_assignment.view', 'agent_assignment.manage')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'agent-allocation', 'ITEM', g.id, 'menu.agent-allocation', 'Agent allocation', '/app/business/agent-allocation',
       'people', p.id, 'BUSINESS', 405, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'agent_assignment.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'agent-allocation');
```

Action seeds: `agent_assignment.view` (SCREEN, scope applies), `agent_assignment.manage` (BUTTON, child of view,
scope applies), `agent_assignment.hold` (API, no scope). ADMIN gets view and manage with `ALL`; ADMIN does **not**
get `hold` (an admin is not a field agent). Branch-manager and agent roles are created on the Roles screen (T-24):
managers get view + manage at `BRANCH`, agents get `hold` (plus `collection.*` at `OWN`).

Grants: `AppGrantsFlywayCallback` adds `agent_loan_assignment` to the `sn_business` read-write set (rows are ended
by `UPDATE`; it is not a money table). The callback is fail-closed on an unknown table, so this is required.

Data from legacy (T-13, not built here): `agent_customer_assignments` → `agent_loan_assignment`:
`id` → `migrated_from`; `loan_application_id` → `loan_id` via `loan_account.migrated_from`; `agent_user_id`,
`revert_to_agent_user_id` → `users.id` via the T-13 user map; `allocation_type` → `kind`; `valid_from` →
`start_date`; `valid_to` → `end_date`; `temp_end_date` → `planned_end_date`; `assigned_by`/`assigned_at` →
`created_by`/`created_at`; `ended_by`/`ended_at`/`end_reason` as is (legacy `MIGRATED` kept); `status = ACTIVE` →
`ended_at` null. `agent_name`, `customer_name`, `customer_phone`, `loan_amount` are dropped. Check: per loan, the
agent on the cut-over date matches legacy `findCoveringDate`; count of current rows per agent matches.

## 6. Domain / DTOs

Package root `com.shreenidhi.microfin.business.agents` (module `business`; uses `common`, `core`, `ledger`).

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `AgentAssignmentPermissions` | `business.agents` | New | `VIEW`, `MANAGE`, `HOLD` with `@PermissionDef` matching the seed |
| `AgentLoanAssignment` (entity) | `business.agents.domain` | New | columns of section 5 (`open_loan_id` read-only, `insertable/updatable = false`); extends `AuditedEntity` |
| `AssignmentKind` | `business.agents.domain` | New | `PERMANENT`, `TEMPORARY` |
| `AssignmentEndReason` | `business.agents.domain` | New | `MOVED`, `REMOVED`, `REVERTED`, `COVER_ENDED`, `LOAN_CLOSED`, `MIGRATED` |
| `AgentLoanAssignmentRepository` | `business.agents.domain` | New | `findOpenByLoanId`, `findOpenByLoanIdIn`, `findOpenByAgent`, `findCovering(loanId, date)`, `existsCovering(loanId, userId, date)`, `findDueCovers(today)`, `findOpenOnClosedLoans()`, `countHeldInBranch(userId, branchId, today)`, `countHeld(userId, today)`, `findByLoanIdOrderByStartDateDescIdDesc` |
| `AgentAssignmentService` | `business.agents` | New | `assign`, `move`, `remove`, `endCover`, `assignAtDisbursement`, `suggestAgent`, `endOnClose`, `agentOn(loanId, date)` |
| `AgentEligibility` | `business.agents` | New | `isEligible(userId, branchId)`, `eligibleAgents(branchId)` over `StaffReadService` |
| `CoverEndJob` + `CoverEndWorker` | `business.agents` | New | job (rule 14–15), worker `REQUIRES_NEW` per row |
| `BusinessLoanOwnership` | `business.agents` | New | `implements LoanTypeOwnership` for `LoanType.BUSINESS` (rule 17) |
| `BusinessOwnLoans` | `business.agents` | New | `static Specification<BusinessLoanAccount> spec(ScopeFilter f, LocalDate d)` (EXISTS subquery) |
| `BusinessAgentAccessGuard` | `business.agents` | New | `implements UserAccessChangeGuard` (rule 18) |
| `LoanTypeOwnership` | `ledger.posting` | New | `LoanType loanType(); boolean holds(Long loanId, Long userId, LocalDate on)` |
| `NoLoanOwnership` → `CompositeLoanOwnership` | `ledger.posting` | Changed | the single `LoanOwnership` bean: delegates to the `LoanTypeOwnership` bean of that loan type; none → `false`. Lets T-42 add the group one without a bean clash |
| `StaffReadService` | `core.identity` | Changed | add `holdsPermissionInBranch(userId, code, branchId)` and `activeHoldersInBranch(code, branchId)` → `List<StaffRef(id, displayName)>` (active user, active role, user linked to branch, not system user) |
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | `agent_loan_assignment` in the `sn_business` read-write set |
| Requests | `business.agents.api` | New | `AssignRequest(List<Long> loanIds, Long agentUserId, AssignmentKind kind, LocalDate plannedEndDate, String reason)`; `MoveRequest(List<Long> loanIds, Long fromAgentUserId, Long toAgentUserId, AssignmentKind kind, LocalDate plannedEndDate, String reason)` (exactly one of `loanIds` / `fromAgentUserId`); `RemoveRequest(List<Long> loanIds, String reason)`; `EndCoverRequest(String reason)`. `reason` ≤ 200 chars, optional |
| Views | `business.agents.api` | New | `AgentSummary(userId, name, branchNames, heldCount, temporaryCount)`; `AssignmentLoanRow(loanId, loanNumber, borrowerName, branchId, branchName, status, instalmentAmount, cachedOutstanding, agentUserId, agentName, kind, startDate, plannedEndDate, revertToAgentUserId, revertToAgentName)`; `AssignmentHistoryRow(id, agentUserId, agentName, kind, startDate, endDate, plannedEndDate, revertToAgentName, reason, assignedByName, assignedAt, endedByName, endedAt, endReason)`; `BatchResult(processed, notAssignedLoanIds)`; `EligibleAgent(userId, name, heldCount)` |

Field names avoid the forbidden request names of T-03 rule 12 (`agentUserId`, `fromAgentUserId`, `toAgentUserId`
are filters/targets, not the acting user). Amounts in rows are `BigDecimal`.

## 7. Endpoints

Base path `/api/business/agent-assignments`. Errors use the T-00 error body.

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/agents?branchId=` | `agent_assignment.view` | branch filter narrows | `List<AgentSummary>`: agents holding `hold` in the scoped branches, counts over current rows in scope | 403 |
| GET | `/loans?branchId=&agentUserId=&filter=ALL\|ASSIGNED\|UNASSIGNED\|TEMPORARY&q=&page=&size=` | `agent_assignment.view` | `agentUserId` or `UNASSIGNED` filter only narrows; `q` = loan number or borrower name; size ≤ 200, sorted by loan number | `Page<AssignmentLoanRow>` of assignable loans (rule 2) in scope; OWN → only own loans | 400 bad filter, 403 |
| GET | `/loans/{loanId}/history` | `agent_assignment.view` | — | `List<AssignmentHistoryRow>` newest first | 404 unknown, 403 out of scope |
| GET | `/eligible-agents?loanId=` or `?branchId=` | `agent_assignment.manage` | exactly one | `List<EligibleAgent>` | 400, 403, 404 |
| POST | `/assign` | `agent_assignment.manage` | `AssignRequest` | `BatchResult` | 400 `LOAN_NOT_ACTIVE` / `AGENT_NOT_ELIGIBLE` / `COVER_END_DATE_INVALID` / `BATCH_SIZE`, 403, 404, 409 `ALREADY_ASSIGNED` / `CONCURRENT_CHANGE` |
| POST | `/move` | `agent_assignment.manage` | `MoveRequest` | `BatchResult` | 400 `NOT_ASSIGNED` / `SAME_AGENT` / others as assign, 403, 404, 409 |
| POST | `/remove` | `agent_assignment.manage` | `RemoveRequest` | `BatchResult` (with `notAssignedLoanIds`) | 400 `LOAN_NOT_ACTIVE` / `BATCH_SIZE`, 403, 404 |
| POST | `/loans/{loanId}/end-cover` | `agent_assignment.manage` | `EndCoverRequest` | `AssignmentLoanRow` after the change | 400 `NOT_A_COVER`, 403, 404, 409 |

Required request fields (`agentUserId`, `toAgentUserId`, `kind`) are checked in the service, not with bean validation, so a caller without the action gets 403 before any 400 (`EndpointSecurityTest`).

Acting user comes from the security context (`CurrentUser`), never from the payload. Scope comes from
`DataScopes.filter("agent_assignment.view" | "agent_assignment.manage")`; out-of-scope single records → 403
(T-03 rule 11). The permissions are `BUSINESS`, so a user signed in to the group workspace does not hold them.

## 8. Service logic

**assign(req)** — `@Transactional`
1. `f = DataScopes.filter(MANAGE)`; OWN → 403 `SCOPE_NOT_ALLOWED`. Validate batch size, kind and planned date
   (rule 5).
2. Load the loans `FOR UPDATE` (`BusinessLoanAccountRepository`, ordered by id to avoid deadlocks); missing → 404;
   each: `f.assertBranch(loan.branchId)`, status check (rule 2), no open row (else 409), agent eligible for that
   branch (rule 3).
3. Insert one row per loan: `kind`, `start_date = today`, `planned_end_date`, `revert_to = null`, `reason`.
   `saveAllAndFlush`; `DataIntegrityViolationException` on `uk_agent_loan_assignment_open` → 409
   `CONCURRENT_CHANGE`.
4. Audit row (rule 21). Return `BatchResult(n, [])`.

**move(req)** — `@Transactional`
1. Scope as assign. Exactly one of `loanIds` / `fromAgentUserId`. With `fromAgentUserId`, the loan ids are the open
   rows of that agent whose loan branch is in scope (rule 9); empty → `BatchResult(0, [])`.
2. Lock loans as in assign; per loan: scope, status, open row exists (`NOT_ASSIGNED`), target ≠ current
   (`SAME_AGENT`), target eligible.
3. Per loan: end the open row (rule 6, `MOVED`, `ended_by = actor`, `ended_at = now`), **flush**, then insert the new
   row with revert target per rule 8. Flush order matters because of the unique key.
4. Audit; return.

**remove(req)** — `@Transactional`: scope; lock; per loan: scope and status; open row → end with `REMOVED`, else add
to `notAssignedLoanIds`. Audit; return.

**endCover(loanId, req)** — `@Transactional`: scope; lock loan; open row must be `TEMPORARY` (else 400
`NOT_A_COVER`); end it (rule 6, `COVER_ENDED`); flush; revert step (rule 13) with start date today. Audit; return
the row.

**Revert step** (shared by `endCover` and `CoverEndWorker`): if `revert_to` is set and
`AgentEligibility.isEligible(revertTo, loan.branchId)` → insert `PERMANENT` row from the revert date with
`reason = 'Cover ended'`; else log `WARN agent-cover-end loan={} revertTo={} sent to pool`.

**CoverEndJob** — `@Scheduled(cron = "0 15 0 * * *", zone = "Asia/Kolkata")`, `jobRunner.runOnce("agent-cover-end", today, body)`. Body:
1. `ids = repo.findDueCovers(today)` (open, `TEMPORARY`, `planned_end_date < today`).
2. For each: `worker.revertOne(id, today)` (`REQUIRES_NEW`; re-reads and re-checks the row; ends with `end_date =
   planned_end_date`, `REVERTED`, by system user; revert step from `planned_end_date + 1`). Catch and log
   (ids only) per row.
3. `repo.findOpenOnClosedLoans()` → `worker.endClosed(id)` per row (`LOAN_CLOSED`, rule 15).
4. Audit row with counts; return the total ended.

**BusinessLoanOwnership.holds(loanId, userId, on)** = `repo.existsCovering(loanId, userId, on)` with rule 16.

**BusinessOwnLoans.spec(f, d)**: `EXISTS (SELECT 1 FROM AgentLoanAssignment a WHERE a.loanId = root.id AND
a.agentUserId = :f.userId AND a.startDate <= :d AND (a.endDate IS NULL OR a.endDate >= :d) AND
(a.plannedEndDate IS NULL OR a.plannedEndDate >= :d))`. `/loans` uses it with `ScopeSpecifications.of(f,
"branchId", x -> BusinessOwnLoans.spec(x, today))`.

**assignAtDisbursement / suggestAgent / endOnClose** as rules 15 and 19 (`@Transactional(propagation = MANDATORY)` for
`assignAtDisbursement`, so it joins T-35's transaction).

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/business/agentAllocation/AgentAllocationPage.tsx` (+ `agentAllocationApi.ts`, `AssignDialog.tsx`, `HistoryDialog.tsx`) |
| Route + required action | `/app/business/agent-allocation`, `agent_assignment.view` (add to `app/appRoutes.ts`, `fallbackLanding: true`, and `app/routes.tsx`) |
| Menu entry | `agent-allocation` under the `collection` group, icon `people`, BUSINESS only (seeded above); i18n key `menu.agent-allocation` in `shared/i18n/en/shell.json` |
| Replaces legacy screens | `fe-main/src/pages/AgentAllocation.jsx` |

Layout (desktop first; usable on a tablet):
- **Top bar**: branch picker (T-25 filter bar if merged, else a plain select of the user's branches), search box.
- **Left: agents** — name, branches, held count, temporary count chip; first entry "Unassigned (n)". Clicking one loads
  the right side.
- **Right: loans** of the chosen agent or of the pool — table: loan number, borrower, branch, instalment, outstanding
  (`cachedOutstanding`, Indian grouping), type chip (Permanent / Temporary until DD-MM-YYYY → reverts to X), from date,
  actions (History). Row checkboxes.
- **Buttons** (shown only with `agent_assignment.manage`): pool view → "Assign to agent"; agent view → "Move selected",
  "Move all", "Remove to pool"; on a temporary row → "End cover". Each opens a dialog: agent picker (from
  `/eligible-agents`), Permanent / Temporary radio, end date (DD-MM-YYYY, today or later, required for Temporary),
  reason; confirm shows the count. Remove asks for confirmation.
- **History dialog**: the rows of `/history`, newest first.
- Errors from the API are shown with the shared message pop-up; a 409 asks the user to refresh.

## 10. Edge cases

- Move to an agent who holds the loan as `revert_to` of a running cover: allowed; the new row is `PERMANENT` from today,
  the cover is ended `MOVED`.
- Cover of a cover: revert target stays the original permanent holder (rule 8).
- Cover whose revert agent left the branch or lost `hold` → pool at revert (rule 13).
- Cover with `planned_end_date = today`: counts today; ends tonight → revert row from tomorrow.
- Assign then move the same day: first row ends `start_date − 1` (never counted); history still shows it.
- Disbursement row starts tomorrow (rule 19): a move today ends it at `start − 1` and the new row starts today.
- Two managers move the same loan at once: the loan row lock serialises them; the second sees the new open row and
  either succeeds against it or fails `SAME_AGENT`; a bypass of the lock hits the unique key → 409.
- Job runs twice in a day (two replicas): `JobRunner` lock skips the second.
- Job missed several nights: `planned_end_date < today` still picks the rows; dates use `planned_end_date`, not today.
- Loan closed while covered: rule 15 ends the cover `LOAN_CLOSED`; no revert row.
- Agent deactivated through T-24 with loans → 400 with `AGENT_HOLDS_LOANS` (rule 18); move them first.
- `fromAgentUserId` of an agent with no loans in scope → `processed = 0`, not an error.
- An OWN-scoped `view` user (an agent) calling `/loans` sees only their loans; `/agents` returns only themselves.
- `collection.record` at OWN on a loan assigned from tomorrow (new disbursement) → not allowed today (expected).

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `AgentAssignmentService.move` | permanent holder A; temp move to B until D → A's row ends today−1 MOVED; B row TEMPORARY, revert_to A |
| U2 | `move` | B covering for A; temp move to C → C's revert_to is A (rule 8) |
| U3 | `move` | permanent move over a cover → new row PERMANENT, revert_to null |
| U4 | end-row rule | row started today, ended today → end_date = start − 1 |
| U5 | `assign` | TEMPORARY with planned date yesterday → `COVER_END_DATE_INVALID`; null → same |
| U6 | `assign` | ineligible agent (not linked / no `hold` / inactive / system user) → `AGENT_NOT_ELIGIBLE` |
| U7 | `assign` | `manage` with OWN scope → 403 `SCOPE_NOT_ALLOWED` |
| U8 | `CoverEndWorker.revertOne` | due cover, revert agent eligible → ended at planned_end, REVERTED, by system; new PERMANENT from planned_end+1 |
| U9 | `revertOne` | revert agent no longer eligible → ended, no new row |
| U10 | `revertOne` | row already ended / not yet due → no change |
| U11 | `BusinessLoanOwnership.holds` | cover past planned end, job not run → false for cover agent |
| U12 | `CompositeLoanOwnership` | no provider for GROUP → false; BUSINESS delegates |
| U13 | `BusinessAgentAccessGuard` | user holding 2 loans in branch 1 → one violation on branch 1 removal, none on branch 2 |
| U14 | `suggestAgent` | borrower with two loans → agent of the latest; that agent ineligible → empty |
| U15 | `AgentAssignmentPermissions` | catalogue test: constants equal the Flyway rows (existing T-03 test covers it) |

**Backend integration (Testcontainers)**: loans inserted by SQL fixture (synthetic data); users and roles via
existing test helpers.

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway migrate | — | V16 applies; `ddl-auto=validate` passes; `sn_app` can SELECT/INSERT/UPDATE the table |
| I2 | DB unique key | insert two open rows for one loan directly | duplicate key error |
| I3 | DB CHECKs | PERMANENT with planned date; TEMPORARY without; ended_at without end_reason; end_date < start−1 | each rejected |
| I4 | `POST /assign` 2 pool loans to agent A | manager, manage BRANCH | 200, 2 open rows from today |
| I5 | `POST /assign` a loan already assigned | manager | 409 `ALREADY_ASSIGNED`, nothing written (other loans in the batch too) |
| I6 | `POST /assign` loan in another branch | manager BRANCH {1} | 403, nothing written |
| I7 | `POST /move` with `fromAgentUserId` | manager BRANCH {1}; agent holds loans in branches 1 and 2 | only branch-1 loans moved |
| I8 | `POST /move` temp then `POST /loans/{id}/end-cover` | manager | cover ended COVER_ENDED; permanent row for the original agent from today |
| I9 | `POST /remove` mix of assigned and pool loans | manager | 200, `notAssignedLoanIds` lists the pool loan |
| I10 | `POST /assign` closed loan | manager | 400 `LOAN_NOT_ACTIVE` |
| I11 | `GET /loans?filter=UNASSIGNED` | manager BRANCH | only open-row-less assignable loans of own branches |
| I12 | `GET /loans` | agent with `view` OWN | only loans assigned to them today |
| I13 | `GET /loans/{id}/history` | manager | rows newest first with names; out-of-branch loan → 403 |
| I14 | `CoverEndJob` run with fixed clock | — | due covers reverted; closed-loan rows ended LOAN_CLOSED; `job_run_log` SUCCESS; second run same day skipped |
| I15 | `POST /api/loans/{id}/receipts` (T-08) on an assigned loan | agent with `collection.record` OWN | 201 (was 404 before T-36); on a loan of another agent → 404 as T-08 defines |
| I16 | T-24 user update that drops branch 1 / deactivate | admin; user holds loans there | 400 with `AGENT_HOLDS_LOANS`; after move → 200 |
| I17 | 403 per endpoint | user without `agent_assignment.view` / `.manage` | 403 on each of the 8 endpoints |
| I18 | concurrent move of one loan (two threads) | two managers | one 200, the other 409 or `SAME_AGENT`; exactly one open row |
| I19 | Acting user | request with extra `createdBy` JSON field | ignored; `created_by` = token user |

**Playwright (`frontend/e2e/T-36-agent-allocation.spec.ts`)** — API mocked with `page.route`, as T-08.

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | manager (view + manage) | open menu → Agent allocation | agent list with counts and "Unassigned (n)" |
| P2 | manager | Unassigned → tick 2 loans → Assign to agent → pick agent, Permanent → confirm | POST `/assign` body has both ids; success message; list refreshes |
| P3 | manager | agent → tick 1 → Move selected → Temporary, end date DD-MM-YYYY → confirm | POST `/move` with `kind=TEMPORARY`, ISO date; row shows "Temporary until …" chip |
| P4 | manager | Temporary without end date | confirm disabled, field error shown |
| P5 | manager | temporary row → End cover → confirm | POST `/end-cover`; row back to the original agent |
| P6 | manager | Remove to pool → confirm | POST `/remove`; rows gone from agent list |
| P7 | manager | History on a row | dialog lists rows newest first |
| P8 | viewer (view only) | open screen | no Assign/Move/Remove/End cover buttons |
| P9 | manager | API returns 409 | message asks to refresh |
| P10 | user without `agent_assignment.view` | go to `/app/business/agent-allocation` | unauthorized page; no menu entry |

**Manual** (only what can't be automated)

| ID | Steps | Expected |
|---|---|---|
| M1 | On a tablet width (768 px) open the screen | agent list and loan table usable, dialogs fit |

## 12. Rollback

Code: revert the PR (the `CompositeLoanOwnership` falls back to "no provider → false", same as today's
`NoLoanOwnership`). DB (Flyway has no undo; run by hand only if the release is withdrawn):

```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'agent-allocation';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('agent_assignment.manage', 'agent_assignment.view', 'agent_assignment.hold');
DELETE FROM sn_core.permission WHERE code = 'agent_assignment.manage';
DELETE FROM sn_core.permission WHERE code IN ('agent_assignment.view', 'agent_assignment.hold');
DROP TABLE sn_business.agent_loan_assignment;
DELETE FROM sn_core.flyway_schema_history WHERE version = '16';
```

Data impact: assignment history is lost; OWN-scoped agents can no longer post receipts.

## 13. Docs to update (docs-sync)
- [x] `docs/base/database.md` (`agent_loan_assignment` columns; grants line adds the table)
- [x] `docs/base/api.md` (8 endpoints)  - [x] `docs/base/screens.md` (Agent allocation)
- [x] `docs/architecture.md` (8a: design no longer pending, Q7–Q9 answers, `LoanTypeOwnership` / `BusinessOwnLoans`;
  job list: `agent-cover-end` 00:15 IST)
- [x] `docs/KNOWN_GAPS.md` (close 18 and 21; add D7 phone/Aadhaar search → T-33)
- [x] `docs/base/features.md` (I1, I2, K3 built)

## 14. Assumptions

1. **Flyway V16.** `develop` has V1–V14 (T-08 took V14); T-10's approved spec holds V15, and T-25 must renumber its
   V11 at build time. If those land differently, the builder takes the next free number at build time.
2. **"Agents request" (Q7) is off-system** in this ticket: an agent asks the manager, who moves the loan. No request
   table or screen.
3. **Agent = holder of `agent_assignment.hold`** linked to the loan's branch (D1). Admins do not get it.
4. `WRITTEN_OFF` loans stay assignable (recovery visits); `CLOSED` and `FORECLOSED` do not.
5. Changes take effect today (as legacy); there is no future-dated move from the screen.
6. Changing `NoLoanOwnership` into `CompositeLoanOwnership` + `LoanTypeOwnership` in `ledger.posting` is in scope:
   it is the T-08 port this ticket is meant to fill, and it keeps T-42 from clashing.
7. The screen sits under the existing **Collection** menu group, BUSINESS only.
8. Borrower names come from T-08's `BorrowerNamePort` (blank until T-33 provides the business customer table).
9. The `/loans` list reads `loan_account.cached_outstanding` for the outstanding column, as lists may (database.md
   "only to sort and filter lists").

## 15. Open questions

All answered by the owner on 2026-12-14; each took the suggestion, so the rules above stand.

1. **Agent move request in the app (Q7 "agents request")?** → **Off-system for now.** The agent asks the manager,
   who moves the loan. No request table or screen in T-36 (assumption 2).
2. **Written-off loans stay with an agent?** → **Yes.** `WRITTEN_OFF` stays assignable for recovery visits;
   `CLOSED` and `FORECLOSED` do not (rule 2, assumption 4).
3. **Disbursed loan held from the next day (legacy L13)?** → **Yes, as legacy.** `assignAtDisbursement` starts the
   row on `disbursedOn + 1` (rule 19).
4. **Future-dated moves?** → **No, today only.** Every change takes effect today; leave is handled with a temporary
   cover (rule 6, assumption 5).
