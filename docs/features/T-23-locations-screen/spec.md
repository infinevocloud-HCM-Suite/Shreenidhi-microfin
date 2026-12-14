# T-23 — Locations screen: states, regions, branches

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A10) — `docs/order-of-work.md` |
| Loan type | Both (masters in `sn_core`) |
| Branch | `feature/T-23-locations-screen` (from `develop`) |
| PR | [#47](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/47) (merged 2026-12-14) |
| Depends on | T-07 (spec APPROVED and on `main`; code not yet built — Assumption 1). Uses the approved specs of T-03 (catalogue, `@PreAuthorize`), T-24 (`GET /api/users?branchId=`), T-04 (`SessionRevoker`), T-06 (`menu_item`). No decision needed (B3 "keep the BOTH flag" is the suggestion in `open-questions.md`) |
| Approved by / date | Owner, 2026-12-04 (approved before T-07, T-03, T-24, T-04 and T-06 are built; build waits for them) |

## 1. Requirement

Admins need to keep the list of **states, regions and branches** that every loan, customer, user and report
hangs off. Today (legacy) this is spread over four screens: State, Region and Branch pages in the group menu, plus a
separate "Business Branches" page. Those pages:

- have **no permission check** on the backend at all for states, regions and group branches;
- make up the codes from the database id (`S01`, `R001`, `B001`);
- create group branches as `GROUP` and business branches as `BUSINESS`/`BOTH`, with different rules on each page;
- can never retire anything.

This ticket gives one **Locations** screen with three tabs (States, Regions, Branches). Admins can add, edit,
view, search, deactivate and reactivate each kind. A branch carries its **branch type** (Business, Group, Both),
its **code** (used in readable numbers, T-07 rule 9), address, phone and an optional **receipt prefix**. It also
gives one read-only **options** endpoint that other screens use for state/region/branch pickers.

Users: administrators (edit); anyone granted `location.view` (read the screen) or `location.read` (pickers on other
screens). Every staff member is affected indirectly: their branch list (T-03 rule 8) drops a deactivated branch.

Not in this ticket:
- linking users to branches (T-24 user form; the branch view only **lists** the users, through T-24's endpoint);
- branch transfer of loans or customers (open question B2);
- the number generator (T-07);
- holidays per state (T-32);
- copying legacy rows (T-46).

## 2. Business rules

**Permission codes (seeded in V10, section 5)**

1. `location.view` (SCREEN, parent none, `scope_applies = 0`): open the Locations screen and read the lists.
   `location.edit` (BUTTON, child of `location.view`, `scope_applies = 0`): add, edit, deactivate and reactivate
   states, regions and branches. `location.read` (API, parent none, `scope_applies = 0`): read the active
   locations for pickers on other screens (rule 22). All `loan_type = BOTH`. `ADMIN` gets all three with scope `ALL`
   (T-03 rule 14).

**Codes and names (all three kinds)**

2. **Code**: required, trimmed and upper-cased, `^[A-Z][A-Z0-9]{1,9}$` (2–10 characters, no `/` or `-`, because a
   branch code is the first part of `B001/25-26/00042`). Unique per table (`uk_state_code`, `uk_region_code`,
   `uk_branch_code`, T-07) → `409 STATE_CODE_TAKEN` / `REGION_CODE_TAKEN` / `BRANCH_CODE_TAKEN`. **Set on create and
   never changed.** Readable numbers already issued carry it. The update requests have no `code` field.
3. **Name**: required, trimmed, inner spaces collapsed to one, 2–80 characters. Uniqueness (new keys, section 5;
   case- and accent-insensitive through the `utf8mb4_0900_ai_ci` collation):
   - state name unique → `409 STATE_NAME_TAKEN` (legacy checks this, `StateServiceImpl.java:35`);
   - region name unique **within its state** → `409 REGION_NAME_TAKEN`;
   - branch name unique **within its region and branch type** → `409 BRANCH_NAME_TAKEN` (Assumption 4).
4. **Nothing is deleted.** Retire with `active = 0` (`database.md` conventions). No DELETE endpoint.

**Hierarchy**

5. A region belongs to exactly one state (`region.state_id NOT NULL`). A branch belongs to exactly one region
   (`branch.region_id NOT NULL`, T-07 legacy row 18). The parent must exist (else `404 NOT_FOUND`, field named) and be
   **active** on create, on move and on reactivate → `400 PARENT_INACTIVE`.
6. **Moving**: a region may move to another state, and a branch to another region, on edit (legacy allows both:
   `RegionServiceImpl.java:104-108`, `BranchServiceImpl.java:116-121`). The move is audited (rule 19). Nothing else
   changes. Readable numbers keep the branch code. Holidays for the branch follow its **current** state (T-32 rule 18;
   edge case in section 10).
7. **Deactivating a state** is refused while it has an active region → `400 HAS_ACTIVE_CHILDREN`. **Deactivating a
   region** is refused while it has an active branch → same code. Both report the count in `detail`.
8. **Reactivating** a region or branch whose parent is inactive → `400 PARENT_INACTIVE`. Reactivating a state has no
   parent check.

**Branches**

9. **Branch type** (`branch.loan_type`): `BUSINESS`, `GROUP` or `BOTH`. Required on create. The request field is
   `branchType` (T-03 rule 12 bans `loanType`). Any type may be created from this one screen (legacy split it by
   page: `BranchServiceImpl.java:56`, `BusinessBranchServiceImpl.java:86-88`).
10. **Changing the branch type.** Widening (`BUSINESS → BOTH`, `GROUP → BOTH`) is always allowed. Any change that
    **removes** a loan type `R` from the branch (`BOTH → BUSINESS`, `BOTH → GROUP`, `BUSINESS → GROUP`,
    `GROUP → BUSINESS`) is refused when any of these holds, and all violations are reported together as
    `400 VALIDATION_FAILED`, field `branchType`:
    - **`BRANCH_TYPE_IN_USE`**: a `number_sequence` row exists for `(branch_id, loan_type = R)`. Loans, receipts,
      applications, customers, members or centres were already numbered in that loan type at this branch.
    - **`BRANCH_TYPE_USERS`**: an active user linked to the branch (`user_branch`) holds no active role whose
      `loan_type` is the new type or `BOTH`. After the change that user would hold a branch outside their
      workspaces (T-05 rule 4). The detail gives the count. The admin fixes those users on the Users screen first.
      This generalises legacy "cannot change to GROUP while it has linked users or business loans"
      (`BusinessBranchServiceImpl.java:138-145`).
    - any violation returned by a **`BranchChangeGuard`** bean's `beforeLoanTypeRemoved(branchId, R)` (rule 21).
11. **Address** optional, up to 255 characters, trimmed. **Phone** optional, 10 digits starting 6–9 (T-24 rule 11
    pattern), stored as digits only. It is the branch's public office number, so it is **not** masked.
12. **Receipt prefix** optional, trimmed and upper-cased, `^[A-Z0-9]{1,10}$`, unique when set (new key, section 5)
    → `409 RECEIPT_PREFIX_TAKEN`. Empty input is stored as `NULL`. T-23 only stores it. No code reads it until
    T-08 uses it (decided 2026-12-04, answer to Open question 1): when set, receipt numbers use the prefix **instead of**
    the branch code; T-07 open question 5 is closed by this.
13. **Deactivating a branch**:
    - refused on any violation from a `BranchChangeGuard.beforeDeactivate(branchId)` bean (rule 21; for example
      open loans, from the loan tickets);
    - otherwise sets `active = 0`. User links stay (T-24 §10). The branch leaves every linked user's `branchIds` at
      their next token (T-03 rule 8). To make it apply **at once**, after commit
      `SessionRevoker.revokeAll(loginId, ACCESS_CHANGED)` (T-04) runs for every active login linked to the branch
      (same pattern as T-24 rule 9, narrowing access).
    - A deactivated branch is not offered on the user form (T-24 `form-options`, active only) or in `location.read`.
14. **Reactivating a branch**: parent check (rule 8), `active = 1`, no revoke (widening; holders get it at their
    next refresh, ≤ 15 minutes, T-04).
15. **Manager** is not a branch field (legacy `manager_id`, `BranchRequest.java:10-11`). Who manages a branch
    follows from roles and branch links (T-07 legacy row 18).

**Lists**

16. **State list**: filters `q` (contains, case-insensitive, on code or name, 1–60 characters) and `active`
    (`true`, `false`, absent = both). Sorted by name, then id. Columns: code, name, active regions, status.
17. **Region list**: filters `q`, `stateId`, `active`. Sorted by state name, then region name, then id. Columns:
    code, name, state, active branches, status.
18. **Branch list**: filters `q` (code, name or receipt prefix), `stateId`, `regionId`, `branchType`, `active`.
    Sorted by name, then id. Columns: code, name, branch type, region, state, active users, status.
19. All three lists are paged (T-00 page shape; `page` from 0; `size` 10–100, default 20). Child counts come from
    one grouped query per page, with no N+1. `regionId` with a `stateId` it does not belong to → empty page, not
    an error.

**Audit, actor, hook**

20. **Audit** through `AuditLogService.record` (T-07): entity `state` / `region` / `branch`, `INSERT` with `after`
    = all fields; `UPDATE` with before/after of the changed keys only (including `stateId`/`regionId` on a move,
    `branchType` on a type change); deactivate and activate → `UPDATE` `{active}`. The acting user comes from
    `CurrentUsers.require()`; who-did-it columns from `AuditedEntity` (T-00). Nothing about the caller is read from
    the request.
21. **Hook for loan modules.** `core.masters.BranchChangeGuard` (interface, zero or more beans):
    `List<RuleViolation> beforeLoanTypeRemoved(Long branchId, LoanType removed)` and
    `List<RuleViolation> beforeDeactivate(Long branchId)`. `BranchService` calls every bean and refuses on any
    violation. T-23 ships **no** implementation. The loan tickets add theirs, for example T-35/T-44 "no open loan in
    the branch" and T-42 "no active centre". `core` declares the interface; `business` and `group` implement it,
    without importing each other (same pattern as T-24 rule 27).
22. **Options for pickers** (`GET /api/locations/options`): **active** states, regions and branches only, as flat
    lists with parent ids, sorted by name. Branches are restricted to the **current workspace** (`loan_type` = the
    workspace or `BOTH`, from `CurrentUser`). There is **no** data-scope filter: this is the master list, not the
    user's branches. Screens that must limit a branch picker to the user's branches use their own options endpoint,
    as T-24 does.
23. **Open-loan count on branch rows** (decided 2026-12-04). `core.masters.BranchStatsContributor` (interface,
    zero or more beans): `Map<Long, Long> openLoans(Collection<Long> branchIds)` returns open loans (status ACTIVE,
    OVERDUE, NPA) per branch for the contributor's loan type; branches with none may be absent. `BranchService.page`
    and `get` call every bean once per page and **sum** the results into `BranchView.openLoans`. With **no** bean,
    `openLoans` is `null` and the screen hides the column. T-23 ships **no** implementation; the business and group
    loan tickets (T-35, T-44) add theirs, without importing each other. A contributor that throws is logged at WARN
    and its part is left out (the list still loads; `openLoans` = sum of the others, or `null` if none answered).

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `F` = `fe-main/src`. The `be-gl` copies of these files
are the same code for states, regions and group branches.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | State create takes only a name (request param); duplicate name refused, case-insensitive | `J/controller/groupLoans/StateController.java:21-24`; `J/serviceimpl/groupLoans/StateServiceImpl.java:35-37` | Yes: name unique (rule 3); code entered by the admin |
| 2 | State/region/branch "ids" are generated from the DB id: `S%02d`, `R%03d`, `B%03d` | `StateServiceImpl.java:50`; `J/serviceimpl/groupLoans/RegionServiceImpl.java:57`; `J/serviceimpl/groupLoans/BranchServiceImpl.java:66`; `J/serviceimpl/branch/BusinessBranchServiceImpl.java:114` | Changed: admin-entered `code`, immutable (rule 2); T-46 copies the legacy ids into `code` |
| 3 | State search: name contains, case-insensitive, paged | `StateServiceImpl.java:89-103`; `F/GroupLoanComponents/Admin/State/StateManagement.jsx:56,93` | Yes, on code or name (rule 16) |
| 4 | Region needs a name and a state; the state must exist | `J/dto/groupLoans/region/RegionRequest.java:7-11`; `RegionServiceImpl.java:44-45` | Yes, plus the state must be active (rule 5) |
| 5 | Region edit may move it to another state | `RegionServiceImpl.java:104-108` | Yes (rule 6) |
| 6 | Region list paged, newest first | `RegionServiceImpl.java:70` | Changed: sorted by state, then name (rule 17) |
| 7 | Group branch create: name, manager and region required; type always `GROUP` | `J/dto/groupLoans/branch/BranchRequest.java:7-14`; `BranchServiceImpl.java:51-56` | Changed: any type from one screen; no manager (rules 9, 15) |
| 8 | Business branch create: type `BUSINESS` or `BOTH` only; region and manager required only for `BOTH`; region optional otherwise | `BusinessBranchServiceImpl.java:86-103`; `F/pages/BusinessBranches.jsx:185-195` | Changed: region always required (T-07); no manager |
| 9 | Branch type change: only the three types; to `GROUP` refused while users or business loans are linked; `GROUP`/`BOTH` need region and manager | `BusinessBranchServiceImpl.java:132-166` | Generalised: any removal of a loan type checked against numbers, users and guards (rule 10) |
| 10 | Group screens see only `GROUP`/`BOTH` branches; business screen only `BUSINESS`/`BOTH` | `BranchServiceImpl.java:28,103,113,136`; `BusinessBranchServiceImpl.java:33,73,125` | Changed: one admin screen shows all types with a filter (rule 18); pickers filter by workspace (rule 22) |
| 11 | Group branch list filtered by the caller's accessible branches, with `roleName` and `loanType` taken from **request params** | `J/controller/groupLoans/BranchController.java:28-36`; `BranchServiceImpl.java:75-98` | No: the admin list is the master list behind `location.view`; nothing taken from the request (T-03 rule 12) |
| 12 | No permission check on `/api/states`, `/api/regions`, `/api/branches` | `StateController.java:11-53`; `RegionController.java:14-64`; `BranchController.java:13-55` (no `@PreAuthorize`) | No: `location.*` on every endpoint |
| 13 | Business branch endpoints: `hasRole('ADMIN')` | `J/controller/branch/BusinessBranchController.java:30,36,48,62,73,93` | Changed: `location.view` / `location.edit` (CLAUDE.md rule 5) |
| 14 | Business branch row shows user count and loan count | `BusinessBranchServiceImpl.java:313-314` | Yes: active user count from core; open-loan count through `BranchStatsContributor` beans the loan modules add (rule 23; decided 2026-12-04) |
| 15 | Users are linked to and unlinked from a branch on the branch page; agents to one branch only; an agent holding loans cannot leave | `BusinessBranchController.java:61-103`; `BusinessBranchServiceImpl.java:212-286` | Moved to the T-24 user form (T-24 rule 13–15, 27); the branch view lists users read-only |
| 16 | Frontend actions per kind: `state-management`, `add-new-state`, `update-state`, the same for region and branch, and `business-branch-management` | `J/serviceimpl/ActionsServiceImpl.java:56,84-94`; `F/App.jsx:252,285-286` | Changed: three codes `location.view`, `location.edit`, `location.read` (rule 1) |
| 17 | Nothing can be deleted or retired | (no delete/deactivate endpoint in the three controllers or `BusinessBranchController`) | Changed: deactivate/reactivate (rules 7, 8, 13, 14) |
| 18 | Who-did-it stored as text user ids, timestamps set by hand | `J/model/groupLoans/State.java:22-30`; `Region.java:22-32`; `Branch.java:28-32` | No → `AuditedEntity` + `audit_log` (T-07) |
| 19 | `/api/business/branches/mine`: the caller's accessible branches | `BusinessBranchController.java:105-110`; `BusinessBranchServiceImpl.java:288-300` | Not here: T-25 adds `GET /api/me/branches` (decided 2026-12-04) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Four screens (State, Region, Branch, Business Branches) | One Locations screen, three tabs | features B1 ("Changed: one Locations screen with three tabs") |
| 2 | Codes from DB ids | Admin-entered, unique, immutable codes | T-07 legacy row 19; codes appear in readable numbers (D-12) |
| 3 | Group branch type fixed `GROUP`; business page `BUSINESS`/`BOTH` | Any type from one screen | open-questions B3 (keep the BOTH flag); one screen |
| 4 | Region optional on business branches | Region required | T-07 schema (`region_id NOT NULL`, legacy row 18) |
| 5 | Branch manager id on the branch | Dropped | T-07 legacy row 18: roles and links decide |
| 6 | No retire | Deactivate / reactivate with parent and child checks; sessions of linked users end on branch deactivation | `database.md` soft delete; T-24 §10 |
| 7 | Type change rule only for → GROUP, checked by role names and business loan count | Any loan-type removal checked by numbers issued, users' role types and module guards | Same intent without role names or cross-module imports (CLAUDE.md rule 5; module boundaries) |
| 8 | Region/branch names may repeat | Unique within parent (and branch type for branches) | Pickers show names; duplicates are ambiguous (Assumption 4) |
| 9 | User linking on the branch page | On the user form (T-24); branch view lists users read-only | T-24 legacy row 18 |
| 10 | No permission checks / `hasRole('ADMIN')` | `location.view`, `location.edit`, `location.read` | CLAUDE.md rule 5; features A8 |
| 11 | No receipt prefix | Optional `receipt_prefix` stored | `database.md`, order-of-work A10; T-08 uses it in receipt numbers when set (decided 2026-12-04) |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.state` | Changed (key) | + `uk_state_name (name)` |
| `sn_core.region` | Changed (key) | + `uk_region_state_name (state_id, name)` |
| `sn_core.branch` | Changed (keys + check) | + `uk_branch_region_name_type (region_id, name, loan_type)`, + `uk_branch_receipt_prefix (receipt_prefix)` (MySQL allows many NULLs), + `ck_branch_loan_type` |
| `sn_core.permission` | Changed (data) | + `location.view`, `location.edit`, `location.read` |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × the three codes, scope `ALL` |
| `sn_core.menu_item` | Changed (data) | + `locations` under group `admin` |

No new tables. T-07 creates `state`, `region`, `branch`, `user_branch` and `number_sequence`.

Version: T-00 = V1, T-07 = V2, T-32 = V3, T-03 = V4, T-01 = V5, T-04 = V6, T-05 = V7, T-24 = V8, T-06 = V9 (all
approved, none built). This ticket is **V10**. Renumber at build time if the order changes (Assumption 2).

Code-format checks (rule 2) stay in the service. A `REGEXP_LIKE` CHECK would run under the case-insensitive column
collation, so it would not enforce upper case.

```sql
-- backend/src/main/resources/db/migration/V10__T-23_locations.sql
-- T-23: uniqueness and type check on the location masters, location permissions, Locations menu entry.
-- created_by = 1 (system user, T-07).

ALTER TABLE sn_core.state
    ADD CONSTRAINT uk_state_name UNIQUE (name);

ALTER TABLE sn_core.region
    ADD CONSTRAINT uk_region_state_name UNIQUE (state_id, name);

ALTER TABLE sn_core.branch
    ADD CONSTRAINT uk_branch_region_name_type UNIQUE (region_id, name, loan_type),
    ADD CONSTRAINT uk_branch_receipt_prefix   UNIQUE (receipt_prefix),
    ADD CONSTRAINT ck_branch_loan_type        CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('location.view', 'SCREEN', NULL, 'Locations',                                          'BOTH', 840, 0, @now, 1),
 ('location.read', 'API',    NULL, 'Read states, regions and branches (pickers)',        'BOTH', 845, 0, @now, 1);

SET @location_view = (SELECT id FROM sn_core.permission WHERE code = 'location.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('location.edit', 'BUTTON', @location_view, 'Add, edit, deactivate states, regions and branches', 'BOTH', 841, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('location.view', 'location.edit', 'location.read')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
VALUES ('locations', 'ITEM', (SELECT id FROM (SELECT id FROM sn_core.menu_item WHERE item_key = 'admin') g), 'menu.locations', 'Locations',
        '/app/locations', 'place', @location_view, 'BOTH', 840, 0, @now, 1);
```

**Action seeds**: the three `location.*` rows above, granted to `ADMIN` with scope `ALL` (T-03 rule 14). Constants
in `core.masters.LocationPermissions` with `@PermissionDef` matching the rows exactly (T-03 I2).

**Data from legacy** (input for T-46, not done here):

| Legacy | New | Check |
|---|---|---|
| `states.state_id`, `state_name` | `state.code`, `name` | count equal; codes unique |
| `region.region_id`, `region_name`, `state_id` → `states.id` | `region.code`, `name`, `state_id` | count equal; every region has a state |
| `branch.branch_id`, `branch_name`, `loan_type`, `region_id` | `branch.code`, `name`, `loan_type`, `region_id` | count equal; every legacy `loan_applications.branch_id` resolves (T-07 §5) |
| `branch.region_id` NULL (business branches; allowed by `BusinessBranchServiceImpl.java:101-103`) | needs a region (`NOT NULL`) | T-46 puts them under **one "Unassigned" region in the main state**; the admin moves them on this screen afterwards (decided 2026-12-04) |
| duplicate names inside one parent | would break the new unique keys | T-46 **reports** them; they are renamed **in the legacy app** before the copy (decided 2026-12-04) |
| `branch.manager_id`, `created_by`/`updated_by` text | not copied | — |

All copied rows are `active = 1` (legacy has no inactive locations). `receipt_prefix` stays NULL.

## 6. Domain / DTOs

Backend, package root `com.shreenidhi.microfin`.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `State`, `Region`, `Branch` entities | `core.masters.domain` | Changed (T-07) | `Region.state` and `Branch.region` as `@ManyToOne(fetch = LAZY)` (if T-07 mapped plain ids, keep the id and add the association read-only); `Branch.loanType` as `RoleLoanType` (BUSINESS, GROUP, BOTH; `common.security`, T-03) |
| `LocationPermissions` | `core.masters` | New | `LOCATION_VIEW`, `LOCATION_EDIT`, `LOCATION_READ` with `@PermissionDef` (rule 1) |
| `StateRepository`, `RegionRepository`, `BranchRepository` | `core.masters.domain` | Changed (T-07) | `JpaSpecificationExecutor`; `existsByNameAndIdNot`, `existsByCodeIgnoreCase`; `RegionRepository.countActiveByStateIds(Collection<Long>)`, `existsByStateIdAndActiveTrue(Long)`; `BranchRepository.countActiveByRegionIds(Collection<Long>)`, `existsByRegionIdAndActiveTrue(Long)`, `findActiveForWorkspace(LoanType)`; `findByIdForUpdate(Long)` with `@Lock(PESSIMISTIC_WRITE)` on each |
| `UserBranchRepository` | `core.identity.domain` | Changed (T-07/T-24) | `countActiveUsersByBranchIds(Collection<Long>)`; `findActiveLoginIdsByBranchId(Long)`; `countActiveUsersWithoutRoleType(Long branchId, Collection<RoleLoanType> types)` (rule 10, second bullet) |
| `NumberSequenceRepository` | `core.numbers` | Changed (T-07) | `existsByBranchIdAndLoanType(Long, LoanType)` |
| `StateService`, `RegionService`, `BranchService` | `core.masters` | New | `page(query)`, `get(id)`, `create(req)`, `update(id, req)`, `deactivate(id)`, `activate(id)`; `@Transactional` |
| `LocationOptionsService` | `core.masters` | New | `LocationOptions options()` (rule 22), read-only |
| `LocationRules` | `core.masters` | New | pure static: `normaliseCode`, `normaliseName`, `normalisePrefix`, `normalisePhone`, `List<LoanType> removedTypes(RoleLoanType from, RoleLoanType to)` |
| `BranchChangeGuard` | `core.masters` | New | interface (rule 21) |
| `BranchStatsContributor` | `core.masters` | New | interface (rule 23) |
| `StateRequest` | `core.masters.api` | New | create: `@NotBlank String code`, `@NotBlank String name`; update record `StateUpdateRequest(@NotBlank String name)` |
| `RegionRequest` / `RegionUpdateRequest` | `core.masters.api` | New | `code` (create only), `name`, `@NotNull Long stateId` |
| `BranchRequest` / `BranchUpdateRequest` | `core.masters.api` | New | `code` (create only), `name`, `@NotNull Long regionId`, `@NotNull RoleLoanType branchType`, `String address`, `String phone`, `String receiptPrefix` |
| `StateView` | `core.masters.api` | New | `record(Long id, String code, String name, boolean active, long activeRegions, OffsetDateTime createdAt, OffsetDateTime updatedAt)` |
| `RegionView` | `core.masters.api` | New | `record(Long id, String code, String name, Long stateId, String stateName, boolean stateActive, boolean active, long activeBranches, …timestamps)` |
| `BranchView` | `core.masters.api` | New | `record(Long id, String code, String name, RoleLoanType branchType, Long regionId, String regionName, Long stateId, String stateName, boolean regionActive, String address, String phone, String receiptPrefix, boolean active, long activeUsers, Long openLoans /* null = no contributor */, …timestamps)` |
| `StateListQuery`, `RegionListQuery`, `BranchListQuery` | `core.masters.api` | New | `q`, `active`, (`stateId`), (`regionId`, `branchType`), `page`, `size` |
| `LocationOptions` | `core.masters.api` | New | `record(List<Option> states, List<RegionOption> regions, List<BranchOption> branches)`; `Option(id, code, name)`, `RegionOption(id, code, name, stateId)`, `BranchOption(id, code, name, regionId, RoleLoanType branchType)` |
| `StateController`, `RegionController`, `BranchController`, `LocationOptionsController` | `core.masters.api` | New | section 7 |

Errors: uniqueness → `ConflictException(code)` (T-00, 409), mapped from the constraint name as a backstop to the
pre-check; rule violations → `FieldValidationException` (T-01, 400 `VALIDATION_FAILED`, `errors[{field, code,
detail}]`); missing row → `NotFoundException` (404).

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| Page | `features/core/locations/LocationsPage.tsx` | new: MUI `Tabs` States / Regions / Branches; tab kept in the URL (`?tab=states|regions|branches`, default `branches`) |
| Tabs | `features/core/locations/StatesTab.tsx`, `RegionsTab.tsx`, `BranchesTab.tsx` | new: filter row + paged table + "Add" behind `<Can action="location.edit">` |
| Dialogs | `features/core/locations/StateDialog.tsx`, `RegionDialog.tsx`, `BranchDialog.tsx` | new: one dialog per kind, modes `new`, `edit`, `view` |
| Branch users | `features/core/locations/BranchUsersPanel.tsx` | new: in the branch view dialog, behind `<Can action="user.view">`; calls T-24 `GET /api/users?branchId=&size=50` |
| Deactivate confirm | inside the dialogs | uses T-00 confirm pop-up (T-25 replaces it with the shared one if built first) |
| API | `features/core/locations/locationsApi.ts` | new (RTK Query, T-00 base): lists, get, create, update, activate, deactivate, options |
| Types | `shared/api/types.ts` | + `StateView`, `RegionView`, `BranchView`, `LocationOptions` |
| Route | `app/routes.ts` (T-06 `APP_ROUTES`) | + `/app/locations` — `location.view` |
| Icon | `app/menuIcons.ts` (T-06) | + `place` → MUI `PlaceOutlined` |
| i18n | `shared/i18n/en/locations.json` (+ `kn` keys as T-00 requires); `shell.json` + `menu.locations` | new |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/states` | `location.view` | `?q=&active=&page=0&size=20` | 200 page of `StateView` | 400; 401; 403 |
| GET | `/api/states/{id}` | `location.view` | — | 200 `StateView` | 401; 403; 404 |
| POST | `/api/states` | `location.edit` | `StateRequest` | 201 `StateView` | 400 `VALIDATION_FAILED`; 401; 403; 409 `STATE_CODE_TAKEN`, `STATE_NAME_TAKEN` |
| PUT | `/api/states/{id}` | `location.edit` | `StateUpdateRequest` | 200 `StateView` | 400; 401; 403; 404; 409 `STATE_NAME_TAKEN` |
| POST | `/api/states/{id}/deactivate` | `location.edit` | — | 200 `StateView` | 400 `HAS_ACTIVE_CHILDREN`; 401; 403; 404 |
| POST | `/api/states/{id}/activate` | `location.edit` | — | 200 `StateView` | 401; 403; 404 |
| GET | `/api/regions` | `location.view` | `?q=&stateId=&active=&page=0&size=20` | 200 page of `RegionView` | 400; 401; 403 |
| GET | `/api/regions/{id}` | `location.view` | — | 200 `RegionView` | 401; 403; 404 |
| POST | `/api/regions` | `location.edit` | `RegionRequest` | 201 `RegionView` | 400 `VALIDATION_FAILED` (incl. `PARENT_INACTIVE`); 401; 403; 404 state; 409 `REGION_CODE_TAKEN`, `REGION_NAME_TAKEN` |
| PUT | `/api/regions/{id}` | `location.edit` | `RegionUpdateRequest` | 200 `RegionView` | 400; 401; 403; 404; 409 `REGION_NAME_TAKEN` |
| POST | `/api/regions/{id}/deactivate` | `location.edit` | — | 200 `RegionView` | 400 `HAS_ACTIVE_CHILDREN`; 401; 403; 404 |
| POST | `/api/regions/{id}/activate` | `location.edit` | — | 200 `RegionView` | 400 `PARENT_INACTIVE`; 401; 403; 404 |
| GET | `/api/branches` | `location.view` | `?q=&stateId=&regionId=&branchType=&active=&page=0&size=20` | 200 page of `BranchView` | 400; 401; 403 |
| GET | `/api/branches/{id}` | `location.view` | — | 200 `BranchView` | 401; 403; 404 |
| POST | `/api/branches` | `location.edit` | `BranchRequest` | 201 `BranchView` | 400 `VALIDATION_FAILED` (incl. `PARENT_INACTIVE`); 401; 403; 404 region; 409 `BRANCH_CODE_TAKEN`, `BRANCH_NAME_TAKEN`, `RECEIPT_PREFIX_TAKEN` |
| PUT | `/api/branches/{id}` | `location.edit` | `BranchUpdateRequest` | 200 `BranchView` | 400 (incl. `BRANCH_TYPE_IN_USE`, `BRANCH_TYPE_USERS`, guard codes, `PARENT_INACTIVE`); 401; 403; 404; 409 `BRANCH_NAME_TAKEN`, `RECEIPT_PREFIX_TAKEN` |
| POST | `/api/branches/{id}/deactivate` | `location.edit` | — | 200 `BranchView` | 400 guard codes; 401; 403; 404 |
| POST | `/api/branches/{id}/activate` | `location.edit` | — | 200 `BranchView` | 400 `PARENT_INACTIVE`; 401; 403; 404 |
| GET | `/api/locations/options` | `hasAnyAuthority('location.read', 'location.view')` | — | 200 `LocationOptions` | 401; 403 |

The acting user and the workspace come from the security context, never from the payload. No request field or
parameter is named `loanType`, `scope`, `userId`, `createdBy` or `workspace` (T-03 I9). The branch type filter is
`branchType`. The user list of a branch is T-24's `GET /api/users?branchId=` (`user.view`, scoped). No new endpoint
is added for it.

Example `POST /api/branches` (made-up data):
```json
{"code":"B014","name":"Lakeview","regionId":3,"branchType":"BOTH","address":"12 Market Road, Lakeview",
 "phone":"9000000014","receiptPrefix":"LKV"}
```

## 8. Service logic

**`StateService.create(req)`** (transaction): normalise code and name (rules 2, 3); bad format → 400 field
`code`/`name`; `existsByCode` → 409 `STATE_CODE_TAKEN`; `existsByName` → 409 `STATE_NAME_TAKEN`; insert `active = 1`;
audit `INSERT`; return view. A constraint clash on save is mapped by name to the same 409 codes.

**`StateService.update(id, req)`**: `findByIdForUpdate` → 404; normalise name; `existsByNameAndIdNot` → 409; set;
audit changed keys; return.

**`StateService.deactivate(id)`**: lock; inactive → return as is; `RegionRepository.existsByStateIdAndActiveTrue`
→ 400 `HAS_ACTIVE_CHILDREN` (detail "N active regions"); `active = 0`; audit. **`activate`**: lock; active → return;
`active = 1`; audit.

**`RegionService.create/update`**: as states, plus: `state = stateRepository.findById(stateId)` → 404 (field
`stateId`); `!state.active` → `PARENT_INACTIVE` when creating or when `stateId` changes (an unchanged parent that
was deactivated later cannot happen, rule 7). Name uniqueness within the **target** state. Audit includes
`stateId` before/after on a move.

**`RegionService.deactivate/activate`**: as states; children = active branches; `activate` checks the state is
active → `PARENT_INACTIVE`.

**`BranchService.create(req)`** (transaction):
1. Normalise code, name, address, phone (digits), receipt prefix (rules 2, 3, 11, 12). Collect format violations.
2. `region = regionRepository.findById(regionId)` → 404 (field `regionId`); inactive → `PARENT_INACTIVE`.
3. Pre-checks → 409 `BRANCH_CODE_TAKEN`, `BRANCH_NAME_TAKEN` (same region + type), `RECEIPT_PREFIX_TAKEN`.
4. Insert `active = 1`; audit `INSERT`; return view (`activeUsers = 0`).

**`BranchService.update(id, req)`** (transaction):
1. `findByIdForUpdate` → 404. Normalise as above.
2. If `regionId` changed: target region exists (404) and is active (`PARENT_INACTIVE`).
3. `removed = LocationRules.removedTypes(stored.loanType, req.branchType)` (for `BOTH → BUSINESS` that is
   `[GROUP]`; for `BUSINESS → GROUP` it is `[BUSINESS]`; widening gives `[]`). For each `R` in `removed`:
   `numberSequenceRepository.existsByBranchIdAndLoanType(id, R)` → `BRANCH_TYPE_IN_USE`; every
   `BranchChangeGuard.beforeLoanTypeRemoved(id, R)`. If `removed` is not empty:
   `countActiveUsersWithoutRoleType(id, {req.branchType, BOTH})` > 0 → `BRANCH_TYPE_USERS` (detail "N users").
   Any violation → `FieldValidationException` with all of them.
4. Uniqueness `…AndIdNot` → 409.
5. Save; audit `UPDATE` with the changed keys. No session revoke: a narrowing that would cut a user out is refused
   in step 3.

**`BranchService.deactivate(id)`** (transaction): lock → 404; inactive → return; every
`BranchChangeGuard.beforeDeactivate(id)` → 400 with their codes; `loginIds = findActiveLoginIdsByBranchId(id)`;
`active = 0`; audit `UPDATE {active}`; register after-commit: for each `loginId` →
`SessionRevoker.revokeAll(loginId, ACCESS_CHANGED)` (a failure is logged at WARN with the login id and does not
undo the save, as T-24). The caller's own session is revoked too if they are linked. The screen warns them
(section 9).

**`BranchService.activate(id)`**: lock → 404; active → return; region inactive → `PARENT_INACTIVE`; `active = 1`;
audit; no revoke.

**`*.page(query)`**: validate `size` 10–100 and `q` length (400); one `Specification` query for the page; one
grouped count query for the page's ids (`countActiveByStateIds` / `countActiveByRegionIds` /
`countActiveUsersByBranchIds`); parent names come from a fetch join, with no N+1.

**`LocationOptionsService.options()`** (read-only): `ws = CurrentUsers.require().loanType()`; active states; active
regions whose state is active; `branchRepository.findActiveForWorkspace(ws)` (active, region active, `loan_type IN
(ws, 'BOTH')`); each list sorted by name.

No stage or loan status values are involved. No money is touched.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/core/locations/LocationsPage.tsx` (+ tabs and dialogs, section 6) |
| Route + required action | `/app/locations` — `location.view` (dialogs, no sub-routes; `?tab=` selects the tab) |
| Menu entry | server row `locations` in group "Administration" (V10, T-06 pattern), icon `place`, desktop only (`phone_bar_allowed = 0`) |
| Replaces legacy screens | `F/GroupLoanComponents/Admin/State/StateManagement.jsx` (+ `AddStateModal`, `UpdateStateModal`), `F/GroupLoanComponents/Admin/Region/RegionManagement.jsx` (+ modals), `F/GroupLoanComponents/Admin/Branch/BranchManagement.jsx` (+ `AddBranchModal`, `UpdateBranchModal`), `F/pages/BusinessBranches.jsx` (and the `fe-gl` copies) |

Behaviour:
- **Common to the three tabs**: a filter row (search box with 300 ms debounce, status select All / Active /
  Inactive, plus the tab's own selects), a paged table (20 rows), and the "Add …" button behind
  `<Can action="location.edit">`. A row click opens the dialog in `view` mode. Status is shown as an Active /
  Inactive chip. Empty state: "No states yet" / "No regions match these filters", and so on.
- **States tab**: columns Code, Name, Active regions, Status.
- **Regions tab**: State select (from `GET /api/locations/options`, including a "All states" entry). Columns Code,
  Name, State, Active branches, Status. An inactive parent state is shown with an "inactive" caption.
- **Branches tab**: State select, Region select (narrowed by the chosen state), Branch type select (All / Business /
  Group / Both). Columns Code, Name, Type (chip), Region, State, Active users, Open loans (only when the server sends a value), Status.
- **Dialogs** (one per kind, modes `new` / `edit` / `view`; `view` shows read-only fields and an "Edit" button
  behind `location.edit`):
  - State: Code (create only; read-only afterwards, with the hint "Codes cannot be changed"), Name.
  - Region: Code, Name, State (select of active states).
  - Branch: Code (hint "Used in loan and receipt numbers, e.g. B014/25-26/00001"), Name, Region (select grouped by
    state, active only), Branch type (radio Business / Group / Both), Address, Phone, Receipt prefix.
  - Inputs are upper-cased as typed for Code and Receipt prefix. Client checks mirror rules 2, 3, 11, 12. Server
    `errors[]` are shown under the named fields; 409 codes under Code / Name / Receipt prefix.
  - Branch **view** adds the "Users in this branch" panel (`BranchUsersPanel`, only with `user.view`): name, user
    name, roles, primary chip; a row links to `/app/users/:id`. It shows the first 50 users with "Open in Users"
    (`/app/users?branchId=`).
  - **Deactivate / Reactivate** buttons (edit mode, `location.edit`). The confirm says: for a state/region,
    "Regions/branches must be deactivated first" (shown before calling when the count is not 0); for a branch,
    "N users work in this branch. They will be signed out and lose access to it." If the caller is linked to the
    branch: "You will be signed out too."
  - Changing Branch type to a narrower value shows an inline warning "Removing a loan type is refused if numbers
    were issued or users depend on it." The server decides.
- Desktop and phone use the same page (T-00 layout by width). On a phone the tables scroll sideways. There is no
  phone-bar shortcut.

## 10. Edge cases

- Two admins create the same code at once → one 201, the other 409 from the unique key (mapped by constraint name).
- Code typed in lower case or with spaces (`" b014 "`) → stored `B014`. `B-014` or `B/014` → 400 `code`.
- A name that differs only by case or accents from an existing one in the same parent → 409 (collation).
- A region moved to another state: its branches follow. Holidays of the new state apply to them from then on.
  Schedules already generated are not recalculated (T-09 owns holiday use; T-32 rule 18).
- `BOTH → BUSINESS` with a user who has only GROUP roles → `BRANCH_TYPE_USERS`. The admin removes the branch from
  that user on the Users screen, then retries.
- `BOTH → BUSINESS` where group numbers were issued (`number_sequence` row `GROUP`) → `BRANCH_TYPE_IN_USE`, even if
  every group loan is closed: the history stays on the branch. The admin creates a new BUSINESS branch instead.
- Branch deactivated while a T-24 user form is open with that branch ticked → the save returns
  `BRANCH_OUTSIDE_WORKSPACES` (T-05 rule 4 checks active branches).
- Deactivating the only branch of an agent → allowed in T-23 (no guard yet). Once T-36 exists, its guard refuses
  while the agent holds loans there.
- Deactivating a branch that is in the caller's own session → their sessions are revoked after commit; the
  frontend's next call gets 401 and goes to login (T-04).
- `GET /api/locations/options` in stage PWD/WS (no workspace yet) cannot happen: the code is not in the implicit
  set, and a FULL token always has a workspace.
- `receiptPrefix: ""` → NULL. Two branches with NULL prefix → allowed.
- `regionId` filter for a region of another state than `stateId` → empty page.
- Very long `q` (> 60) → 400 `VALIDATION_FAILED`, field `q`.

## 11. Tests

Test data is synthetic (made-up states such as "Test State North", codes `TS1`, `RG01`, `B901`).

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LocationRules.normaliseCode` | `" b014 "` → `B014`; `B-014`, `1AB`, `A`, 11 characters → invalid |
| U2 | `LocationRules.normaliseName` | `"  Lake   view "` → `Lake view`; 1 character / 81 characters → invalid |
| U3 | `LocationRules.removedTypes` | BOTH→BUSINESS = [GROUP]; BOTH→GROUP = [BUSINESS]; BUSINESS→GROUP = [BUSINESS]; GROUP→BOTH = []; same → [] |
| U4 | `LocationRules.normalisePhone` / `normalisePrefix` | `"90000 00014"` → `9000000014`; `5000000000` → invalid; `" lkv "` → `LKV`; `""` → null; `LK-V` → invalid |
| U5 | `LocationPermissions` | three constants, `@PermissionDef` parent/kind/sortOrder as V10 (also covered by T-03 I2) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V10 on an empty server | — | applies; `location.*` rows exist; `ADMIN` holds all three with `ALL`; `menu_item` `locations` under `admin` with permission `location.view`; T-03 I1/I2 and T-06 I1 still pass |
| I2 | `POST /api/states {code:"ts1", name:"Test State North"}` then again with same code / same name (other case) | admin | 201 code `TS1`; 409 `STATE_CODE_TAKEN`; 409 `STATE_NAME_TAKEN`; one `audit_log` `INSERT` row with `created_by` = admin id |
| I3 | `PUT /api/states/{id}` with a `code` field in JSON | admin | 200; code unchanged (field ignored), name updated; audit `UPDATE` with only `name` |
| I4 | region create under inactive state; region create under unknown state | admin | 400 `PARENT_INACTIVE`; 404 |
| I5 | region name "Central" in state A and in state B; again "central" in A | admin | 201, 201, 409 `REGION_NAME_TAKEN` |
| I6 | deactivate state with one active region; deactivate the region first, then the state; activate region while state inactive | admin | 400 `HAS_ACTIVE_CHILDREN`; 200, 200; 400 `PARENT_INACTIVE` |
| I7 | `POST /api/branches` full example; duplicate code; duplicate name same region+type; same name other type; duplicate receipt prefix; `B/14` | admin | 201; 409 `BRANCH_CODE_TAKEN`; 409 `BRANCH_NAME_TAKEN`; 201; 409 `RECEIPT_PREFIX_TAKEN`; 400 field `code` |
| I8 | `PUT /api/branches/{id}` move to another active region; to an inactive region | admin | 200 and audit has `regionId` before/after; 400 `PARENT_INACTIVE` |
| I9 | branch BOTH with a `number_sequence` row (GROUP); `PUT branchType BUSINESS` | admin | 400 `BRANCH_TYPE_IN_USE` (field `branchType`) |
| I10 | branch BOTH linked to an active user holding only a GROUP role; `PUT branchType BUSINESS`; same with the user inactive | admin | 400 `BRANCH_TYPE_USERS`; 200 |
| I11 | test `BranchChangeGuard` bean returning a violation | admin | type removal → 400 with that code; deactivate → 400; widening `BUSINESS → BOTH` → 200 (guard not called) |
| I12 | deactivate branch linked to two active users with live refresh tokens | admin | 200; after commit both logins' refresh tokens revoked with reason `ACCESS_CHANGED`; their next `GrantResolver.resolve` has no such branch |
| I13 | `GET /api/branches?stateId=&regionId=&branchType=GROUP&active=true&q=lake` | `location.view` | only matching rows; counts `activeUsers` correct; SQL statement count ≤ 3 (no N+1, Hibernate statistics) |
| I14 | `GET /api/states?size=5`, `size=101`, `q` of 61 chars | `location.view` | 400, 400 |
| I15 | `GET /api/locations/options` in workspace BUSINESS with branches BUSINESS, GROUP, BOTH, one inactive, one under an inactive region | `location.read` only | states/regions active only; branches = the active BUSINESS and BOTH under active regions |
| I16 | every endpoint of section 7 with no login | — | 401 |
| I17 | every GET with a user holding none of `location.*`; every write with a user holding `location.view` only | — | 403 `FORBIDDEN` |
| I18 | `GET /api/locations/options` with `location.view` only | — | 200 |
| I19 | T-03 I9 reflection test over the new controllers and request records | — | no banned names |
| I20 | `GET /api/branches` with no `BranchStatsContributor`; with two test beans (b1→3, b1→2); with one bean that throws | `location.view` | `openLoans` null; b1 = 5, others 0/absent→0; the other bean's value only, WARN logged, 200 |

**Playwright (`frontend/e2e/T-23-locations-screen.spec.ts`)**

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin | open the menu | "Locations" under Administration; click → `/app/locations?tab=branches` |
| P2 | admin | States tab → Add state `TS1` "Test State North" → save | row appears; code shown `TS1` |
| P3 | admin | Regions tab → Add region `RG01` "Central" in Test State North | row appears with state name |
| P4 | admin | Branches tab → Add branch `b901` "Lakeview", region Central, type Both, phone, prefix `lkv` | saved as `B901` / `LKV`; Type chip "Both" |
| P5 | admin | add a second branch with code `B901` | error under Code "This code is already used" |
| P6 | admin | open branch view → Edit | Code read-only with hint; users panel lists linked users |
| P7 | admin | Regions tab → deactivate "Central" while its branch is active | confirm says branches must be deactivated first; server error shown if forced |
| P8 | admin | deactivate the branch → confirm | chip "Inactive"; Status filter "Active" hides it |
| P9 | admin | Branches tab filters: state → region narrows; type Group | table shows only matching rows; filters kept in the URL |
| P10 | user with `location.view` only | open `/app/locations` | lists visible; no Add / Edit / Deactivate buttons |
| P11 | user without `location.view` | open `/app/locations` | `/unauthorized`; no "Locations" menu entry |
| P12 | admin, phone viewport 390×844 | open via "More" | page renders; table scrolls; no bottom-bar shortcut for Locations |

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Kannada language switch on the Locations page | all labels come from `locations.json` keys (no hard-coded English) |

## 12. Rollback

Code: revert the PR. DB (Flyway has no automatic undo; run by hand, then delete the V10 row from
`flyway_schema_history`):
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'locations';
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('location.view', 'location.edit', 'location.read');
DELETE FROM sn_core.permission WHERE code = 'location.edit';
DELETE FROM sn_core.permission WHERE code IN ('location.view', 'location.read');
ALTER TABLE sn_core.branch DROP CHECK ck_branch_loan_type, DROP INDEX uk_branch_receipt_prefix,
                           DROP INDEX uk_branch_region_name_type;
ALTER TABLE sn_core.region DROP INDEX uk_region_state_name;
ALTER TABLE sn_core.state  DROP INDEX uk_state_name;
```
Data impact: none. Rows created through the screen stay (they are plain T-07 rows). Any `role_permission` grants
of `location.*` given to other roles through T-24 are removed by the second statement.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: the new unique keys and check on `state`/`region`/`branch`; `receipt_prefix` use
  once decided
- [ ] `docs/base/api.md`: section 7 endpoints
- [ ] `docs/base/screens.md`: Locations screen
- [ ] `docs/architecture.md`: no change (structure unchanged)
- [ ] `docs/KNOWN_GAPS.md`: open-loan count shows only after T-35/T-44 add their `BranchStatsContributor`

## 13a. As built (docs-sync 2026-12-14)

- Migration is **V13** (`V13__T-23_locations.sql`), not V10. The menu row is inserted with `INSERT … SELECT … WHERE
  item_key = 'admin' AND NOT EXISTS`, so it is skipped (not an error) if the `admin` group is missing; I1 checks it.
- Repository names: `lockById` (not `findByIdForUpdate`); `BranchRepository.findActiveForWorkspace(Collection<RoleLoanType>)`.
- Region/branch create, move and reactivate **lock the parent row** before the active check (review 2026-12-14).
- `PARENT_INACTIVE` is returned as the top-level `code` (400) with `errors[]`, as rule 5 and I4 say; §7's
  "`VALIDATION_FAILED` (incl. `PARENT_INACTIVE`)" wording is superseded.
- A `BranchChangeGuard` answering `null` counts as no violations. `GET /api/locations/options` with no workspace → 403.
- `locationsApi.ts` uses the shared `apiClient` (same pattern as `usersApi`, `rolesApi`), not RTK Query.

## 14. Assumptions

1. **Built after T-07, T-03, T-24, T-04 and T-06 merge.** This spec is written against their approved specs on
   `main` (the owner confirmed in the session that drafting against `main` is fine). Build waits for them. If
   T-06 is not merged when T-23 is built, the menu row moves to T-06's static registry instead, as T-24 did.
2. **Migration V10.** Renumber at build time if another migration lands first.
3. **Masters are global**: `location.*` have `scope_applies = 0`. A branch manager with `location.view` sees every
   branch in the master list. Data scope applies to the records that hang off branches, not to the master itself.
4. **Name uniqueness**: state names globally, region names within a state, branch names within (region, branch
   type). The branch rule allows the legacy pattern of a business and a group branch with the same name in one
   area. T-46 reports legacy duplicates; they are fixed in the legacy app before the copy (decided 2026-12-04).
5. **Codes are entered by the admin**, not generated. The form shows an example. T-46 keeps the legacy `S01` /
   `R001` / `B001` values, so the readable numbers of migrated loans look familiar.
6. **No manager on the branch** (T-07 decision, legacy row 18).
7. **Branch deactivation revokes the sessions of linked users** (narrowing access, same rule as T-24 rule 9). It
   is not blocked by linked users, because T-24 §10 expects the links to stay.
8. **Branch-type narrowing uses `number_sequence` as the "already used" signal**, because `core` cannot read the
   loan schemas. Module guards (rule 21) add the precise checks later.
9. **No new endpoint for branch users**: the branch view reuses T-24's `GET /api/users?branchId=` behind
   `user.view` (scoped).
10. **One `location.edit` for all writes** (add, edit, deactivate on all three kinds) instead of legacy's nine
    actions. Splitting later is a catalogue change.

## 15. Open questions

All answered by the owner on 2026-12-04:

| # | Question | Answer |
|---|---|---|
| 1 | `receipt_prefix`: keep or drop (T-07 open question 5) | **Keep.** Optional; T-08 uses it instead of the branch code in receipt numbers when set (rule 12) |
| 2 | "My branches" list (legacy `/mine`) | **T-25** adds `GET /api/me/branches`; not in T-23 |
| 3 | Loan count on branch rows | **Add the plug-in now**: `BranchStatsContributor` (rule 23); loan tickets fill it |
| 4a | Legacy business branches with no region | **One "Unassigned" region in the main state**; admin moves them afterwards (T-46) |
| 4b | Duplicate region/branch names in legacy | **Report and fix in the legacy app** before the copy (T-46) |
| 5 | Default access when T-46 maps legacy roles | **Admins only** get `location.view`/`location.edit`; other roles get `location.read` for dropdowns |
