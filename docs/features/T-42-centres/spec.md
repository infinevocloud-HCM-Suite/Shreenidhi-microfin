# T-42 — Centres

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | F2 (`docs/order-of-work.md`, F. Group loans) |
| Loan type | Group |
| Branch | `feature/T-42-centres` (from `develop`) |
| PR | #132 (merged 2026-12-30) |
| Depends on | T-41 (MERGED), T-36 (MERGED), T-54 (MERGED) · questions S3, B4 |
| Approved by / date | Owner, 2026-12-29 |

## 1. Requirement
Group-loan staff need **centres** (groups of members) with a scheduled meeting day and time, an assigned
collection agent with full agent-assignment history, member roster management (join, leave, and single leader),
and a size-increase request/approval workflow.

The database tables (`sn_group.centre`, `sn_group.centre_agent`, `sn_group.centre_member`,
`sn_group.centre_size_request`) already exist on `develop` from **T-54** (`V26__T-54_remaining_target_tables.sql`).
T-42 builds the application layer, permissions, settings, menu item, and screens on top of those T-54 tables:
- create, edit, list/search, view, and status-manage centres (`ACTIVE`, `INACTIVE`, `CLOSED`) with readable
  `centre_number` (`<branch>/<FY>/<seq>`, `NumberKind.CENTRE`);
- assign or change a centre's collection agent (`centre_agent`) with full date-bounded history (feature F5,
  needed for Agent Efficiency reporting in T-26) and enforce that the agent is active in the centre's branch and
  holds `centre.hold`;
- add members to a centre, remove members (blocked if the member has an active/overdue/NPA loan or open
  application), and designate at most one active leader per centre (`centre_member`);
- request a centre size increase (`max_members`), view my/pending requests, and approve or reject requests
  (`centre_size_request`);
- extend `MemberScope.own` (from T-41) so `OWN`-scoped group users also see members belonging to centres they
  currently hold via `centre_agent`;
- expose `CentreReadService` for downstream group tickets (T-43, T-44, T-53, T-26);
- a **Centres** screen (`frontend/src/features/group/centres/`) with list/filter bar, unified add/edit dialog,
  and a centre detail view/page with tabs/panels for Members, Agent History, and Size Requests.

Users: branch staff and managers (create, edit, manage members, request size increase), managers and admins
(assign/change agent, approve/reject size requests, close/deactivate centres), agents (view centres they hold
and their members within `OWN` scope), admins (everything, all branches).

Out of scope: group loan applications and tele-verification (T-43), group disbursement and schedule (T-44),
centre bulk collection sheet (T-53), copying legacy centres/members (T-14), moving a centre to another branch
(question B2).

## 2. Business rules
**Centre master and numbering**
1. Required to create a centre (`POST /api/group/centres`): `branchId`, `name` (trimmed, 2–150 chars),
   `meetingDay` (`MON`, `TUE`, `WED`, `THU`, `FRI`, `SAT`, `SUN`, or `DAILY`), and `agentUserId` (initial
   collection agent). Optional: `meetingTime` (`HH:mm`), `meetingPlace` (max 255 chars), `minMembers` (defaults
   to `app_setting` `centre.default_min_members`, 1), `maxMembers` (defaults to `app_setting`
   `centre.default_max_members`, 10).
2. `branchId` must be a branch the acting user may act on for `centre.create` (`ScopeFilter.assertBranch`) and
   must be an active branch of loan type `GROUP` or `BOTH` (`INACTIVE_BRANCH`, 400). `branchId` is not editable
   after creation (question B2).
3. `centre_number` is generated via `NumberGenerator.next(NumberKind.CENTRE, LoanType.GROUP, branchId, today)`
   inside the create transaction: `<branch code>/<FY>/<00001>`. It never changes.
4. `minMembers >= 1` and `maxMembers >= minMembers` (enforced by `V26` `ck_centre_size` and validated on the
   server, 400 `INVALID_CENTRE_SIZE`).
5. A new centre starts `status = ACTIVE`.
6. Editing a centre (`PUT /api/group/centres/{id}`, `centre.edit`) updates `name`, `meetingDay`, `meetingTime`,
   `meetingPlace`, and `minMembers` (must remain `<= maxMembers` and `>= 1`). `maxMembers` is **not**
   directly editable on `PUT /{id}` once created — increases go through `centre_size_request` (rules 20–23).
   `PUT /{id}` checks `centre.version` (`409 CONFLICT` on stale version).
7. Status transitions (`PUT /api/group/centres/{id}/status`, `centre.edit`):
   - `ACTIVE` ↔ `INACTIVE` allowed at any time; setting the same status is refused (`STATUS_UNCHANGED`, 400).
   - Transition to `CLOSED` is refused if the centre has any active members (`left_on IS NULL`)
     (`CENTRE_HAS_ACTIVE_MEMBERS`, 409) or a `PENDING` size request (`PENDING_SIZE_REQUEST_EXISTS`, 409).
   - A `CLOSED` centre cannot be reopened or edited (`CENTRE_CLOSED`, 409).
   - Every status change writes one `audit_log` row (`STATUS`, before and after, optional reason).

**Agent assignment and history (features F5, I3)**
8. Every `ACTIVE` centre has at most one current agent (`sn_group.centre_agent` where `end_date IS NULL`,
   enforced by `V26` generated unique key `uk_centre_agent_open`). On `POST /api/group/centres`, an initial
   `centre_agent` row is created with `start_date = today` (IST `Clock`), `end_date = NULL`.
9. `agentUserId` must be an active user assigned to the centre's `branchId` who holds `centre.hold` in a
   `GROUP` or `BOTH` role (`AGENT_NOT_ELIGIBLE`, 400).
10. Changing the centre's agent (`POST /api/group/centres/{id}/agent`, `centre.edit`):
    - Refused on `CLOSED` centres (`CENTRE_CLOSED`, 409).
    - If `agentUserId` equals the current open agent, refused (`AGENT_UNCHANGED`, 400).
    - Locks the `centre` row first (`FOR UPDATE`), closes the current open `centre_agent` row by setting
      `end_date = today` (IST `Clock`), and inserts a new `centre_agent` row with `start_date = today`,
      `end_date = NULL`, and `reason` (trimmed, 5–200 chars, required).
    - Writes an `audit_log` row (`UPDATE`, before/after agentUserId, reason).
11. `MemberScope.own(ScopeFilter)` (from T-41) is extended so `OWN`-scoped users see members where
    `member.createdBy = userId` **OR** the member has an active `centre_member` row (`left_on IS NULL`) in a
    centre whose current `centre_agent` (`end_date IS NULL`) is `userId`.

**Centre members and leader (feature F3, question B4)**
12. Only `ACTIVE` members (`member.status = ACTIVE`) in the **same `branchId`** as the centre may be added
    (`POST /api/group/centres/{id}/members`, `centre.members.manage`). Wrong branch → 400 `BRANCH_MISMATCH`;
    non-active member → 409 `MEMBER_NOT_ACTIVE`.
13. Adding a member is refused if the centre is not `ACTIVE` (`CENTRE_NOT_ACTIVE`, 409).
14. **One active centre per member:** a member with an active membership (`left_on IS NULL`) in any centre
    (this one or another) is refused (`MEMBER_ALREADY_IN_CENTRE`, 409, enforced in service and by `V26`
    `uk_centre_member_active`).
15. **Capacity check:** adding a member when `activeMemberCount >= centre.maxMembers` is refused
    (`CENTRE_FULL`, 409). The service locks the `centre` row (`FOR UPDATE`) before counting active members and
    inserting `centre_member` (`joined_on = today`, `left_on = NULL`, `is_leader = 0`).
16. **Removing a member** (`POST /api/group/centres/{id}/members/{memberId}/remove`, `centre.members.manage`):
    - Requires `reason` (5–200 chars).
    - Refused if the member is not currently active in this centre (`MEMBER_NOT_IN_CENTRE`, 404).
    - Refused if the member has any group loan in `ACTIVE`, `OVERDUE`, or `NPA` status
      (`MEMBER_HAS_ACTIVE_LOAN`, 409), or an open `member_loan_application` in `IN_PROGRESS` or `APPROVED`
      status (`MEMBER_HAS_OPEN_APPLICATION`, 409).
    - Sets `left_on = today`, `leave_reason = reason`, and `is_leader = 0`.
17. **Leader designation** (`PUT /api/group/centres/{id}/leader`, `centre.members.manage`):
    - A centre has **at most one** active leader (`centre_member.is_leader = 1` with `left_on IS NULL`).
    - Setting `memberId` as leader requires that `memberId` is an active member of this centre
      (`MEMBER_NOT_IN_CENTRE`, 404), clears `is_leader = 0` on any previous active leader of this centre, and
      sets `is_leader = 1` on the target `centre_member` row.
    - Passing `memberId = null` clears the current leader (`is_leader = 0`).
18. `CentreReadService.meetsMinMembers(centreId)` returns `activeMemberCount >= centre.minMembers` (used by
    T-43/T-44 when validating loan applications/disbursement).

**Size increase requests (feature F4)**
19. Requesting a bigger centre (`POST /api/group/centres/{id}/size-requests`, `centre.size.request`):
    - Centre must be `ACTIVE` (`CENTRE_NOT_ACTIVE`, 409).
    - `requestedSize` must be strictly greater than `centre.maxMembers` (`INVALID_REQUESTED_SIZE`, 400).
    - `reason` is required (5–2000 chars).
    - At most **one** `PENDING` request per centre is allowed (`PENDING_SIZE_REQUEST_EXISTS`, 409, enforced by
      `V26` `uk_centre_size_req_pending`).
    - Creates `centre_size_request` with `currentSize = centre.maxMembers`, `requestedSize`, `status = PENDING`,
      `requestedBy = currentUserId`, `requestedAt = now`.
20. Approving a size request (`POST /api/group/centre-size-requests/{requestId}/approve`,
    `centre.size.approve`):
    - Request must be `PENDING` (`SIZE_REQUEST_ALREADY_DECIDED`, 409).
    - User must have branch scope over `centre.branchId` for `centre.size.approve`.
    - Locks `centre` and `centre_size_request`, updates `centre.maxMembers = request.requestedSize`, sets
      `request.status = APPROVED`, `decidedBy = currentUserId`, `decidedAt = now`, optional `remarks`.
    - Writes an `audit_log` row (`UPDATE`, `maxMembers` before/after).
21. Rejecting a size request (`POST /api/group/centre-size-requests/{requestId}/reject`, `centre.size.approve`):
    - Request must be `PENDING` (`SIZE_REQUEST_ALREADY_DECIDED`, 409).
    - `remarks` is **required** (5–500 chars, enforced by `V26` `ck_centre_size_req_reject`).
    - Sets `status = REJECTED`, `decidedBy = currentUserId`, `decidedAt = now`, `decisionRemarks = remarks`.
22. Listing size requests (`GET /api/group/centre-size-requests`):
    - Supports `mineOnly=true` (filters `requestedBy = currentUserId`), `status`, `branchId`, `centreId`,
      paged, filtered by `centre.view` or `centre.size.approve` branch/own scope.

**Data scope**
23. `ALL`: all centres across all branches. `BRANCH`: centres in the user's allowed branches. `OWN`: centres
    where the user is the current agent (`centre_agent.end_date IS NULL AND agent_user_id = userId`) or
    created the centre (`created_by = userId`).

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Centre CRUD: name, branch, meeting day (Mon–Fri or DAILY), meeting time, place, agent | `be-gl` `CenterController.java:16` (`docs/base/features.md` F2, `docs/base/open-questions.md` S3) | Kept, extended to SAT/SUN |
| 2 | Add/remove members to/from centre and mark leader | `be-gl` `CenterMemberController.java:13` (`docs/base/features.md` F3) | Kept, hardened |
| 3 | Request bigger centre, list my requests, approve/reject | `be-gl` `CenterSizeRequestController.java:16` (`docs/base/features.md` F4) | Kept |
| 4 | Only current agent stored on centre; no history | `be-gl` (`docs/base/features.md` F5) | Replaced by `centre_agent` history |
| 5 | Size limits never enforced; multiple leaders allowed; removal allowed with active loan | `fe-gl` / `be-gl` (`docs/base/open-questions.md` B4) | Fixed in new app |

*(Note: `D:\shreenidhi-legacy-ref` is not mounted in this workspace; legacy citations above are cross-referenced from `docs/base/features.md` and `docs/base/open-questions.md`.)*

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | `meeting_day` only Mon–Fri or DAILY | Allows `MON`..`SUN` and `DAILY` | `open-questions.md` S3, `V26` `ck_centre_meeting_day` |
| 2 | Single `agent_id` column on centre with no history | `centre_agent` table with `start_date`, `end_date`, `reason` | Feature F5 (needed for accurate Agent Efficiency in T-26) |
| 3 | `min_members` / `max_members` and single-leader rule not enforced | Enforced on server (`FOR UPDATE` + DB unique keys `uk_centre_member_active`, `uk_centre_size_req_pending`) | `open-questions.md` B4 |
| 4 | Members with active loans could be removed from a centre | Blocked with 409 `MEMBER_HAS_ACTIVE_LOAN` / `MEMBER_HAS_OPEN_APPLICATION` | `open-questions.md` B4 |
| 5 | Separate filter pop-ups and add/edit/view pop-ups | Shared filter bar (`T-25`) + one add/edit dialog + centre detail view | `docs/review/03-screens.md` |

## 5. Database
Tables `sn_group.centre`, `sn_group.centre_agent`, `sn_group.centre_member`, and
`sn_group.centre_size_request` already exist from **T-54** (`V26__T-54_remaining_target_tables.sql`). No table DDL
changes are required in T-42.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_group.centre` | Existing (T-54 V26) | `id`, `centre_number`, `name`, `branch_id`, `meeting_day`, `meeting_time`, `meeting_place`, `max_members`, `min_members`, `status`, `migrated_from`, `version`, audit cols |
| `sn_group.centre_agent` | Existing (T-54 V26) | `id`, `centre_id`, `agent_user_id`, `start_date`, `end_date`, `reason`, `open_centre_id` (generated U), `migrated_from`, audit cols |
| `sn_group.centre_member` | Existing (T-54 V26) | `id`, `centre_id`, `member_id`, `is_leader`, `joined_on`, `left_on`, `leave_reason`, `active_member_id` (generated U), `migrated_from`, `version`, audit cols |
| `sn_group.centre_size_request` | Existing (T-54 V26) | `id`, `centre_id`, `current_size`, `requested_size`, `reason`, `status`, `requested_by`, `requested_at`, `decided_by`, `decided_at`, `decision_remarks`, `pending_centre_id` (generated U), `migrated_from`, `version`, audit cols |
| `sn_core.permission` | New rows (V34) | 7 permissions (`centre.view`, `centre.create`, `centre.edit`, `centre.members.manage`, `centre.size.request`, `centre.size.approve`, `centre.hold`), `ADMIN` grants |
| `sn_core.app_setting` | New rows (V34) | `centre.default_min_members` (`1`), `centre.default_max_members` (`10`) |
| `sn_core.menu_item` | New row (V34) | `centres` (`/app/group/centres`, `GROUP`, `sort_order = 320`) |

```sql
-- backend/src/main/resources/db/migration/V34__T-42_group_centre_permissions_menu.sql
-- T-42: permissions, ADMIN grants, default size settings, and menu item for group centres.
-- Tables sn_group.centre, centre_agent, centre_member, centre_size_request already exist from V26 (T-54).
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('centre.view', 'SCREEN', NULL, 'Centres: list, details, members and history', 'GROUP', 320, 1, @now, 1),
 ('centre.hold', 'API',    NULL, 'Centres: hold as collection agent',           'GROUP', 326, 0, @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'GROUP', v.sort_order, 1, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'centre.create'         AS code, 'Centres: create a centre'                    AS label, 321 AS sort_order
        UNION ALL SELECT 'centre.edit',                   'Centres: edit details, status and agent',            322
        UNION ALL SELECT 'centre.members.manage',         'Centres: add/remove members and set leader',         323
        UNION ALL SELECT 'centre.size.request',           'Centres: request size increase',                     324
        UNION ALL SELECT 'centre.size.approve',           'Centres: approve or reject size requests',           325
       ) v
 WHERE p.code = 'centre.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('centre.view', 'centre.create', 'centre.edit', 'centre.members.manage',
                  'centre.size.request', 'centre.size.approve', 'centre.hold')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== app_setting defaults
INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('centre.default_min_members', '1',  'INT', 0, 'Default minimum members when creating a group centre', @now, 1),
 ('centre.default_max_members', '10', 'INT', 0, 'Default maximum members when creating a group centre', @now, 1);

-- ===================================================================== menu (top level, after members)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'centres', 'ITEM', NULL, 'menu.centres', 'Centres', '/app/group/centres',
       'groups', p.id, 'GROUP', 320, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'centre.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'centres');
```

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `Centre`, `MeetingDay`, `CentreStatus` | `group.centres.domain` | New | Matches `sn_group.centre` |
| `CentreAgent` | `group.centres.domain` | New | Matches `sn_group.centre_agent` |
| `CentreMember` | `group.centres.domain` | New | Matches `sn_group.centre_member` |
| `CentreSizeRequest`, `SizeRequestStatus` | `group.centres.domain` | New | Matches `sn_group.centre_size_request` |
| `CentrePermissions` | `group.centres` | New | `@PermissionDef` constants for all 7 `centre.*` codes |
| `CentreService`, `CentreQueryService`, `CentreReadService`, `CentreScope` | `group.centres` | New | Transactional write, paged/detail read, cross-module read port, OWN scope predicate |
| `MemberScope` | `group.members` | Changed | Extend `own(ScopeFilter)` to include active members in centres currently held by `userId` |
| `StaffReadService` | `core.identity` | Changed | Add `holdsPermissionInBranch(Long userId, LoanType loanType, String permissionCode, Long branchId)` and `activeHoldersInBranch(LoanType, String permissionCode, Long branchId)` (eligible-agents list) |
| Request/Response DTOs | `group.centres.api` | New | `CentreCreateRequest`, `CentreUpdateRequest`, `CentreStatusRequest`, `CentreAgentChangeRequest`, `CentreAddMemberRequest`, `CentreRemoveMemberRequest`, `CentreLeaderRequest`, `CentreSizeRequestCreate`, `CentreSizeRequestDecision`, `CentreListRow`, `CentreDetailResponse`, `CentreMemberRow`, `CentreAgentHistoryRow`, `CentreSizeRequestRow` |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `GET` | `/api/group/centres` | `centre.view` | `q`, `branchId`, `status`, `meetingDay`, `agentUserId`, `page`, `size`, `sort` | `Page<CentreListRow>` | 403 |
| `GET` | `/api/group/centres/{id}` | `centre.view` | — | `CentreDetailResponse` (centre, current agent, active members, agent history, size requests) | 403, 404 |
| `GET` | `/api/group/centres/eligible-agents` | `centre.view` | `branchId` | `List<StaffRef>` | 403 |
| `POST` | `/api/group/centres` | `centre.create` | `CentreCreateRequest` | 201 `CentreDetailResponse` | 400, 403 |
| `PUT` | `/api/group/centres/{id}` | `centre.edit` | `CentreUpdateRequest` (`version`) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `PUT` | `/api/group/centres/{id}/status` | `centre.edit` | `CentreStatusRequest` (`status`, `reason`) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `POST` | `/api/group/centres/{id}/agent` | `centre.edit` | `CentreAgentChangeRequest` (`agentUserId`, `reason`) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `POST` | `/api/group/centres/{id}/members` | `centre.members.manage` | `CentreAddMemberRequest` (`memberId`) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `POST` | `/api/group/centres/{id}/members/{memberId}/remove` | `centre.members.manage` | `CentreRemoveMemberRequest` (`reason`) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `PUT` | `/api/group/centres/{id}/leader` | `centre.members.manage` | `CentreLeaderRequest` (`memberId` nullable) | `CentreDetailResponse` | 400, 403, 404, 409 |
| `GET` | `/api/group/centre-size-requests` | `centre.view` or `centre.size.approve` | `mineOnly`, `status`, `branchId`, `centreId`, `page`, `size` | `Page<CentreSizeRequestRow>` | 403 |
| `POST` | `/api/group/centres/{id}/size-requests` | `centre.size.request` | `CentreSizeRequestCreate` (`requestedSize`, `reason`) | 201 `CentreSizeRequestRow` | 400, 403, 404, 409 |
| `POST` | `/api/group/centre-size-requests/{requestId}/approve` | `centre.size.approve` | `CentreSizeRequestDecision` (`remarks` optional) | `CentreSizeRequestRow` | 400, 403, 404, 409 |
| `POST` | `/api/group/centre-size-requests/{requestId}/reject` | `centre.size.approve` | `CentreSizeRequestDecision` (`remarks` required) | `CentreSizeRequestRow` | 400, 403, 404, 409 |

Acting user always comes from `CurrentUsers.require()`, never from the request payload.

## 8. Service logic
1. **Create centre (`@Transactional`):**
   - Verify `centre.create` branch scope (`ScopeFilter.assertBranch`), active GROUP/BOTH branch, eligible agent
     (`StaffReadService.holdsPermissionInBranch(agentUserId, GROUP, "centre.hold", branchId)`), and `minMembers`/`maxMembers`
     (falling back to `app_setting`).
   - Generate `centre_number` via `NumberGenerator.next(CENTRE, GROUP, branchId, today)`.
   - Save `Centre` (`status = ACTIVE`) and initial `CentreAgent` (`startDate = today`, `endDate = NULL`).
   - Write `audit_log` (`INSERT`).
2. **Change agent (`@Transactional`):**
   - Lock `Centre` (`FOR UPDATE`), check branch scope (`centre.edit`), reject if `CLOSED` or same agent.
   - Verify new `agentUserId` eligibility in `centre.branchId`.
   - Close current open `CentreAgent` (`endDate = today`) and flush before inserting new `CentreAgent` (`startDate = today`,
     `endDate = NULL`, `reason`) so `uk_centre_agent_open` is never violated.
   - Write `audit_log` (`UPDATE`).
3. **Add member (`@Transactional`):**
   - Lock `Centre` (`FOR UPDATE`), check branch scope (`centre.members.manage`), verify `centre.status == ACTIVE`.
   - Load `Member`, verify `member.status == ACTIVE` and `member.branchId == centre.branchId`.
   - Check `activeCount < centre.maxMembers` and no active `CentreMember` for `memberId` (`left_on IS NULL`).
   - Insert `CentreMember` (`joinedOn = today`, `isLeader = false`).
4. **Remove member (`@Transactional`):**
   - Lock `Centre` (`FOR UPDATE`), check branch scope (`centre.members.manage`), find active `CentreMember` for `(centreId, memberId)`.
   - Check `GroupLoanAccountRepository.countByBorrowerIdAndStatusIn(memberId, [ACTIVE, OVERDUE, NPA]) == 0` and
     no open `member_loan_application` (`IN_PROGRESS`, `APPROVED`) for `memberId` via native SQL query on
     `sn_group.member_loan_application` (until T-43 adds a repository).
   - Set `leftOn = today`, `leaveReason = reason`, `isLeader = false`.
5. **Set leader (`@Transactional`):**
   - Lock `Centre` (`FOR UPDATE`), check branch scope (`centre.members.manage`), verify `centre.status != CLOSED`.
   - Clear `isLeader = false` on any active `CentreMember` of `centreId`. If `memberId != null`, verify active membership in
     `centreId` and set `isLeader = true`.
6. **Size request & decision (`@Transactional`):**
   - Request: lock `Centre`, verify `ACTIVE`, `requestedSize > centre.maxMembers`, no `PENDING` request; insert `PENDING` row.
   - Approve: read `CentreSizeRequest` to get `centreId`, lock `Centre` (`FOR UPDATE`) first, then lock `CentreSizeRequest`
     (`FOR UPDATE`), verify `PENDING`, update `centre.maxMembers = requestedSize`, mark `APPROVED`, write `audit_log`.
   - Reject: read `CentreSizeRequest` to get `centreId`, lock `Centre` (`FOR UPDATE`) first, then lock `CentreSizeRequest`
     (`FOR UPDATE`), verify `PENDING`, require `remarks` (5–500 chars), mark `REJECTED`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/features/group/centres/CentresPage.tsx`, `CentreDetailPage.tsx` (includes inlined Change Agent, Add Member, Remove Member, Size Request, and Reject dialogs), `CentreDialog.tsx`, `centresApi.ts` |
| Route + required action | `/app/group/centres` (`centre.view`), `/app/group/centres/:id` (`centre.view`) |
| Menu entry | `Centres` (`menu.centres`, `GROUP`, `sort_order = 320`, icon `groups`) |
| Replaces legacy screens | `Center Management` + 9 centre/size-request pop-ups (`docs/review/03-screens.md`) |

## 10. Edge cases
- Closing a centre with active members or a pending size request → `409`.
- Two concurrent `addMember` calls when `activeCount == maxMembers - 1` → `FOR UPDATE` on `centre` serializes them; second gets `409 CENTRE_FULL`.
- Two concurrent `addMember` calls for the same member into different centres → `uk_centre_member_active` catches race and maps to `409 MEMBER_ALREADY_IN_CENTRE`.
- Two concurrent `requestSizeIncrease` calls on the same centre → `uk_centre_size_req_pending` catches race and maps to `409 PENDING_SIZE_REQUEST_EXISTS`.
- Removing the current leader clears `is_leader = 0` so the centre cleanly has zero leaders until another is chosen.
- `OWN`-scoped agent views `MembersPage` → sees members they created OR members currently in centres they hold.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CentreServiceTest` | Validation of `minMembers`/`maxMembers`, `AGENT_NOT_ELIGIBLE`, `STATUS_UNCHANGED`, and `CENTRE_HAS_ACTIVE_MEMBERS` |
| U2 | `CentreServiceTest` | Size request validation (`requestedSize <= maxMembers`, missing rejection remarks) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | All 14 endpoints | User without matching `centre.*` permission | `403` on every endpoint |
| I2 | `POST /api/group/centres` | `centre.create` | `201` with `centreNumber` (`<BR>/<FY>/00001`), initial `centre_agent` row, `audit_log` |
| I3 | `PUT /api/group/centres/{id}` | `centre.edit` | Updates fields; stale `version` → `409` |
| I4 | `POST /api/group/centres/{id}/agent` | `centre.edit` | Closes old `centre_agent` (`end_date = today`), opens new row; ineligible agent → `400` |
| I5 | `POST /api/group/centres/{id}/members` | `centre.members.manage` | Adds active member; wrong branch → `400`; already in centre → `409`; full centre → `409` |
| I6 | `POST /api/group/centres/{id}/members/{memberId}/remove` | `centre.members.manage` | Sets `left_on` & clears `is_leader`; member with `ACTIVE` loan → `409` |
| I7 | `PUT /api/group/centres/{id}/leader` | `centre.members.manage` | Sets single leader, clears prior leader; `null` clears leader |
| I8 | `PUT /api/group/centres/{id}/status` | `centre.edit` | `CLOSED` blocked if active members exist (`409`); succeeds after all leave |
| I9 | Size request create → approve / reject | `centre.size.request`, `centre.size.approve` | Duplicate pending → `409`; reject without remarks → `400`; approve updates `centre.max_members` |
| I10 | `GET /api/group/centres` & `GET /api/group/members` | `OWN`-scoped agent holding a centre | Sees held centre and its members; does not see other agents' centres/members |

**Playwright (`frontend/e2e/T-42-centres.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | Admin/Manager | Open Centres → create centre → verify in list | Centre created with generated `centreNumber` |
| P2 | Admin/Manager | Open centre detail → add member → set leader → remove member | Roster and leader badge update; removed member leaves active roster |
| P3 | Admin/Manager | Change agent on centre detail → check Agent History tab | Old agent row has `endDate`, new agent row is current |
| P4 | Staff + Manager (single user with all actions against mocked routes, repo convention) | Request size increase → approve request | `maxMembers` updates to `requestedSize` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | None — all flows automated in Testcontainers and Playwright | — |

## 12. Rollback
Code: revert the PR. DB: rollback SQL (Flyway has no automatic undo):
```sql
DELETE FROM sn_core.menu_item WHERE item_key = 'centres';
DELETE FROM sn_core.app_setting WHERE setting_key IN ('centre.default_min_members', 'centre.default_max_members');
DELETE FROM sn_core.role_permission WHERE permission_id IN (SELECT id FROM sn_core.permission WHERE code LIKE 'centre.%');
DELETE FROM sn_core.permission WHERE code LIKE 'centre.%';
```
Data impact: none on `sn_group.centre*` tables (created in V26).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
- `T-41` (`feature/T-41-members-nominees-v2`, merged via PR #117) is on `develop` before `feature/T-42-centres` branches from `develop`.
- `centre.hold` is the `GROUP` equivalent of `agent.hold` (T-36) for determining which staff members in a branch can be assigned as a centre's collection agent.
- `app_setting` keys `centre.default_min_members` (1) and `centre.default_max_members` (10) provide the default bounds when creating a centre if not overridden in the request.

## 15. Open questions
- None. (`centre.hold` is seeded on `ADMIN` only in V34; owner confirmed 2026-12-29.)
