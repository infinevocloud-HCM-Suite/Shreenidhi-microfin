# T-24 — Roles screen with permission tree and scope; Users screen and form with branch assignment

| Field | Value |
|---|---|
| Status | IN-BUILD |
| Phase | A. Foundation (A8) — `docs/order-of-work.md` |
| Loan type | Both (roles, users and branch links in `sn_core`) |
| Branch | `feature/T-24-roles-users-screens` (from `develop`) |
| PR | — |
| Depends on | T-03, T-01 (specs APPROVED and on `main`, code not merged; owner OK 2026-12-04, Assumption 1); also T-00, T-07, T-04, T-05 (same state); no open decision (decisions 4 and 5 DECIDED) |
| Approved by / date | Owner, 2026-12-04 (approved before T-00, T-07, T-03, T-01, T-04 and T-05 code merged; build waits for all six) |

## 1. Requirement

Administrators need to manage who can do what, without a developer:

1. **Roles screen.** List, add, edit, view, deactivate and reactivate roles. On one role form the admin ticks the
   permission catalogue (T-03) as a **tree** (menu → screen → button/API). Each ticked item where a data scope
   applies gets a scope: **Own**, **Branch** or **All**. A role says which loan types it serves (Business, Group,
   Both; decision 5).
2. **Users screen.** List staff with filters, and **one form** for add, edit and view: name, login details,
   employee code, designation, **roles** (any mix, decision 5) and **branches** (with one primary branch). Deactivate
   and reactivate. From the view: reset the password (T-01 endpoint), see and end sessions (T-04 endpoints).
3. **Branch assignment for both loan types** (features A12). Legacy only links business staff to branches.

Today (legacy) this is done through pages that send the loan type in a header, a registration endpoint any logged-in
user can call, a flat list of actions per role, and hard deletes of users and roles.

Users: administrators (all users, all roles); optionally branch managers for their own branch staff (rule 20,
Open question 2). Every staff member is affected indirectly (their access).

Not in this ticket: the branch master itself (T-23; this ticket only reads `sn_core.branch`), the menu built from
permissions (T-06; this ticket adds two entries to the static registry), agent-to-loan assignment (T-36; this
ticket only offers the hook it plugs into, rule 27), the staff data copy (T-46), forgot-password by email (T-40).

## 2. Business rules

**Permission codes added (seeded in V8, section 5)**

1. `role.view` (SCREEN), `role.edit` (BUTTON, child of `role.view`), `user.view` (SCREEN), `user.edit` (BUTTON,
   child of `user.view`), `user.deactivate` (BUTTON, child of `user.view`). `user.view`, `user.edit` and
   `user.deactivate` have `scope_applies = 1` (rule 20). The role codes have `scope_applies = 0`.
2. The existing codes get parents so the tree reads well: `permission.view` → under `role.view` (T-03 Open question
   4); `user.password.reset`, `user.session.view`, `user.session.end` → under `user.view` (T-01 §5, T-04 §5). Kind,
   label and scope_applies do not change. The `@PermissionDef(parent = …)` constants change in the same PR (T-03 I2).

**Roles**

3. **Role code**: set on create, never changed. `^[A-Z][A-Z0-9_]{1,39}$`, unique (`uk_roles_code`) →
   `409 ROLE_CODE_TAKEN`. **Name**: 2–80 characters, trimmed, unique per loan type (`uk_roles_name_type`, case and
   accent insensitive by collation) → `409 ROLE_NAME_TAKEN`. Description: up to 255 characters.
4. **Applies to** (`roles.loan_type`): `BUSINESS`, `GROUP` or `BOTH`. The request field is `appliesTo` (T-03 rule 12
   bans `loanType`). Changing it on edit runs `RoleRules.checkLoanTypeChange` (T-05 rule 2).
5. **Grants**: the request carries the **complete** set `grants: [{code, dataScope}]`. Save replaces the role's
   `role_permission` rows with that set (insert new, update changed scope, delete removed) in one transaction.
   `dataScope` is the request name because T-03 rule 12 bans `scope`.
6. **Grant checks on save**, all reported together as `400 VALIDATION_FAILED` with an `errors` list (T-05
   `RuleViolation` → T-01 `FieldValidationException`), field `grants`:
   - unknown code → `PERMISSION_UNKNOWN`; loan type does not fit the role → `PERMISSION_LOAN_TYPE`
     (`RoleRules.checkGrants`, T-05 rule 1);
   - a code from `AccountPermissions.IMPLICIT` (`account.*`) → `PERMISSION_IMPLICIT` (every person has them; T-01
     Assumption 8);
   - a granted code whose parent is not also granted → `PERMISSION_PARENT_MISSING` (a role cannot hold a button on
     a screen it cannot open; architecture §8 picker);
   - `dataScope` other than `ALL` on a code with `scope_applies = 0` → `SCOPE_NOT_APPLICABLE` (T-03 §10). A missing
     `dataScope` means `ALL`;
   - the same code twice → `PERMISSION_DUPLICATE`;
   - **no escalation** (rule 22): a code the caller does not hold, or a scope wider than the caller's own for that
     code → `GRANT_EXCEEDS_OWN`.
7. **System roles are read-only** (`system_role = 1`, e.g. `ADMIN`): PUT, deactivate and activate →
   `403 SYSTEM_ROLE_LOCKED`. They can still be given to and taken from users (rules 13, 24). T-03 Open question 3.
8. **Deactivate / reactivate a role** (no delete). A deactivated role stays on its users but gives nothing (T-03
   rule 7) and is not offered on the user form. Deactivating is refused with `400 LAST_ADMIN` if it would leave no
   administrator (rule 24); it is never a system role (rule 7), so in practice this cannot fire, but the check is
   shared.
9. **When a role change reaches the holders** (T-04 Open question 3, suggestion taken, Open question 3 here):
   - the change **narrows** access (a code removed, a scope narrowed, `appliesTo` narrowed, or the role
     deactivated) → `SessionRevoker.revokeAll(loginId, ACCESS_CHANGED)` for every active holder, after commit. They
     log in again and get the new grants at once;
   - the change only **widens** access (codes added, scope widened, `appliesTo` widened, reactivated, or only name
     or description changed) → no revoke; holders get it at their next refresh (≤ 15 minutes, T-04).
10. **Role list** shows every role (active and inactive), with the number of active users holding it and the number
    of granted codes. Sorted by name.

**Users**

11. **Login details** (`sn_core.user_login`):
    - `username`: 3–60 characters, `^[a-z0-9][a-z0-9._-]{2,59}$` after trim and lower-casing; **no `@`** (T-01 §10
      note); unique → `409 USERNAME_TAKEN`; **set on create, never changed** (it is the login id).
    - `email`: optional, valid address up to 120 characters, stored lower-case; unique → `409 EMAIL_TAKEN`.
    - `phone`: optional, 10 digits starting 6–9; unique (new key, section 5) → `409 PHONE_TAKEN` (legacy keeps
      phone unique, `be-main J/serviceimpl/UsersServiceImpl.java:50-52`).
12. **Profile** (`sn_core.users`): `firstName` required (1–60), `lastName` optional (≤ 60), `employeeCode`
    optional, `^[A-Za-z0-9/-]{1,20}$`, unique → `409 EMPLOYEE_CODE_TAKEN`; `designation` optional (≤ 60).
13. **Roles and branches on save**: `roleIds` (at least one) and `branchIds` (zero or more) are the complete sets;
    save replaces `user_role` and `user_branch` rows. Before saving an **active** user the service runs
    `UserAccessRules.check(roleIds, branchIds)` (T-05 rule 4: `ROLE_INACTIVE`, `NO_ROLE`,
    `BRANCH_OUTSIDE_WORKSPACES`) and the checks of rules 14, 15, 22 and 24; all violations together → `400
    VALIDATION_FAILED`.
14. **Primary branch**: when `branchIds` is not empty, exactly one is primary: `primaryBranchId` must be in
    `branchIds` (else `PRIMARY_BRANCH_INVALID`); when omitted and there is exactly one branch, that one is primary;
    omitted with two or more → `PRIMARY_BRANCH_REQUIRED`. Empty `branchIds` → `primaryBranchId` must be null.
15. **Single-branch roles** (legacy "an agent belongs to one branch only",
    `be-main J/serviceimpl/branch/BusinessBranchServiceImpl.java:233-245,266-269`): a role has `single_branch` (new
    column, default 0). When **every** active role of the user has `single_branch = 1`, the user may have at most one
    branch → `SINGLE_BRANCH_ONLY`. No role name is checked; the admin ticks "Staff with only this role work in one
    branch" on the role form. Open question 4.
16. **Create** (`POST /api/users`): writes `user_login` (hash of a generated temporary password,
    `must_reset_password = 1`, `active = 1`), `users`, `user_role`, `user_branch`. The temporary password comes from
    T-01 `TemporaryPasswords.generate()` and is returned **once** in the response (`Cache-Control: no-store`); it is
    never stored in plain text, logged or audited (T-01 rules 15, 21). The admin never types a password (legacy
    did, `fe-main/src/UserManagementPages/Users/RegisterNewUser.jsx:38,195`).
17. **Edit** (`PUT /api/users/{id}`): every field of rules 11–15 except `username`. If the role set or the branch
    set changed, or `email` changed, then after commit `SessionRevoker.revokeAll(loginId, ACCESS_CHANGED)` for that
    person so the new access applies at once. Name, designation or employee code changes do not revoke.
18. **Deactivate** (`POST /api/users/{id}/deactivate {reason}`; reason 3–500 characters, required): sets
    `users.active = 0` and `user_login.active = 0`, keeps roles and branches (for reactivation and history), then
    `SessionRevoker.revokeAll(loginId, DEACTIVATED)` (T-04 rule 10). Refused for: `id = 1` or unknown →
    `404 NOT_FOUND`; the caller → `400 DEACTIVATE_SELF`; the last administrator → `400 LAST_ADMIN` (rule 24); a
    violation from a `UserAccessChangeGuard` (rule 27). Already inactive → 200, nothing written.
19. **Reactivate** (`POST /api/users/{id}/activate`): runs rule 13's checks on the stored roles and branches (a
    deactivated role or branch blocks it, so the admin edits first), then sets both `active = 1`. The password is
    **not** reset; the admin resets it separately if needed. Already active → 200, nothing written.
20. **Data scope on users** (`user.view`, `user.edit`, `user.deactivate` have `scope_applies = 1`):
    - `ALL`: every user except id 1;
    - `BRANCH`: users with at least one `user_branch` row in the caller's `branchIds`; a user with no branch is not
      visible. For `user.edit`, every branch in the request must also be in the caller's `branchIds`, else
      `403 FORBIDDEN` (creating or moving staff into a branch the caller does not hold);
    - `OWN`: only the caller's own row (read-only use; edit and deactivate of oneself are blocked elsewhere:
      rule 22 for roles, rule 18 for deactivation).
    A single user outside the scope → `403 FORBIDDEN` (T-03 rule 11). List filters only narrow (T-03 rule 13).
21. **User list**: filters `q` (matches username, first or last name, employee code, email; contains,
    case-insensitive; 2–60 characters), `branchId`, `roleId`, `active` (`true`, `false`, absent = both); paged
    (`page` from 0, `size` 10–100, default 20); sorted by first name, then last name, then id. Columns in
    section 9. User id 1 (system) never appears.

**Shared guards**

22. **No escalation.** The caller can give only what they hold: `RoleGrantGuard` computes the caller's **full**
    grant map as the widest union of `GrantResolver.resolve(caller, BUSINESS)` and `resolve(caller, GROUP)` (T-03
    rule 7, ignoring the token so a GROUP grant counts while working in BUSINESS).
    - On a role save (rule 6): every requested `(code, dataScope)` must be held with an equal or wider scope.
    - On a user save (rules 13, 17): every role **added** to the user (not in the stored set) must pass the same check
      for all its grants → `ROLE_EXCEEDS_OWN` (field `roleIds`, the role id in the message). Roles the user already
      had are not re-checked, so an admin with less access can still edit a senior colleague's name.
    - A caller who holds an active `system_role` role passes every check (they hold everything, T-03 rule 14).
23. **Changing one's own access**: the caller cannot change their own `roleIds` or `branchIds` →
    `400 OWN_ACCESS_CHANGE` (prevents locking oneself out and self-promotion). Other fields of oneself can be edited.
24. **At least one administrator.** An *administrator* = a user with `id <> 1`, `users.active = 1`,
    `user_login.active = 1`, holding an active role with `system_role = 1`. Any save that would leave zero
    administrators (deactivating such a user, or removing their last system role) → `400 LAST_ADMIN`. The check
    runs inside the save transaction after a `SELECT … FOR UPDATE` on the system roles' `user_role` rows, so two
    admins removing each other at once cannot both succeed. (Avoids the dead end in T-01 §10, bootstrap edge case.)
25. **Audit** (through `AuditLogService.record`, T-07; PII masked there):
    - role create → `roles`, `INSERT`, after `{code, name, appliesTo, singleBranch, grants}`; role edit of fields →
      `UPDATE` with before/after of the changed fields; any grant change → a second row `PERMISSION` with before and
      after `{grants: {code: scope}}` (T-03 rule 16); activate / deactivate → `UPDATE` `{active}`;
    - user create → `users`, `INSERT`, after `{username, email, phone, firstName, lastName, employeeCode,
      designation, roleIds, branchIds, primaryBranchId}` (phone masked by the service); edit → `UPDATE` with the
      changed keys only; deactivate → `UPDATE` `{active}` with the request `reason`; activate → `UPDATE` `{active}`.
    - No password, hash or token in any row.
26. **Acting user** comes from `CurrentUsers.require()`; who-did-it columns from `AuditedEntity` (T-00). Nothing about
    the caller is read from the request (T-03 rule 12).
27. **Hook for loan modules.** `core.identity.UserAccessChangeGuard` (interface, zero or more beans):
    `List<RuleViolation> beforeBranchRemoved(Long userId, Long branchId)` and
    `List<RuleViolation> beforeDeactivate(Long userId)`. The user service calls every bean before removing a branch
    from a user or deactivating them and refuses on any violation (400). T-24 ships **no** implementation; T-36 adds
    the business one for legacy G-35 ("an agent still holding customers of this branch cannot leave it",
    `be-main J/serviceimpl/branch/BusinessBranchServiceImpl.java:273-283`). `core` declares the interface; `business`
    and `group` implement it (no import between them).

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`; `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Users list, view, edit, delete take the loan type from a request header; no `@PreAuthorize` | `J/controller/UsersController.java:43-83` | No → action codes and scope; no headers |
| 2 | Registration is open to any logged-in user, loan type from a header | `J/controller/AuthController.java:48-54` | No → `POST /api/users` behind `user.edit` |
| 3 | Phone unique per loan type | `J/serviceimpl/UsersServiceImpl.java:50-52` | Changed: unique across all logins (one person, decision 4) |
| 4 | Username generated from first + last name, random suffix on clash; regenerated when the name changes | `J/serviceimpl/UsersServiceImpl.java:55-62,175-181` | No → admin chooses it; never changes (it is the login id) |
| 5 | Admin types the user's password at registration; edit can overwrite it | `J/serviceimpl/UsersServiceImpl.java:68,186`; `F/UserManagementPages/Users/RegisterNewUser.jsx:38,195-198` | No → generated temporary password, must change at first login (T-01) |
| 6 | Public user id = `10000 + id` | `J/serviceimpl/UsersServiceImpl.java:74-78` | No → `id` plus `username`; T-46 maps legacy ids to usernames (T-01 §5) |
| 7 | A role must have the user's loan type; a user can be saved with no role | `J/serviceimpl/UsersServiceImpl.java:81-97,196-201` | Changed: any mix of roles; at least one (T-05 rule 4) |
| 8 | Edit replaces the role set when `roleIds` is sent | `J/serviceimpl/UsersServiceImpl.java:191-208` | Yes: complete set on save |
| 9 | Delete removes the user and the role links | `J/serviceimpl/UsersServiceImpl.java:215-228` | No → deactivate; rows kept for history and audit |
| 10 | Role name unique per loan type | `J/serviceimpl/RolesServiceImpl.java:32-34,63-67` | Yes (`uk_roles_name_type`) |
| 11 | Role save writes the action list as given, with the loan type from a header; update deletes and reinserts all | `J/serviceimpl/RolesServiceImpl.java:39-47,74-86` | Changed: complete set, diffed; fit, parent, scope and escalation checks (rule 6) |
| 12 | Role delete is a hard delete with no check of users holding it | `J/serviceimpl/RolesServiceImpl.java:92-101` | No → deactivate (rule 8) |
| 13 | Role form: flat list of actions with "Select all" | `F/UserManagementPages/Roles/CreateNewRole.jsx:37,163-185` | Changed: tree with scope per item |
| 14 | Only BUSINESS/BOTH branches take user links; only business users can be linked | `J/serviceimpl/branch/BusinessBranchServiceImpl.java:214-227` | Changed: both loan types; branch must fit the user's workspaces (T-05 rule 4) |
| 15 | Linking the same user twice → error | `J/serviceimpl/branch/BusinessBranchServiceImpl.java:229-231` | Yes by `uk_user_branch`; the form sends a set |
| 16 | An agent (with no multi-branch role) belongs to one branch only | `J/serviceimpl/branch/BusinessBranchServiceImpl.java:233-245,266-269` | Yes, as data: `roles.single_branch` (rule 15) |
| 17 | An agent still holding customers of a branch cannot be unlinked from it (G-35) | `J/serviceimpl/branch/BusinessBranchServiceImpl.java:273-283` | Yes, through the hook (rule 27); implemented by T-36 |
| 18 | Branch users are managed from the branch page (`/api/business/branches/{id}/users`), admin role only | `J/controller/branch/BusinessBranchController.java:61-103` | Changed: branches are set on the user form; the T-23 branch page may list users read-only |
| 19 | "Agents" list found by the role **name** `agent` | `J/serviceimpl/UsersServiceImpl.java:231-259` | Not here: T-36 picks agents by permission |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | No action on user/role APIs; open registration | Every endpoint guarded by an action; scope on users | CLAUDE.md rule 5; features A4 |
| 2 | Loan type from a header everywhere | None; roles carry `appliesTo`; workspace from the token | T-03 rule 12; decision 5 |
| 3 | Admin sets passwords | Generated temporary password, shown once | T-01 rule 15; no admin knows a staff password |
| 4 | Username generated and changed with the name | Admin-chosen, fixed | It is the login id (T-01 rule 1) |
| 5 | Hard delete of users and roles | Deactivate / reactivate | Audit and loan history keep their references |
| 6 | Flat action list | Tree with parent closure and scope per item | Architecture §8 picker; features A7 |
| 7 | Any action can be given by anyone who reaches the page | No escalation; cannot change own access; at least one admin | Rules 22–24; safety of the only admin path |
| 8 | Role changes apply on the next request | Narrowing ends holders' sessions at once; widening at next refresh | T-03 Open question 1, T-04 Open question 3 |
| 9 | Branch links only for business staff, set from the branch page | Both loan types, set on the user form, one primary | Features A12 |
| 10 | "One branch for agents" by role name | `roles.single_branch` flag | CLAUDE.md rule 5 (no role names in code) |
| 11 | `users.address` | Not carried (T-07 `users` has no address) | Not used by any legacy screen beyond the form; Assumption 6 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.roles` | Changed | + `single_branch TINYINT(1) NOT NULL DEFAULT 0`; + `uk_roles_name_type (name, loan_type)` |
| `sn_core.user_login` | Changed | + `uk_user_login_phone (phone)` (NULLs allowed many times) |
| `sn_core.permission` | Changed (data) | 5 new rows; parents set on 4 existing rows |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × the 5 new rows, scope `ALL` |

`user_role`, `user_branch`, `users`, `branch` are used as T-07 created them. No new tables.

Version: T-00 = V1, T-07 = V2, T-32 = V3, T-03 = V4, T-01 = V5, T-04 = V6, T-05 = V7 (all approved, none built; the
folder is empty on `develop` today), so this ticket is **V8**. Renumber at build time if the order changes
(Assumption 2).

```sql
-- backend/src/main/resources/db/migration/V8__T-24_roles_users_admin.sql
-- T-24: single-branch flag and role-name uniqueness on roles; unique phone per login; Roles/Users permission codes,
-- parents for the existing user/permission codes, ADMIN grants (T-03 rule 14). created_by = 1 (system user).

ALTER TABLE sn_core.roles
    ADD COLUMN single_branch TINYINT(1) NOT NULL DEFAULT 0 AFTER system_role,
    ADD UNIQUE KEY uk_roles_name_type (name, loan_type);

ALTER TABLE sn_core.user_login
    ADD UNIQUE KEY uk_user_login_phone (phone);

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('role.view', 'SCREEN', NULL, 'Roles',  'BOTH', 820, 0, @now, 1),
 ('user.view', 'SCREEN', NULL, 'Users',  'BOTH', 830, 1, @now, 1);

SET @role_view = (SELECT id FROM sn_core.permission WHERE code = 'role.view');
SET @user_view = (SELECT id FROM sn_core.permission WHERE code = 'user.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('role.edit',       'BUTTON', @role_view, 'Add, edit, deactivate roles and their permissions', 'BOTH', 821, 0, @now, 1),
 ('user.edit',       'BUTTON', @user_view, 'Add and edit users, their roles and branches',      'BOTH', 831, 1, @now, 1),
 ('user.deactivate', 'BUTTON', @user_view, 'Deactivate and reactivate users',                   'BOTH', 832, 1, @now, 1);

UPDATE sn_core.permission SET parent_id = @role_view, updated_at = @now, updated_by = 1
 WHERE code = 'permission.view';
UPDATE sn_core.permission SET parent_id = @user_view, updated_at = @now, updated_by = 1
 WHERE code IN ('user.password.reset', 'user.session.view', 'user.session.end');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('role.view', 'role.edit', 'user.view', 'user.edit', 'user.deactivate')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
```

**Action seeds** (`sn_core.permission`, `role_permission`): the 5 rows above, granted to `ADMIN` with scope `ALL`.
No other role is seeded (T-03 Assumption 5). The parent updates keep T-03 I1 and I2 green because the matching
`@PermissionDef` constants change in the same PR (`CorePermissions`, `AccountPermissions` unchanged).

**Data from legacy** (input for T-46; nothing is copied here): as T-05 §5 and T-01 §5, plus:

| Legacy | New | Check |
|---|---|---|
| `users.phone_no` (both accounts of one person) | `user_login.phone`; duplicates across **different** persons listed for a manual fix before the copy (new unique key) | `SELECT phone, COUNT(*) … HAVING COUNT(*) > 1` = 0 after merge |
| `roles` named `agent` (business) | `single_branch = 1` on the copied role | every legacy agent with > 1 branch link listed (should be none) |
| `user_branch_mapping` (business only) | `user_branch`; the first-created link per user becomes `primary_branch = 1` | per user exactly one primary when any link exists |
| `users.address` | not copied | — |

## 6. Domain / DTOs

Backend, package root `com.shreenidhi.microfin`.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `CorePermissions` | `core.identity` | Changed | + `ROLE_VIEW`, `ROLE_EDIT`, `USER_VIEW`, `USER_EDIT`, `USER_DEACTIVATE` (`@PermissionDef` as section 5); `PERMISSION_VIEW` parent `role.view`; `USER_PASSWORD_RESET`, `USER_SESSION_VIEW`, `USER_SESSION_END` parent `user.view` |
| `Role` entity | `core.identity.domain` | Changed (T-07) | + `boolean singleBranch` |
| `RoleSummary` | `core.identity.api` | New | `record(Long id, String code, String name, RoleLoanType appliesTo, boolean systemRole, boolean singleBranch, boolean active, long activeUserCount, int grantCount)` |
| `RoleDetail` | `core.identity.api` | New | `record(Long id, String code, String name, String description, RoleLoanType appliesTo, boolean systemRole, boolean singleBranch, boolean active, List<GrantView> grants, OffsetDateTime updatedAt)` |
| `GrantView` | `core.identity.api` | New | `record(String code, DataScope dataScope)` |
| `RoleCreateRequest` | `core.identity.api` | New | `@NotBlank @Pattern code`, `@NotBlank @Size(2,80) name`, `@Size(max=255) description`, `@NotNull RoleLoanType appliesTo`, `boolean singleBranch`, `@NotNull @Size(max=500) List<@Valid GrantRequest> grants` |
| `RoleUpdateRequest` | `core.identity.api` | New | as create without `code` |
| `GrantRequest` | `core.identity.api` | New | `@NotBlank String code`, `DataScope dataScope` (null = `ALL`) |
| `RoleService` | `core.identity` | New | `list()`, `get(id)`, `create(req)`, `update(id, req)`, `deactivate(id)`, `activate(id)`; `@Transactional`; calls `RoleRules`, `RoleGrantGuard`, `AdminGuard`, `AuditLogService`; revokes via `AfterCommit` (rule 9) |
| `RoleGrantGuard` | `core.identity` | New | `Map<String, DataScope> fullGrantsOf(Long userId)`; `List<RuleViolation> checkCanGrant(Long callerId, Map<String, DataScope> wanted)`; `List<RuleViolation> checkCanGiveRoles(Long callerId, Set<Long> addedRoleIds)` (rule 22) |
| `AdminGuard` | `core.identity` | New | `void lockAdminLinks()` (`SELECT … FOR UPDATE` on `user_role` rows of system roles); `boolean leavesNoAdmin(Long userId, Set<Long> nextRoleIds, boolean nextActive)` (rule 24) |
| `GrantDiff` | `core.identity` | New | `record(Set<String> added, Set<String> removed, Map<String, DataScope[]> scopeChanged)`; `boolean narrows()` (rule 9) |
| `UserSummary` | `core.identity.api` | New | `record(Long id, String username, String displayName, String employeeCode, String designation, List<String> roleNames, String primaryBranchName, boolean active, OffsetDateTime lastLoginAt)` |
| `UserDetail` | `core.identity.api` | New | `record(Long id, String username, String email, String phoneMasked, String firstName, String lastName, String employeeCode, String designation, boolean active, boolean mustResetPassword, OffsetDateTime lockedUntil, OffsetDateTime lastLoginAt, List<RoleRef> roles, List<BranchRef> branches, Long primaryBranchId, List<LoanType> workspaces)` — phone masked (T-00, last 4 digits) |
| `UserEditView` | `core.identity.api` | New | as `UserDetail` with `phone` unmasked; returned only by `GET /api/users/{id}/edit` (behind `user.edit`) so the form can show it |
| `RoleRef`, `BranchRef` | `core.identity.api` | New | `record(Long id, String code, String name, RoleLoanType appliesTo, boolean active)`; `record(Long id, String code, String name, RoleLoanType branchType, boolean active, boolean primary)` |
| `UserCreateRequest` | `core.identity.api` | New | `username`, `email`, `phone`, `firstName`, `lastName`, `employeeCode`, `designation`, `@NotEmpty Set<Long> roleIds`, `@NotNull Set<Long> branchIds`, `Long primaryBranchId` (Bean Validation as rules 11–12) |
| `UserUpdateRequest` | `core.identity.api` | New | as create without `username` |
| `UserCreated` | `core.identity.api` | New | `record(UserDetail user, String temporaryPassword)` |
| `DeactivateRequest` | `core.identity.api` | New | `@NotBlank @Size(min=3,max=500) String reason` |
| `UserFormOptions` | `core.identity.api` | New | `record(List<RoleRef> roles /* active only */, List<BranchRef> branches /* active, within the caller's user.edit scope */)` |
| `UserListQuery` | `core.identity.api` | New | `String q`, `Long branchId`, `Long roleId`, `Boolean active`, `int page`, `int size` |
| `UserAdminService` | `core.identity` | New | `page(query)`, `get(id)`, `getForEdit(id)`, `formOptions()`, `create(req)`, `update(id, req)`, `deactivate(id, reason)`, `activate(id)`; `@Transactional`; calls `UserAccessRules` (T-05), `RoleGrantGuard`, `AdminGuard`, `UserAccessChangeGuard` beans, `TemporaryPasswords` and `PasswordEncoder` (T-01), `SessionRevoker` (T-04) after commit |
| `UserScope` | `core.identity` | New | `Specification<User> visible(ScopeFilter)` (rule 20: ALL / BRANCH via `EXISTS user_branch` / OWN = id); `void assertVisible(String code, Long userId)` |
| `UserAccessChangeGuard` | `core.identity` | New | interface (rule 27) |
| `RoleController` | `core.identity.api` | New | section 7 |
| `UserAdminController` | `core.identity.api` | New | section 7 (`/api/users/**` beside T-01's reset and T-04's session handlers, which stay in their controllers) |
| Repository methods | `core.identity.domain` | New | `RoleRepository.findAllWithCounts()`; `UserRoleRepository.findHoldersActive(Long roleId)` → login ids; `UserRoleRepository.lockSystemRoleLinks()`; `UserRepository` as `JpaSpecificationExecutor`; `UserLoginRepository.existsByUsername/Email/PhoneAndIdNot`; `UserBranchRepository.findByUserId` |

Errors: uniqueness → `ConflictException(code)` (T-00, 409); rule violations → `FieldValidationException` (T-01,
400 `VALIDATION_FAILED`, `errors[{field, code, detail}]`); `SYSTEM_ROLE_LOCKED` → `ForbiddenException` (403).

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| Roles list | `features/core/roles/RolesPage.tsx` | new |
| Role form | `features/core/roles/RoleFormPage.tsx` | new; one form, modes `new`, `edit`, `view` |
| Tree picker | `features/core/roles/PermissionTreePicker.tsx` (+ `permissionTree.ts` pure helpers: filter by fit, closure on tick/untick, diff) | new |
| Users list | `features/core/users/UsersPage.tsx` | new |
| User form | `features/core/users/UserFormPage.tsx` | new; modes `new`, `edit`, `view`; view adds `UserSessionsPanel.tsx`, reset-password and deactivate actions |
| Temporary password dialog | `features/core/users/TemporaryPasswordDialog.tsx` | new; shows the value once with a copy button |
| API | `features/core/roles/rolesApi.ts`, `features/core/users/usersApi.ts` | new (RTK Query, T-00 base) |
| Routes | `app/routes.tsx` | section 9 |
| Menu | `app/menu.ts` | + `users`, `roles` in group "Administration" |
| i18n | `shared/i18n/en/{roles,users}.json` (+ `kn` keys as T-00 requires) | new |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/roles` | `role.view` | — | 200 `RoleSummary[]` | 401, 403 |
| GET | `/api/roles/{id}` | `role.view` | — | 200 `RoleDetail` | 401, 403, 404 |
| POST | `/api/roles` | `role.edit` | `RoleCreateRequest` | 201 `RoleDetail` | 400 `VALIDATION_FAILED`; 401; 403; 409 `ROLE_CODE_TAKEN`, `ROLE_NAME_TAKEN` |
| PUT | `/api/roles/{id}` | `role.edit` | `RoleUpdateRequest` | 200 `RoleDetail` | 400; 401; 403 `FORBIDDEN`, `SYSTEM_ROLE_LOCKED`; 404; 409 `ROLE_NAME_TAKEN` |
| POST | `/api/roles/{id}/deactivate` | `role.edit` | — | 200 `RoleDetail` | 400 `LAST_ADMIN`; 401; 403 `SYSTEM_ROLE_LOCKED`; 404 |
| POST | `/api/roles/{id}/activate` | `role.edit` | — | 200 `RoleDetail` | 401; 403 `SYSTEM_ROLE_LOCKED`; 404 |
| GET | `/api/permissions` | `permission.view` (T-03, unchanged) | — | `PermissionNode[]` | 401, 403 |
| GET | `/api/users` | `user.view` (scoped) | `?q=&branchId=&roleId=&active=&page=0&size=20` | 200 page of `UserSummary` (T-00 page shape) | 400; 401; 403 |
| GET | `/api/users/{id}` | `user.view` (scoped) | — | 200 `UserDetail` | 401; 403; 404 |
| GET | `/api/users/{id}/edit` | `user.edit` (scoped) | — | 200 `UserEditView` | 401; 403; 404 |
| GET | `/api/users/form-options` | `user.edit` (scoped) | — | 200 `UserFormOptions` | 401; 403 |
| POST | `/api/users` | `user.edit` (scoped) | `UserCreateRequest` | 201 `UserCreated`, `Cache-Control: no-store` | 400 `VALIDATION_FAILED`; 401; 403; 409 `USERNAME_TAKEN`, `EMAIL_TAKEN`, `PHONE_TAKEN`, `EMPLOYEE_CODE_TAKEN` |
| PUT | `/api/users/{id}` | `user.edit` (scoped) | `UserUpdateRequest` | 200 `UserDetail` | 400 (incl. `OWN_ACCESS_CHANGE`, `LAST_ADMIN`); 401; 403; 404; 409 |
| POST | `/api/users/{id}/deactivate` | `user.deactivate` (scoped) | `DeactivateRequest` | 200 `UserDetail` | 400 `DEACTIVATE_SELF`, `LAST_ADMIN`, guard codes; 401; 403; 404 |
| POST | `/api/users/{id}/activate` | `user.deactivate` (scoped) | — | 200 `UserDetail` | 400 `VALIDATION_FAILED`; 401; 403; 404 |
| POST | `/api/users/{id}/password-reset` | `user.password.reset` (T-01, unchanged) | — | | |
| GET / DELETE | `/api/users/{id}/sessions[/{sessionId}]` | `user.session.view` / `user.session.end` (T-04, unchanged) | | | |

Acting user comes from the security context, never from the payload. `form-options` and `{id}/edit` are mapped
before `{id}` so the literal path wins. No request field is named `loanType`, `scope`, `userId`, `createdBy` or
`workspace` (T-03 I9).

Example `POST /api/users` (made-up data):
```json
{"username":"ravi.m","email":"ravi.m@example.test","phone":"9000000001","firstName":"Ravi","lastName":"M",
 "employeeCode":"EMP-0042","designation":"Field officer","roleIds":[5],"branchIds":[3],"primaryBranchId":3}
```

## 8. Service logic

**`RoleService.create(req)`** (transaction):
1. Normalise: trim name/description; grants → map `code → dataScope ?: ALL`.
2. `violations = RoleRules.checkGrants(appliesTo, codes)` + implicit / parent / scope-applies / duplicate checks
   (rule 6) + `RoleGrantGuard.checkCanGrant(caller, map)`; non-empty → `FieldValidationException`.
3. Insert `roles` (`system_role = 0`, `active = 1`); unique clash → 409 by constraint name.
4. Insert `role_permission` rows; audit `INSERT` (rule 25). Return `get(id)`.

**`RoleService.update(id, req)`** (transaction):
1. Load role `PESSIMISTIC_WRITE`; missing → 404; `system_role = 1` → 403 `SYSTEM_ROLE_LOCKED`.
2. Rule 6 checks on the new set; if `appliesTo` changed also `RoleRules.checkLoanTypeChange` (T-05).
   `RoleGrantGuard.checkCanGrant` is run on **added codes and widened scopes only**, so an admin with less access
   can still remove things or rename.
3. `diff = GrantDiff.of(stored, wanted)`; apply inserts / scope updates / deletes; update fields.
4. Audit `UPDATE` for changed fields, `PERMISSION` if the diff is not empty.
5. If `diff.narrows()` or `appliesTo` narrowed (`BOTH` → one type) → register an after-commit task:
   for each login id in `findHoldersActive(id)` → `SessionRevoker.revokeAll(loginId, ACCESS_CHANGED)`.

**`RoleService.deactivate(id)`**: lock; system → 403; already inactive → return; `AdminGuard` (rule 8); set
`active = 0`; audit; after commit revoke all holders. **`activate(id)`**: lock; system → 403; set `active = 1`;
audit; no revoke.

**`UserAdminService.create(req)`** (transaction):
1. `f = DataScopes.filter("user.edit")`; every id in `branchIds` must satisfy `f.allowsBranch` unless `f.isAll()`
   → else `ForbiddenException`.
2. Normalise username (trim, lower), email (trim, lower), phone (digits).
3. Violations: `UserAccessRules.check(roleIds, branchIds)` + primary branch (rule 14) + single-branch (rule 15) +
   `RoleGrantGuard.checkCanGiveRoles(caller, roleIds)`; non-empty → 400.
4. Uniqueness pre-checks (username, email, phone, employee code) → 409; DB constraint is the backstop (mapped by
   constraint name).
5. `temp = TemporaryPasswords.generate()`; insert `user_login` (hash, `must_reset_password = 1`), `users`,
   `user_role`, `user_branch` (primary flag). Audit `INSERT`. Return `UserCreated(get(id), temp)`.

**`UserAdminService.update(id, req)`** (transaction):
1. `id = 1` or missing → 404. `UserScope.assertVisible("user.edit", id)`; branch-scope check of step 1 above on the
   **new** branch set.
2. Lock the `users` row `PESSIMISTIC_WRITE`. If `id = caller` and (roles or branches differ from stored) →
   `OWN_ACCESS_CHANGE`.
3. If the user is active: rule 13 checks on the new sets; `checkCanGiveRoles(caller, added roles)`;
   `AdminGuard.lockAdminLinks()` then `leavesNoAdmin(id, newRoleIds, true)` → `LAST_ADMIN`.
4. For each removed branch: every `UserAccessChangeGuard.beforeBranchRemoved(id, branchId)`.
5. Uniqueness (`…AndIdNot`) → 409. Save `user_login` (email, phone), `users`, diff `user_role`, `user_branch`.
6. Audit `UPDATE` with changed keys. If roles, branches or email changed → after commit `revokeAll(loginId,
   ACCESS_CHANGED)`.

**`UserAdminService.deactivate(id, reason)`**: 404 checks; `assertVisible("user.deactivate", id)`; caller →
`DEACTIVATE_SELF`; inactive → return current; lock; `AdminGuard.lockAdminLinks()`, `leavesNoAdmin(id, roles,
false)` → `LAST_ADMIN`; every `beforeDeactivate(id)`; set both `active = 0`; audit with reason; after commit
`revokeAll(loginId, DEACTIVATED)`.

**`UserAdminService.activate(id)`**: 404; `assertVisible("user.deactivate", id)`; active → return; rule 13 checks on
stored sets → 400; set both `active = 1`; audit; no revoke (no session exists).

**`UserAdminService.page(query)`**: `f = DataScopes.filter("user.view")`, narrowed by `branchId`
(`ScopeFilter.narrowToBranch`); spec = `UserScope.visible(f)` AND `id <> 1` AND filters; one query for the page,
one batched query for role names and primary branch of the page's users (no N+1).

**Revoke after commit**: `TransactionSynchronization.afterCommit`; a revoke failure is logged at WARN with the
login id and does not undo the save (the 30-second guard of T-04 rule 11 and the 15-minute token cover it).

No stage or loan status values are involved.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `features/core/roles/RolesPage.tsx`, `RoleFormPage.tsx`; `features/core/users/UsersPage.tsx`, `UserFormPage.tsx` |
| Route + required action | `/app/roles` — `role.view`; `/app/roles/new` — `role.edit`; `/app/roles/:id` — `role.view`; `/app/roles/:id/edit` — `role.edit`; `/app/users` — `user.view`; `/app/users/new` — `user.edit`; `/app/users/:id` — `user.view`; `/app/users/:id/edit` — `user.edit` |
| Menu entry | `app/menu.ts`: `users` (`/app/users`, `user.view`) and `roles` (`/app/roles`, `role.view`) in group "Administration" (T-06 later moves them to the server tree) |
| Replaces legacy screens | `F/UserManagementPages/Users/UserManagement.jsx`, `RegisterNewUser.jsx`, `UpdateUser.jsx`, `ViewUser.jsx`; `F/UserManagementPages/Roles/RolesManagement.jsx`, `CreateNewRole.jsx`, `UpdateRole.jsx`, `ViewRole.jsx` (and the `fe-gl` copies) |

Behaviour:
- **Roles list**: table — Name, Code, Applies to (chip), Users, Permissions, Status (Active / Inactive chip), lock
  icon for system roles. "Add role" behind `<Can action="role.edit">`. Row click → view.
- **Role form** (one component; `view` = all inputs read-only, "Edit" button behind `role.edit`, hidden for
  system roles with the hint "System role: holds every permission and cannot be changed"):
  - Fields: Name, Code (create only), Description, Applies to (radio Business / Group / Both), switch "Staff with
    only this role work in one branch".
  - **Permission tree** (`PermissionTreePicker`): from `GET /api/permissions`; hides `account.*`; hides nodes whose
    loan type does not fit "Applies to" (T-05 `fits`), and if "Applies to" is narrowed while such nodes are ticked,
    shows a confirm "N permissions do not fit and will be removed" before unticking them. Expand / collapse per
    node, "Expand all", a search box that filters by label or code.
  - Ticking a node ticks its ancestors; unticking a node unticks its descendants; a parent shows the indeterminate
    state when only some children are ticked. Each ticked node with `scopeApplies` shows a small select Own / Branch
    / All (default Branch); others show nothing (sent as `ALL`).
  - A counter "N permissions selected". Save sends the complete set. Server `errors[]` are listed above the tree,
    and the nodes they name are highlighted.
  - Deactivate / Reactivate buttons (edit mode, not for system roles) with a confirm that says how many active
    users hold the role and that narrowing ends their sessions.
- **Users list**: filter bar (search, branch select, role select, status select). Table — Name, User name,
  Employee code, Designation, Roles (chips), Primary branch, Status, Last login (`dd-MM-yyyy HH:mm`, IST). Paged
  (20). "Add user" behind `<Can action="user.edit">`.
- **User form** (one component):
  - Sections: **Person** (first name, last name, employee code, designation), **Login** (user name — read-only after
    create, email, phone), **Access** (roles multi-select showing "Applies to" per role; branches multi-select from
    form options, grouped by branch type, with a "Primary" radio per selected branch). Hint under branches when the
    selection does not fit the roles' workspaces, mirroring the server code.
  - In edit mode for oneself, the Access section is read-only with the hint "You cannot change your own access".
  - Create success → `TemporaryPasswordDialog` ("Give this password to {name}. It is shown only once. They must
    change it at first login.") with a copy button; closing it goes to the view.
  - **View** extras: status, "Must change password" and "Locked until" chips, last login; buttons "Edit"
    (`user.edit`), "Reset password" (`user.password.reset`, confirm, then the same dialog), "Deactivate" /
    "Reactivate" (`user.deactivate`; deactivate asks for a reason); **Sessions** panel (`user.session.view`) listing
    T-04 `SessionInfo` with "End" per row and "End all sessions" (`user.session.end`).
  - Phone shown masked in view, unmasked in edit (from `/edit`).
- All text through i18n; no literal strings (T-01 lint rule). Errors by problem `code` to translated text.

## 10. Edge cases

- Admin with `user.edit` BRANCH {3} creates a user with branches {3, 4} → 403; with {3} → created; the new user is
  then visible to them.
- Branch manager (BRANCH {3}) opens a user linked to {3, 5} → visible; saves with branches {3, 5} unchanged → allowed
  only if 5 is also theirs (rule 20, all branches of the request) → else 403. They cannot strip branch 5 either
  (Open question 2 notes this trade-off).
- Admin tries to give `ADMIN` to a user while holding only `user.edit` and `user.view` → `ROLE_EXCEEDS_OWN`.
- The only administrator tries to deactivate themself → `DEACTIVATE_SELF`; another admin removes the last admin's
  `ADMIN` role while being a non-system-role holder → `LAST_ADMIN` only if no other administrator remains.
- Two admins each remove the other's `ADMIN` at once (two admins total) → the row lock serialises; the second save
  gets `LAST_ADMIN`.
- Role BOTH → GROUP while 12 active users hold it and it holds a BUSINESS-only code → 400 `PERMISSION_LOAN_TYPE`;
  after removing the code → saved; holders' sessions end (narrowed); a holder with only that role loses the
  Business workspace (T-04 rule 6.6).
- Role granted `role.edit` without `role.view` → `PERMISSION_PARENT_MISSING` for `role.edit`.
- `dataScope: OWN` on `role.view` → `SCOPE_NOT_APPLICABLE`.
- A role is deactivated while it is the only active role of a user → user can no longer log in (T-01 `NO_ACCESS`);
  the user stays active; editing that user then needs another role (`NO_ROLE`).
- Reactivating a user whose only role is now inactive → `ROLE_INACTIVE`, `NO_ROLE`; the admin edits roles first —
  but editing an inactive user skips rule 13 checks, so the admin can fix roles, then reactivate.
- Email changed to one another login uses (any case) → 409 `EMAIL_TAKEN`. Email cleared → NULL, allowed.
- Username `Ravi.M` → stored `ravi.m`; `ravi@x` → 400 `VALIDATION_FAILED` (pattern).
- Single-branch: user with roles {AGENT (single), MANAGER (not single)} and two branches → valid; with {AGENT} only
  and two branches → `SINGLE_BRANCH_ONLY`.
- Primary branch omitted with one branch → that branch primary; branch list emptied → no primary.
- Branch deactivated (T-23) while users link to it → links stay, the branch drops from their claims (T-03 rule 8);
  saving such a user (active) → `BRANCH_OUTSIDE_WORKSPACES` until it is removed.
- `GET /api/users?size=500` → 400 `VALIDATION_FAILED`.
- Two admins edit the same user at once → row lock serialises; the last save wins; both audited (Assumption 5).
- Revoke after commit fails (DB blip) → save kept, WARN logged; T-04 guard cache catches deactivation within 30 s.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `GrantDiffTest` | stored `{a=ALL, b=BRANCH}` → wanted `{a=ALL, b=OWN, c=ALL}` → added `{c}`, scopeChanged `b`, `narrows() = true`; wanted `{a=ALL, b=ALL}` → widens only, `narrows() = false`; removing `a` → narrows |
| U2 | `RoleGrantGuardTest` (mocked resolver) | caller BUSINESS `{x=BRANCH}`, GROUP `{y=ALL}` → may grant `{x=OWN, y=ALL}`; `{x=ALL}` → `GRANT_EXCEEDS_OWN`; `{z=ALL}` → `GRANT_EXCEEDS_OWN`; caller with a system role → anything passes |
| U3 | `RoleGrantChecksTest` | implicit `account.view` → `PERMISSION_IMPLICIT`; child without parent → `PERMISSION_PARENT_MISSING`; OWN on `scope_applies = 0` → `SCOPE_NOT_APPLICABLE`; duplicate → `PERMISSION_DUPLICATE`; all reported together |
| U4 | `UserAdminRulesTest` | primary branch cases of rule 14; single-branch cases of rule 15; `OWN_ACCESS_CHANGE` when caller edits own roles |
| U5 | `UsernameNormaliseTest` | `" Ravi.M "` → `ravi.m`; `ra` → invalid; `ravi@x` → invalid; 61 chars → invalid |

**Backend integration (Testcontainers)**: synthetic users, roles and branches inserted by each test; a 403 per
endpoint for a user without the action comes from T-03's generic I5.

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V8 on an empty DB | — | 5 new rows with parents as section 5; `permission.view` parent `role.view`; three user codes under `user.view`; `ADMIN` holds all 5 with ALL; `roles.single_branch` default 0; duplicate (name, loan_type) and duplicate phone inserts fail; T-03 I1/I2 and T-05 I2 still pass |
| I2 | T-03 I3–I6, I9 over all handlers | — | every new endpoint 401 without token, 403 without its code; no banned field names in the request records |
| I3 | `POST /api/roles` | admin | 201; `role_permission` rows equal the set; one audit row `INSERT` whose after JSON holds the grants (no separate `PERMISSION` row on create) |
| I4 | `POST /api/roles` with `role.edit` but no `role.view` in grants / a GROUP code on a BUSINESS role / `account.view` / OWN on `role.view` | admin | 400 with `PERMISSION_PARENT_MISSING`, `PERMISSION_LOAN_TYPE`, `PERMISSION_IMPLICIT`, `SCOPE_NOT_APPLICABLE` in one `errors` list |
| I5 | `POST /api/roles` same code / same name + type | admin | 409 `ROLE_CODE_TAKEN` / `ROLE_NAME_TAKEN`; same name, other type → 201 |
| I6 | `PUT /api/roles/{ADMIN}` and `/deactivate` | admin | 403 `SYSTEM_ROLE_LOCKED` |
| I7 | `PUT /api/roles/{id}` removing a code; role held by 2 active users with live refresh tokens | admin | 200; `PERMISSION` audit before/after; both holders' refresh rows revoked `ACCESS_CHANGED`, `sessions_valid_after` set |
| I8 | `PUT /api/roles/{id}` only adding a code | admin | 200; holders' sessions untouched |
| I9 | `POST /api/roles` granting a code the caller lacks | caller with `role.view`, `role.edit` only (non-system role) | 400 `GRANT_EXCEEDS_OWN` |
| I10 | `POST /api/users` | admin | 201; `temporaryPassword` 12 chars; `Cache-Control: no-store`; login works with it and returns `mustResetPassword true`; audit `INSERT` with no password and masked phone; no log line contains the password |
| I11 | `POST /api/users` duplicate username / email (other case) / phone / employee code | admin | 409 with each code |
| I12 | `POST /api/users` with a BUSINESS role and a GROUP branch; no role; inactive role | admin | 400 `BRANCH_OUTSIDE_WORKSPACES` / `NO_ROLE` / `ROLE_INACTIVE` |
| I13 | `POST /api/users` with two branches and no primary; only single-branch role with two branches | admin | 400 `PRIMARY_BRANCH_REQUIRED`; `SINGLE_BRANCH_ONLY` |
| I14 | `POST /api/users` with roleIds containing `ADMIN` | caller with only `user.view`, `user.edit` ALL | 400 `ROLE_EXCEEDS_OWN` |
| I15 | `GET /api/users` | `user.view` BRANCH {b1}; users in b1, b2, none | only the b1 user; `branchId=b2` → empty; `GET /api/users/{b2 user}` → 403; user id 1 never listed |
| I16 | `GET /api/users?q=rav&active=true&page=0&size=10` | admin | filters and paging; sorted by first name |
| I17 | `POST /api/users` with branches {b1, b2} | `user.edit` BRANCH {b1} | 403; `{b1}` → 201 |
| I18 | `PUT /api/users/{self}` changing roles | admin | 400 `OWN_ACCESS_CHANGE`; changing only designation → 200 |
| I19 | `PUT /api/users/{id}` changing branches | admin | 200; target's refresh tokens revoked `ACCESS_CHANGED`; name-only change → no revoke |
| I20 | `POST /api/users/{id}/deactivate {reason}` | admin | 200; `users.active` and `user_login.active` 0; tokens revoked `DEACTIVATED`; target's next API call → 401 `SESSION_REVOKED`; audit with reason; repeat → 200, no new audit row |
| I21 | deactivate self; deactivate the only other administrator when caller is non-system | admin; caller with `user.deactivate` only | 400 `DEACTIVATE_SELF`; 400 `LAST_ADMIN` |
| I22 | two parallel `PUT`s removing `ADMIN` from each of the only two administrators | two admins | exactly one 200 and one 400 `LAST_ADMIN` |
| I23 | `UserAccessChangeGuard` test bean returning a violation | admin | deactivate → 400 with that code; removing a branch → 400; adding a branch → 200 |
| I24 | `POST /api/users/{id}/activate` with stored role now inactive | admin | 400 `ROLE_INACTIVE`, `NO_ROLE`; after editing roles → 200; password unchanged |
| I25 | `GET /api/users/form-options` | `user.edit` BRANCH {b1} / admin | branches = {b1} / all active; roles = active only |
| I26 | `GET /api/users/{id}` vs `/edit` | admin | phone masked vs plain |

**Playwright (`frontend/e2e/T-24-roles-users.spec.ts`)**, API mocked with `page.route` as in T-00; synthetic data

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin (all codes) | menu → Roles | list shows mocked roles, lock icon on `ADMIN`; "Add role" visible |
| P2 | admin | Add role → name, code, Applies to Business; tick `user.edit` in the tree | `user.view` ticked automatically; `account.*` absent; GROUP-only mocked node hidden; scope select on `user.view` and `user.edit` defaults to Branch; Save → POST body has complete `grants` with `dataScope` |
| P3 | admin | in the form untick `user.view` | `user.edit`, `user.deactivate` unticked too |
| P4 | admin | Applies to Both → Business with a GROUP node ticked | confirm "1 permission does not fit…"; after OK the node is gone from the body |
| P5 | admin | save, mock 400 with `PERMISSION_PARENT_MISSING` on `role.edit` | error list above the tree; `role.edit` node highlighted |
| P6 | admin | open `ADMIN` | read-only, no Edit, system-role hint |
| P7 | user with `role.view` only | open a role | read-only; no Edit or Add buttons |
| P8 | admin | Users → filter by branch and search "rav" | request query has `branchId` and `q`; table shows the mocked page; pager works |
| P9 | admin | Add user → fill, pick 2 branches without primary | Save blocked client-side with "Choose a primary branch"; pick primary → POST body; temporary password dialog shows the mocked value once; close → view page |
| P10 | admin | open self in edit | Access section read-only with the hint |
| P11 | admin | view a user → Deactivate → reason → confirm | POST body `{reason}`; status chip Inactive; mock 400 `LAST_ADMIN` → translated message |
| P12 | admin | view → Sessions panel → End all | DELETE `/api/users/{id}/sessions`; list refreshed |
| P13 | admin | view → Reset password | POST `/password-reset`; dialog shows the returned password |
| P14 | user without `user.view` | open `/app/users` | `/unauthorized`; no "Users" menu entry |

**Manual**: none.

## 12. Rollback

Code: revert the PR.

DB (Flyway has no undo; run by hand, then delete the V8 row from `flyway_schema_history`):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('role.edit', 'user.edit', 'user.deactivate', 'role.view', 'user.view');
UPDATE sn_core.permission SET parent_id = NULL
 WHERE code IN ('permission.view', 'user.password.reset', 'user.session.view', 'user.session.end');
DELETE FROM sn_core.permission WHERE code IN ('role.edit', 'user.edit', 'user.deactivate');
DELETE FROM sn_core.permission WHERE code IN ('role.view', 'user.view');
ALTER TABLE sn_core.user_login DROP INDEX uk_user_login_phone;
ALTER TABLE sn_core.roles DROP INDEX uk_roles_name_type, DROP COLUMN single_branch;
```
Data impact: roles, users and links created through the screens stay (they are ordinary rows); grants of the five
codes to non-admin roles are lost. Reverting the code also restores the parent-less constants.

## 13. Docs to update (docs-sync)

- [x] `docs/base/database.md`: `roles.single_branch`, `uk_roles_name_type`, `uk_user_login_phone`; the 5 codes and the new parents _(pending merge)_
- [x] `docs/base/api.md`: `/api/roles/**`, `/api/users/**` (section 7) _(pending merge)_
- [x] `docs/base/screens.md`: Roles list and form with tree picker; Users list and form; temporary password dialog; sessions panel _(pending merge)_
- [x] `docs/architecture.md` §8: picker rules (parent closure, fit, no escalation, implicit codes hidden); "at least one administrator"; narrowing ends holders' sessions _(pending merge)_
- [x] `docs/base/features.md`: A4, A7, A12 rows → T-24 _(pending merge)_
- [ ] `docs/features/T-04-session-refresh-revoke/spec.md`, `T-03`: note Open questions answered by T-24
- [x] `docs/KNOWN_GAPS.md`: "Agent cannot leave a branch while holding its loans (G-35) — hook in T-24, rule in T-36" _(pending merge)_

## 14. Assumptions

1. **T-03, T-01 (and T-00, T-07, T-04, T-05) are APPROVED and on `main` as specs, not built.** The owner confirmed on
   2026-12-04 that this is enough to write the spec. `/build T-24` must not start until they are merged to
   `develop`; re-check class, column and endpoint names against the merged code first.
2. **Migration V8** follows T-05's V7. Renumber at build time if the order changes.
3. **Branches are read, not managed.** The branch list for the form comes from `sn_core.branch` through
   `GET /api/users/form-options`. Until T-23 lands, branches exist only through migrations or SQL; the user form
   works with whatever is there.
4. **No deletes.** Roles and users are deactivated, never deleted (history, audit, loan references).
5. **Last save wins** on concurrent edits (row lock, both audited). No version column; can be added if it proves a
   problem.
6. **`users.address` is not carried** (T-07 has no column and no screen needs it).
7. **Username is chosen by the admin and fixed**; T-46 sets it for migrated staff (T-01 Open question 3).
8. **Default scope on the picker is Branch** for scoped codes, the safe middle; the admin changes it per item.
9. **The menu stays static** (`app/menu.ts`) until T-06.

## 15. Open questions

Approved by the owner on 2026-12-04 without changes, so each question below is taken as answered with its suggestion.

1. **No escalation (rule 22).** An admin can grant only permissions and scopes they hold themselves, and can give a
   user only roles within their own access. Suggestion: yes. Without it, anyone with `role.edit` can make
   themselves an administrator.
2. **Branch managers managing their own staff (rule 20).** `user.view` / `user.edit` / `user.deactivate` carry a
   scope, so a role can be given "Branch" and manage only staff of its branches (and only into its branches).
   Suggestion: yes, as designed; by default only `ADMIN` holds the codes, so nothing changes until an admin grants
   them. Alternative: no scope (admins only), which is simpler.
3. **When role changes reach holders (rule 9; T-04 Open question 3).** Suggestion: narrowing ends holders' sessions
   at once; widening applies at the next refresh (≤ 15 minutes). Alternative: end sessions on every change.
4. **Single-branch rule as a role flag (rule 15).** Legacy hard-codes "agent belongs to one branch". Suggestion:
   `roles.single_branch` set on the role form; the copied legacy agent role gets 1. Alternative: drop the rule.
5. **Phone unique across all logins.** Legacy is unique per loan type; with one person per login (decision 4), a
   phone shared by two **different** people is a data problem. Suggestion: unique, with T-46 listing clashes for a
   manual fix.
6. **Can an admin change their own roles or branches?** Suggestion: no (`OWN_ACCESS_CHANGE`); another admin does it.
