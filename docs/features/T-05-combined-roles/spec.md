# T-05 — Combined roles for staff in both loan types

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A7) — `docs/order-of-work.md` |
| Loan type | Both (roles and users in `sn_core`) |
| Branch | `feature/T-05-combined-roles` (from `develop`) |
| PR | [#35](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/35), merged 2026-12-10 |
| Depends on | T-01 (spec APPROVED and on `main`; code not yet merged, Assumption 1); T-03, T-04, T-07, T-00 (same); decision 5 DECIDED |
| Approved by / date | Owner, 2026-12-04 (approved before T-00, T-07, T-03, T-01 and T-04 code merged; build waits for all five) |

## 1. Requirement

Some staff work in both business loans and group loans. In the legacy app such a person has **two accounts**, one
per loan type, each with its own roles. After login they pick **one** role and work with only that role's actions.

Decision 5 (2026-12-03): **a role has a loan type (BUSINESS, GROUP or BOTH); a user holds any mix; the workspace
pick shows the matching ones.** T-01 and T-03 already build the core of this: workspaces are the union of the loan
types of the person's active roles (T-01 rule 6), and grants for a workspace combine all matching roles with the
widest scope (T-03 rule 7). This ticket adds what is still missing so a combined set of roles stays consistent and is
easy to use:

1. **Role and permission must fit.** A BUSINESS role cannot hold a GROUP-only permission and the other way round. A
   role's loan type cannot change in a way that leaves it holding permissions that no longer fit. These rules are a
   service that the Roles screen (T-24) calls on save, plus a test that checks every seeded grant.
2. **User assignment must fit.** An active user holds at least one active role, and each branch assigned to a user
   must belong to one of the user's workspaces. A service that the Users screen (T-24) calls on save.
3. **Default workspace.** A person with two workspaces can choose one to start in, so they skip the workspace page
   at every login. They can still switch at any time. Uses the `users.default_workspace` column from T-07 (T-01
   Assumption 9 left it for this ticket).
4. **The workspace page shows the roles** that open each workspace ("Business — as Branch manager"), and My account
   lists roles by workspace.
5. **Input for the staff migration (T-46):** how two legacy accounts of one person become one person with the roles
   of both.

Users: staff who work in both loan types (default workspace, workspace page); administrators (through the T-24
screens that call the rules).

Not in this ticket: the Roles and Users screens and their endpoints (T-24), ending sessions when roles change (T-24
calls T-04), the menu (T-06), the staff data copy itself (T-46).

## 2. Business rules

**Roles and permissions**

1. **Fit between a role and a permission.** `fits(roleLoanType, permissionLoanType)`:
   - role `BOTH` → any permission;
   - role `BUSINESS` → permissions `BUSINESS` or `BOTH`;
   - role `GROUP` → permissions `GROUP` or `BOTH`.
   A grant that does not fit is refused with code `PERMISSION_LOAN_TYPE` (one entry per permission code); a code
   that is not in the catalogue with `PERMISSION_UNKNOWN`.
   (T-03 rule 7 already ignores such a grant at resolve time. This rule stops it being saved.)
2. **Changing a role's loan type.** `checkLoanTypeChange(roleId, newLoanType)` refuses the change when:
   - the role has `system_role = 1` → `SYSTEM_ROLE_LOCKED` (ADMIN stays BOTH, T-03 rule 14);
   - the role holds permissions that would not fit the new type → `PERMISSION_LOAN_TYPE` for each such code.
   Users holding the role are **not** a reason to refuse. Their workspaces change with the role; T-04 rule 6.6 ends
   a session whose workspace is gone at the next refresh.
3. **Seeded grants fit.** Every `sn_core.role_permission` row written by a migration satisfies rule 1. Test I2
   checks every row after Flyway, so a later migration that seeds a wrong grant fails the build.

**Users**

4. **Assignment check.** `UserAccessRules.check(Set<Long> roleIds, Set<Long> branchIds)` returns a list of
   violations (empty = valid):
   - an unknown role id or a role with `active = 0` → `ROLE_INACTIVE` (field `roleIds`, the id in the message);
   - no role left after that → `NO_ROLE` (field `roleIds`);
   - an unknown branch, an inactive branch, or a branch whose `loan_type` is not `BOTH` and is not one of the
     workspaces those roles give (T-01 rule 6) → `BRANCH_OUTSIDE_WORKSPACES` (field `branchIds`).
   T-24 calls it before saving a user that is active; a user being deactivated is not checked.
5. **No role is ever chosen at login.** All active roles of the workspace combine (T-03 rule 7). There is no
   "current role" anywhere in the token, the session or the frontend state.

**Default workspace**

6. **Stored value.** `users.default_workspace` is `NULL`, `BUSINESS` or `GROUP` (CHECK in the migration). `NULL`
   means "ask each time".
7. **Effective default.** `effectiveDefault(user)` = `default_workspace` when it is in `Workspaces.of(user)` and the
   person has **two** workspaces; otherwise `NULL`. A stored value that no longer fits is ignored, not cleared, so
   it works again if the role comes back.
8. **Login uses it.** T-01 `SessionService.open(userId)` changes for a person with two workspaces: effective default
   set → `pick(userId, default)` (stage `FULL`, T-04 starts the session with that workspace); else stage `WS` as
   today. The same applies after a password change out of `PWD` (T-01 rule 14 calls `open`). A refresh (T-04 rule
   6.7) keeps the session's stored workspace and does not look at the default.
9. **Setting it.** `PUT /api/auth/default-workspace {choice}` with `choice` = `BUSINESS`, `GROUP` or `null`:
   - stage `PWD` → 403 (the token has no `account.workspace.pick`);
   - `choice` not null and not in `Workspaces.of(user)` → `403 WORKSPACE_NOT_ALLOWED`;
   - else save, write an `audit_log` row (`sn_core`, `users`, user id, `UPDATE`, before `{defaultWorkspace}`, after
     `{defaultWorkspace}`, reason `"own default workspace"`) and return the caller's `ProfileView`. Saving the same
     value again writes nothing and still returns 200.
   The token is not changed: the current workspace stays as it is. The field is `choice`, not `workspace`, because
   T-03 rule 12 bans that name.
10. **Switching does not change the default.** `POST /api/auth/workspace` (T-01 rule 12) never writes
    `default_workspace`; only rule 9 does.

**What the person sees**

11. **Roles per workspace.** `SessionUser` (T-01) gains `workspaceRoles`: for each workspace in `workspaces`, the
    names of the active roles that give it, sorted by name. A `BOTH` role is listed under both. It also gains
    `defaultWorkspace` (the effective default, rule 7). `ProfileView` gains `defaultWorkspace` (effective).
12. **No new permission code.** Rule 9's endpoint is guarded by `account.workspace.pick` (T-01 rule 9, implicit in
    stages `WS` and `FULL`): choosing where to start is part of choosing a workspace.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`; `F` = `fe-main/src`. `be-gl` has the same
`UsersServiceImpl` (checked byte for byte at the pinned commits).

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Every user row has one loan type, so a person in both loan types has two accounts | `J/model/Users.java:34-35` | No → one person (decision 4, T-01) |
| 2 | Roles are unique on (name, loan type); each role belongs to exactly one loan type | `J/model/Roles.java:7,20-21` | Changed: `code` unique; loan type BUSINESS, GROUP or BOTH (decision 5) |
| 3 | The user–role link carries its own loan type | `J/model/UserRoleMapping.java:16-17` | No → the role's loan type decides (T-07 `user_role`) |
| 4 | A role can be given to a user only when its loan type equals the user's loan type (taken from a header) | `J/serviceimpl/UsersServiceImpl.java:83-91` (create), `:196-201` (update) | Changed: any mix of roles; branches must fit the roles' workspaces (rule 4) |
| 5 | A user can be registered with no roles at all | `J/serviceimpl/UsersServiceImpl.java:80-82` | No → an active user needs one active role (rule 4, `NO_ROLE`) |
| 6 | A role's actions are stored with the role's loan type taken from the header; nothing checks the action's own loan type | `J/serviceimpl/RolesServiceImpl.java:36-46` | Changed: the permission must fit the role (rule 1) |
| 7 | Each loan type gets its own admin, manager and agent roles at start-up | `J/config/AdminInitializer.java:47-52` | No → one `ADMIN` role, BOTH (T-03); others are data (T-46, T-24) |
| 8 | The role list on the user form is fetched with the loan type from a header | `F/UserManagementPages/Users/UpdateUser.jsx:72-77` | No → T-24 lists all roles with their loan type |
| 9 | After login the person picks **one** role; the actions are those of that role only, fetched with the role name in a header | `F/pages/SelectRoleWeb.jsx:95-99`; `F/redux/slices/appSlice.js:34-38`; `J/controller/AuthController.java:188-223` | No → no role pick; all roles of the workspace combine (rule 5) |
| 10 | There is no remembered loan type or role between logins | `F/components/Auth/LoginForm.jsx:32-34` (radio has no saved value) | Changed: optional default workspace (rules 6–9) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Two accounts for a person in both loan types | One person; roles of any loan type | Decision 5; features A9 |
| 2 | Pick one role after login; only its actions | No role pick; all active roles of the workspace combine, widest scope wins | Decision 5; T-03 rule 7 |
| 3 | Role in exactly one loan type | Role BUSINESS, GROUP or BOTH | Decision 5 |
| 4 | Any action can be stored on any role | The permission's loan type must fit the role's | Rule 1; avoids grants that silently do nothing |
| 5 | Users without roles allowed | An active user needs at least one active role | Rule 4; such a user cannot log in anyway (T-01 rule 5) |
| 6 | Loan type picked at every login | Optional default workspace; switch any time | Fewer clicks for staff in both loan types; T-07 column |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.users` | Changed (check) | CHECK on `default_workspace` (NULL, BUSINESS, GROUP). Column already exists (T-07) |

No new tables, columns or permission rows (rule 12). `roles.loan_type` and `permission.loan_type` already have
CHECKs (T-03).

Version: T-00 = V1, T-07 = V2, T-32 = V3, T-03 = V4, T-01 = V5, T-04 = V6 (all approved, none built), so this
ticket is **V8** (T-04 took V7 after approval). Confirm by listing `backend/src/main/resources/db/migration/` at build time and renumber if needed
(Assumption 2).

```sql
-- backend/src/main/resources/db/migration/V8__T-05_default_workspace_check.sql
-- T-05: users.default_workspace is NULL (ask each time), BUSINESS or GROUP. No data change.

ALTER TABLE sn_core.users
    ADD CONSTRAINT ck_users_default_workspace
        CHECK (default_workspace IS NULL OR default_workspace IN ('BUSINESS', 'GROUP'));
```

**Action seeds**: none. The new endpoint uses T-01's `account.workspace.pick`.

**Data from legacy** (input for T-46; nothing is copied here):

| Legacy | New | Check |
|---|---|---|
| `roles` (name, loan_type) | one `roles` row per legacy (name, loan_type): `code` = upper-cased name with `_` for spaces and hyphens, plus `_GL` for group roles (`MANAGER`, `MANAGER_GL`); `loan_type` = BUSINESS or GROUP; never BOTH (Open question 2). Legacy `admin` of both loan types → the seeded `ADMIN` | count of legacy roles = new roles + 2 (the two admins) |
| `role_action_mapping` | `role_permission` mapped by hand (T-03 §5); every mapped row must pass rule 1 | `RoleRules` run over the copied rows: zero violations |
| `user_role_mapping` of both accounts of one person | `user_role` rows of the one merged person (T-01 §5 merge by email, else phone) | per person: legacy mapping count (both accounts) = new `user_role` count |
| `user_branch_mapping` | `user_branch`; every row must pass rule 4 | `UserAccessRules` run over every copied active user: zero violations, or listed for a manual fix before the switch |
| — | `users.default_workspace` = NULL for everyone | — |

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `RoleRules` | `core.identity` | New | `static boolean fits(RoleLoanType role, RoleLoanType permission)` (rule 1); `List<RuleViolation> checkGrants(RoleLoanType role, Set<String> codes)`; `List<RuleViolation> checkLoanTypeChange(Long roleId, RoleLoanType next)` (rule 2), `@Transactional(readOnly = true)` |
| `UserAccessRules` | `core.identity` | New | `List<RuleViolation> check(Set<Long> roleIds, Set<Long> branchIds)` (rule 4), read-only transaction |
| `RuleViolation` | `common.error` | New, if T-00/T-01 have no such type | `record(String field, String code, String detail)`; T-24 turns a non-empty list into T-01's `FieldValidationException` (400 `VALIDATION_FAILED`) |
| `Workspaces` | `core.auth` | Changed (T-01) | + `Map<LoanType, List<String>> rolesByWorkspace(Long userId)` (rule 11, ordered BUSINESS, GROUP; names sorted); + `LoanType effectiveDefault(Long userId)` (rule 7). `of(userId)` = key set of `rolesByWorkspace` |
| `SessionService` | `core.auth` | Changed (T-01) | `open(userId)` uses the effective default (rule 8) |
| `DefaultWorkspaceService` | `core.auth` | New | `ProfileView set(CurrentUser u, LoanType choice /* nullable */)` (rule 9), transaction |
| `SessionUser` | `core.auth.api` | Changed (T-01) | + `LoanType defaultWorkspace` (nullable), + `Map<LoanType, List<String>> workspaceRoles` |
| `ProfileView` | `core.auth.api` | Changed (T-01) | + `LoanType defaultWorkspace` (nullable) |
| `DefaultWorkspaceRequest` | `core.auth.api` | New | `record(LoanType choice)` — null allowed |
| `AuthController` | `core.auth.api` | Changed (T-01) | + `PUT /api/auth/default-workspace` |
| `User` entity | `core.identity.domain` | Changed (T-07) | `defaultWorkspace` mapped as `LoanType` enum string, if T-07 mapped it as `String` |
| Repository methods | `core.identity.domain` | New | `UserRoleRepository.findActiveRoleRefs(Long userId)` → `(code, name, loanType)` of active roles; `RolePermissionRepository.findPermissionLoanTypes(Long roleId)` → `(code, loanType)`; `RoleRepository.findAllByIdIn(Set<Long>)`; `BranchRepository.findAllByIdIn(Set<Long>)` |

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| `Session` | `shared/api/types.ts` | `user` gains `defaultWorkspace: LoanType \| null` and `workspaceRoles: Partial<Record<LoanType, string[]>>` |
| `authApi` | `features/core/auth/authApi.ts` | + `setDefaultWorkspace(choice: LoanType \| null)` → `ProfileView` |
| `SelectWorkspacePage` | `features/core/auth/SelectWorkspacePage.tsx` | each card lists `workspaceRoles[ws]` ("As: …"); checkbox "Always start here" |
| `AccountPage` | `features/core/account/AccountPage.tsx` | roles grouped by workspace; "Start in" select (Ask each time / Business / Group) when two workspaces |
| i18n | `shared/i18n/en/{auth,account}.json` (+ `kn` keys as T-00 requires) | new strings |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| PUT | `/api/auth/default-workspace` | `account.workspace.pick` | `DefaultWorkspaceRequest` | 200 `ProfileView` | 400 `VALIDATION_FAILED` (bad enum); 401; 403 `FORBIDDEN` (stage PWD), `WORKSPACE_NOT_ALLOWED` |
| POST | `/api/auth/login`, `/api/auth/workspace`, `/api/auth/password`, `/api/auth/refresh` | unchanged (T-01, T-04) | unchanged | `SessionView` with the new `user` fields | unchanged |
| GET | `/api/auth/me` | unchanged | — | `ProfileView` with `defaultWorkspace` | unchanged |

Acting user comes from the security context, never from the payload. Example `SessionView.user` (made-up data):

```json
{"id":7,"username":"asha.k","displayName":"Asha K","workspaces":["BUSINESS","GROUP"],"branchIds":[3],
 "defaultWorkspace":"GROUP",
 "workspaceRoles":{"BUSINESS":["Branch manager"],"GROUP":["Branch manager","Group field officer"]}}
```
(Here "Branch manager" is a BOTH role.)

## 8. Service logic

**`RoleRules.checkGrants(role, codes)`**: load `(code, loan_type)` of the codes; unknown code →
`PERMISSION_UNKNOWN`; each code where `!fits(role, loanType)` → `PERMISSION_LOAN_TYPE`. Order: by code.

**`RoleRules.checkLoanTypeChange(roleId, next)`**: role missing → `IllegalArgumentException` (the caller 404s
first). `system_role = 1` and `next != loan_type` → `[SYSTEM_ROLE_LOCKED]`. Else `checkGrants(next, held codes)`.

**`UserAccessRules.check(roleIds, branchIds)`**:
1. `roles = findAllByIdIn(roleIds)`; each id not found or `active = 0` → `ROLE_INACTIVE`.
2. `ws` = union of the active roles' loan types (BOTH → BUSINESS, GROUP). Empty → `NO_ROLE`, and skip step 3.
3. `branches = findAllByIdIn(branchIds)`; each id not found, `active = 0`, or `loan_type != BOTH` and `loan_type ∉
   ws` → `BRANCH_OUTSIDE_WORKSPACES`.

**`Workspaces.effectiveDefault(userId)`**: `w = of(userId)`; `d = users.default_workspace`; return `w.size() == 2
&& d != null ? d : null` (with two workspaces `d` is always in `w`).

**`SessionService.open(userId)`** (T-01 §8, changed step): `must_reset_password = 1` → `PWD` as before. Else
`w = Workspaces.of(userId)`: none → `NoAccessException`; one → `pick(w[0])`; two → `d = effectiveDefault`; `d !=
null` → `pick(d)`; else stage `WS`. `SessionUser` is filled from `rolesByWorkspace` and `effectiveDefault` for every
stage except `PWD` (empty map, null).

**`DefaultWorkspaceService.set(u, choice)`** (transaction): `user = users by u.userId()` with
`PESSIMISTIC_WRITE`; `choice != null && choice ∉ Workspaces.of(u.userId())` → `ForbiddenException
("WORKSPACE_NOT_ALLOWED")`; equal to stored → return `ProfileService.me(u)`; else save, `AuditLogService.record`
(rule 9), return `ProfileService.me(u)`.

No stage or loan status values are involved.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `features/core/auth/SelectWorkspacePage.tsx` (changed), `features/core/account/AccountPage.tsx` (changed) |
| Route + required action | `/select-workspace`: logged in (unchanged). `/app/account`: `account.view` (unchanged) |
| Menu entry | none new; the user menu's "Switch workspace" (T-01) stays |
| Replaces legacy screens | `pages/SelectRole.jsx`, `SelectRoleWeb.jsx`, `SelectRoleNative.jsx` (role pick removed; workspace page lists the roles instead) |

Behaviour:
- **Workspace page**: one card per workspace (as T-01), with a line "As: {role names joined by comma}". Below the
  cards a checkbox "Always start here", unticked, or ticked when `defaultWorkspace` is set. Pick a card: call
  `POST /api/auth/workspace {choice}`; then, if the checkbox changed, call `PUT /api/auth/default-workspace` with
  `{choice}` (ticked) or `{choice: null}` (unticked). A failure of the second call shows a snackbar ("Could not save
  your start workspace") and the person still goes in.
- **My account**: the roles list is grouped under "Business" and "Group" headings (a BOTH role appears under both).
  With two workspaces, a "Start in" select with "Ask each time", "Business", "Group", saved on change; success shows
  a snackbar and replaces the profile with the response. With one workspace the select is hidden.
- All text through i18n; no literal strings (T-01 lint rule).

## 10. Edge cases

- Default GROUP, then the person's only GROUP role is deactivated → one workspace left → login goes straight into
  BUSINESS; `default_workspace` stays GROUP in the DB; `ProfileView.defaultWorkspace` = null. GROUP role restored →
  login goes into GROUP again.
- Default set, person in a GROUP session; the default is changed to BUSINESS → the current session stays GROUP; the
  next login starts in BUSINESS.
- `PUT {"choice":"BOTH"}` → 400 `VALIDATION_FAILED` (not a `LoanType`). `PUT {}` → treated as `choice: null`.
- One-workspace person sets a default equal to their workspace → saved, harmless; effective default stays null.
- Person with a BOTH role only → two workspaces; both cards list that role.
- Role and permission both BOTH → fits. BUSINESS role with a BOTH permission → fits.
- Role BOTH → BUSINESS while it holds `home.view` (BOTH) and a GROUP-only code → one `PERMISSION_LOAN_TYPE` for
  the GROUP code.
- `ADMIN` role change to anything but BOTH → `SYSTEM_ROLE_LOCKED`; "change" to BOTH (same) → no violation.
- User with roles BUSINESS only and a BOTH branch → valid; with a GROUP branch → `BRANCH_OUTSIDE_WORKSPACES`.
- User with an inactive role and an active one → `ROLE_INACTIVE` only; with only inactive roles → `ROLE_INACTIVE` and
  `NO_ROLE`.
- Two parallel `PUT` calls for one person → row lock serialises them; the last one wins; two audit rows at most.
- A session started on the default before T-04 stored the workspace → not possible: T-04 stores the workspace of
  every `FULL` session it starts.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `RoleRulesTest.fits` | all 9 pairs: BOTH role → all true; BUSINESS role → BUSINESS, BOTH true, GROUP false; GROUP role → mirror |
| U2 | `RoleRulesTest.checkLoanTypeChange` (mocked repos) | system role BOTH → BUSINESS → `[SYSTEM_ROLE_LOCKED]`; non-system BOTH → BUSINESS holding a GROUP code → one `PERMISSION_LOAN_TYPE` naming it; holding only BOTH codes → empty |
| U3 | `UserAccessRulesTest` (mocked repos) | the cases of section 10 (BOTH branch ok, GROUP branch refused, inactive role, only inactive roles, unknown branch id) |
| U4 | `WorkspacesTest` | roles `[BOTH "Branch manager", GROUP "Field officer"]` → `{BUSINESS:[Branch manager], GROUP:[Branch manager, Field officer]}`; effective default: two workspaces + GROUP → GROUP; one workspace + GROUP → null; null → null |
| U5 | `SessionServiceTest.open` (mocks) | two workspaces + default GROUP → `pick(GROUP)` called, stage FULL; no default → WS; must reset → PWD (default ignored) |

**Backend integration (Testcontainers)**: users, roles, branches are made-up rows inserted by each test.

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V8 on an empty DB | — | `UPDATE users SET default_workspace = 'BOTH'` fails on the CHECK; NULL, BUSINESS, GROUP accepted; T-03 I1/I2 and T-01 I1 still pass |
| I2 | `RoleGrantConsistencyIntegrationTest` | — | every `role_permission` row joined to `roles` and `permission` satisfies `RoleRules.fits`; stays as a guard for later migrations |
| I3 | `POST /api/auth/login` | person with a BOTH and a GROUP role, `default_workspace = GROUP` | 200, `workspace GROUP`, stage FULL; `user.defaultWorkspace GROUP`; `workspaceRoles` as U4; T-04 `refresh_token.workspace = GROUP` |
| I4 | login | same person, `default_workspace = NULL` | `workspace null`, stage WS, `workspaceRoles` filled |
| I5 | login | person with BUSINESS roles only, `default_workspace = GROUP` | `workspace BUSINESS`; `defaultWorkspace null` |
| I6 | `PUT /api/auth/default-workspace {"choice":"BUSINESS"}` | WS token, two workspaces | 200 `ProfileView.defaultWorkspace BUSINESS`; DB updated; one `audit_log` row `UPDATE` on `users` with before/after; same call again → 200, no new audit row; `{"choice":null}` → stored NULL |
| I7 | `PUT … {"choice":"GROUP"}` | BUSINESS-only person | 403 `WORKSPACE_NOT_ALLOWED`; DB unchanged |
| I8 | `PUT …` | PWD token; no token | 403 `FORBIDDEN`; 401 `UNAUTHENTICATED` |
| I9 | `PUT … {"choice":"BOTH"}` | FULL token | 400 `VALIDATION_FAILED` |
| I10 | `POST /api/auth/password` out of PWD | two workspaces, default BUSINESS | 200 FULL session in BUSINESS |
| I11 | `POST /api/auth/workspace {choice: BUSINESS}` | FULL in GROUP, default GROUP | 200 BUSINESS; `default_workspace` still GROUP |
| I12 | `UserAccessRulesIntegrationTest` | — | DB rows: BUSINESS role + GROUP branch → `BRANCH_OUTSIDE_WORKSPACES`; inactive branch → same; BOTH role + GROUP branch → valid |
| I13 | `RoleRulesIntegrationTest` (test code `test.group_only`, loan type GROUP, inserted and removed by the test) | — | non-system BOTH role holding `home.view` and `test.group_only` → change to BUSINESS → one `PERMISSION_LOAN_TYPE` for `test.group_only`; change to GROUP → none; `ADMIN` → GROUP → `SYSTEM_ROLE_LOCKED`; `checkGrants(BUSINESS, {"no.such"})` → `PERMISSION_UNKNOWN` |
| I14 | T-03 I3–I6 and I9 over all handlers | — | the new endpoint answers 401 without a token, 403 without `account.workspace.pick`; `DefaultWorkspaceRequest` has no banned field name |

**Playwright (`frontend/e2e/T-05-combined-roles.spec.ts`)**, API mocked with `page.route` as in T-00

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | two workspaces, WS session | open `/select-workspace` | both cards show "As: …" with the mocked role names; checkbox unticked |
| P2 | same | tick "Always start here", pick Group | `POST /api/auth/workspace` body `{"choice":"GROUP"}`, then `PUT /api/auth/default-workspace` body `{"choice":"GROUP"}`; lands in the app |
| P3 | same, PUT mocked 500 | tick, pick Business | snackbar "Could not save…"; still lands in the app |
| P4 | FULL, two workspaces | My account → Start in → "Ask each time" | `PUT` body `{"choice":null}`; snackbar; roles grouped under Business and Group headings |
| P5 | FULL, one workspace | My account | no "Start in" select |
| P6 | login mocked with a FULL session (default used) | log in | lands on the landing page without `/select-workspace`; user menu still shows "Switch workspace" |

**Manual**: none.

## 12. Rollback

Code: revert the PR.

DB (Flyway has no undo; run by hand, then delete the V8 row from `flyway_schema_history`):
```sql
ALTER TABLE sn_core.users DROP CHECK ck_users_default_workspace;
```
Data impact: stored `default_workspace` values stay and are unused (T-01 ignores the column).

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md`: `ck_users_default_workspace`; meaning of `default_workspace` (rules 6–7)
- [ ] `docs/base/api.md`: `PUT /api/auth/default-workspace`; `SessionUser.defaultWorkspace`, `workspaceRoles`; `ProfileView.defaultWorkspace`
- [ ] `docs/base/screens.md`: workspace page (roles, "Always start here"); My account ("Start in", roles by workspace)
- [ ] `docs/architecture.md` §8 Roles row: role/permission fit rule; default workspace
- [ ] `docs/features/T-01-login-workspace/spec.md` note: Assumption 9 superseded (default workspace used by T-05)
- [ ] T-24 spec (when written): calls `RoleRules` on role save and `UserAccessRules` on user save
- [ ] `docs/KNOWN_GAPS.md`: none expected

## 14. Assumptions

1. **T-01 (and T-00, T-07, T-03, T-04) are APPROVED and on `main` as specs, not built.** The owner confirmed on
   2026-12-04 that this is enough to write the spec. `/build T-05` must not start until they are merged to
   `develop`; re-check class, column and endpoint names against the merged code first.
2. **Migration V8** follows T-04's V7. Renumber at build time if the order changes.
3. **No admin screen or endpoint here.** `RoleRules` and `UserAccessRules` are services with tests; T-24's Roles and
   Users endpoints call them on save. Until T-24, roles and user roles change only through migrations and T-46.
4. **The default workspace is an explicit choice**, not the last workspace used (Open question 1).
5. **No new permission code**: setting the default rides on `account.workspace.pick` (rule 12).
6. **A stored default that no longer fits is ignored, not cleared** (rule 7).
7. **Legacy roles are copied one per (name, loan type), never merged into BOTH** (Open question 2); the two legacy
   admin roles map to `ADMIN`.
8. **An active user must hold an active role** (rule 4). A person who should not work for a while is deactivated
   instead (Open question 3).

## 15. Open questions

All answered by the owner on 2026-12-04, each with the suggestion:

1. **Default workspace: explicit or last used?** **Answered: explicit choice** ("Always start here" / "Start in");
   switching never changes it (rules 9–10, Assumption 4).
2. **Merge same-name legacy roles into one BOTH role at migration?** **Answered: no, keep separate** (e.g.
   `MANAGER` and `MANAGER_GL`); the admin can build BOTH roles later on the Roles screen (Assumption 7, §5).
3. **User with no role** (e.g. on leave)? **Answered: not allowed; deactivate instead** (rule 4 `NO_ROLE`,
   Assumption 8).
