# T-03 — Permission catalogue, check on every endpoint, data scope

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A4) — `docs/order-of-work.md` |
| Loan type | Both (catalogue and grants in `sn_core`) |
| Branch | `feature/T-03-permission-catalogue` (from `develop`) |
| PR | [#26](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/26) — merged to `develop` and `main` 2026-12-08 after owner review (side branch by Sayeed; 0 LARGE, 7 SMALL fixed in the session) |
| Depends on | T-07 (APPROVED, **not MERGED** — Assumption 1), T-00 (APPROVED, not MERGED); no decision needed. T-02 is folded in |
| Approved by / date | Owner, 2026-12-04 (approved before T-00 and T-07 merged; build waits for both) |

## 1. Requirement

Every action a person can take in the app has to be granted to them, and every list they see has to contain only
the records they are allowed to see. In the legacy app, 108 of 180 APIs check nothing. The others check **role
names** written into the code (`hasAnyRole('ADMIN','APPROVAL_MANAGER')`), and in 19 endpoints the loan type is taken
from a request header the browser can change.

This ticket gives the new app:

1. A **permission catalogue**. Every protected menu, screen, button and API has a stable code (`collection.record`),
   declared once in Java and seeded into `sn_core.permission` by Flyway. Admins **cannot** add entries; they only
   grant them (T-24).
2. A **check on every endpoint**: `@PreAuthorize("hasAuthority('<code>')")`, plus build-time tests that fail when an
   endpoint has no check, uses a role name, or names a code that is not in the catalogue. A generic test calls every
   endpoint with no login (401) and without its permission (403).
3. A **data scope** on every grant: **own** (records assigned to the user), **branch** (the user's branches) or
   **all**. The scope comes from the logged-in user's access claims (built at login by T-01) and is applied by
   shared helpers in every list, total and export. Nothing about who the user is, their loan type or their scope
   is ever read from a header, a query parameter or a request body.
4. The **grant resolver** that T-01 calls at login and at workspace pick: user → roles → permissions with the widest
   scope, plus the user's branches.
5. One seeded **system admin role** (`ADMIN`) that holds every permission with scope All. T-01 uses it for the
   first admin.

Users: every developer (the rules and helpers), admins (through T-24 later), and every staff member indirectly.

Not in this ticket: login, tokens and the JWT filter (T-01, T-04), the Roles and Users screens (T-24), the menu tree
(T-06), and the agent-to-loan link that "own" joins to (T-36).

## 2. Business rules

1. **Catalogue in code.** Every permission code is a `public static final String` constant annotated with
   `@PermissionDef(kind, label, loanType, parent, sortOrder, scopeApplies)`, in a `*Permissions` class in the
   module that owns it (`core.identity.CorePermissions`, later `business.…BusinessPermissions`, and so on). The same
   rows are seeded by that ticket's Flyway migration. A test (I2) fails the build if code and DB differ in any of:
   code, kind, parent code, label, loan type, scope_applies, sort order.
2. **Code format.** Lower case, dot-separated, at least two parts, letters, digits and `_`:
   `^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$`, at most 80 characters. Examples: `home.view`, `settings.product.edit`,
   `foreclosure.approve`, `customer.edit_identity`.
3. **Kinds**: `MENU`, `SCREEN`, `BUTTON`, `API`. A parent must exist in the catalogue, and a code cannot be its own
   ancestor. Loan type: `BUSINESS`, `GROUP` or `BOTH`.
4. **No admin-created entries.** No endpoint creates, edits or deletes `permission` rows. Only Flyway writes them.
5. **Check on every endpoint.** Every public method of a `@RestController` in `src/main` has `@PreAuthorize`, and
   its value is exactly `hasAuthority('<code>')` or `hasAnyAuthority('<code>', '<code>', …)` (OR). Every code
   named there exists in the catalogue. The build fails on `hasRole`, `hasAnyRole`, `ROLE_`, `@Secured`,
   `@RolesAllowed`, `permitAll()` or `isAuthenticated()` inside `@PreAuthorize`. The only exceptions are the auth
   endpoints that T-01 lists in `SecurityConfig` as `permitAll` (login, refresh) and actuator health/info.
6. **401 / 403.** A request with no valid login → `401 UNAUTHENTICATED`. A logged-in user who lacks the code →
   `403 FORBIDDEN`. A logged-in user outside the data scope of a single record → `403 FORBIDDEN`. All of these use
   the T-00 problem format.
7. **Grants, resolved for (user, workspace).** `GrantResolver.resolve(userId, workspace)` reads:
   - The user's **active** roles (`roles.active = 1`) whose `loan_type` is the workspace or `BOTH`.
   - Their `role_permission` rows whose permission `loan_type` is the workspace or `BOTH`.
   - One scope per code: the **widest** over all roles (`ALL` > `BRANCH` > `OWN`), as legacy "widest wins".
   - When the permission has `scope_applies = 0`, the scope is always reported as `ALL`, whatever the row says.
   - An inactive user (`users.active = 0`) or a user with no roles gets an **empty** grant set, not an error. T-01
     refuses the login.
8. **Branches.** The `branchIds` returned with the grants are the user's `user_branch` rows whose branch is active
   and whose `loan_type` is the workspace or `BOTH`. They are kept whatever the scopes are.
9. **Access claims** (the contract with T-01/T-04): `AccessClaims(userId, workspace, branchIds, grants)`, where
   `grants` is `Map<code, DataScope>`. `AccessClaimsCodec` turns them into a plain claims map and back:
   `uid` (number), `ws` (`BUSINESS`|`GROUP`), `br` (array of numbers), `pm` (object code → `"A"`|`"B"`|`"O"`).
   Decoding a map with a missing or invalid `uid`/`ws`, or an unknown scope letter, throws
   `UnauthenticatedException` (401). An unknown code is kept: the endpoint check only matches known codes.
10. **One way to build the security principal.** `AccessAuthentications.from(AccessClaims, username, displayName)`
    builds the `CurrentUser` and an `Authentication` whose authorities are exactly the grant codes. T-01's token
    filter must use it, and so does the test annotation `@WithCurrentUser`, so tests go through the same path as
    production.
11. **Data scope in queries.** Code that serves a permission with `scope_applies = 1` gets the scope from
    `DataScopes.filter("<code>")`, never from the request.
    - `ALL`: no branch filter. Loan-type separation comes from the schema, or from `branch.loan_type` for core
      tables.
    - `BRANCH`: only records whose branch is in `branchIds`. An empty set matches **nothing**:
      `branchParam()` returns `{-1}`, as legacy.
    - `OWN`: only records the user is assigned to, **and** whose branch is in `branchIds` (legacy G-35). The module
      supplies the "assigned to" predicate. T-36 supplies it for loans. Calling the helper for an `OWN` grant
      without an own-predicate throws `IllegalStateException`, which is a developer error, never a silent widening.
    - A single record outside the scope → `ForbiddenException` (403), through `ScopeFilter.assertBranch(…)` and the
      module's own check.
12. **Nothing from the request.** Controllers take no `@RequestHeader` parameter. No controller parameter (path,
    query or form) is named `userId`, `actingUserId`, `createdBy`, `loanType`, `workspace`, `roleName` or `scope`.
    Request records do not have those field names. An ArchUnit rule plus a reflection test (I9) enforce this.
    Filters such as "agent" or "branch" on a list are allowed, but they can only **narrow** the scope (rule 13).
13. **Filters narrow, never widen.** When a list takes an optional `branchId` filter, the service intersects it with
    the scope. With scope `BRANCH`, a branch outside `branchIds` → empty result for a list, 403 for a single
    record. The helper `ScopeFilter.narrowToBranch(Long)` does this.
14. **System admin role.** The migration seeds role `ADMIN` (`loan_type BOTH`, `system_role 1`) and grants it every
    catalogue row with scope `ALL`. From then on, **every** migration that adds catalogue rows also grants them to
    `ADMIN`. Test I1 fails the build otherwise. No code checks the role's code or name. T-01 gives the first admin
    every role with `system_role = 1`.
15. **Catalogue read API.** `GET /api/permissions` returns the full catalogue as a tree (roots and children sorted by
    `sort_order`, then `code`) for the Roles screen (T-24) and the menu (T-06). It is guarded by `permission.view`.
16. **Every grant change is audited.** Writes to `role_permission` happen in T-24 and are audited there
    (`audit_log.action = PERMISSION`). T-03 writes no grants at run time.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Method security is on; every request except login only has to be authenticated | `J/config/SecurityConfig.java:31,63-65` | Changed: every endpoint also needs a code (rule 5) |
| 2 | Authorities are role names: `ROLE_` + the upper-cased name, spaces and hyphens → `_` | `J/security/RoleAuthorityMapper.java:53-55` | No → authorities are permission codes |
| 3 | Roles are read from the DB on every request, so a role change applies at once; the JWT carries no roles | `J/security/RoleAuthorityMapper.java:18-21,39-51`; `J/security/JwtAuthenticationFilter.java:47-61` | Changed: grants are in the access claims, so a change applies at the next token refresh (Open question 1) |
| 4 | A failed role lookup gives no authorities (deny on error) | `J/security/RoleAuthorityMapper.java:46-49`; `J/serviceimpl/collection/BusinessRoles.java:53-54` | Yes: a resolver error fails the login (T-01), never grants |
| 5 | Group-loan roles get no authority; group endpoints are not checked at all | `J/security/RoleAuthorityMapper.java:23-24` | No: group endpoints are checked like business ones |
| 6 | 66 `@PreAuthorize` uses, all `hasRole`/`hasAnyRole` with role names in code | e.g. `J/controller/AgentAssignmentController.java:32,40`; `J/controller/AgentDashboardController.java:30`; `J/controller/AdminDashboardController.java:36` | No → `hasAuthority('<code>')` only (CLAUDE.md rule 5) |
| 7 | Role names also checked inside services | `J/serviceimpl/customer/CustomerProfileServiceImpl.java:149-151`; `J/serviceimpl/dashboard/DashboardScope.java:104-121` | No → codes and scopes only |
| 8 | Action catalogue: kebab-case names, a description and a loan type, created by a `@PostConstruct` at start-up; the same names are listed separately for business and group | `J/serviceimpl/ActionsServiceImpl.java:35-62,70-141,148-160` | Changed: one row per code with `loan_type BOTH` where shared; seeded by Flyway, declared in code |
| 9 | Actions are unique on `(actionName, loanType)`; `role_action_mapping` has no unique key and no FK | `J/model/Actions.java:6-7`; `J/model/RoleActionMapping.java:6-26` | Changed: `permission.code` unique; `role_permission` unique `(role_id, permission_id)` with FKs (T-07) |
| 10 | The catalogue is read with the loan type taken from a request header | `J/controller/ActionsController.java:20-22` | No → no headers (rule 12) |
| 11 | The user's actions are fetched with the loan type **and role name** taken from headers | `J/controller/AuthController.java:188-191` | No → grants resolved from the login (rule 7) |
| 12 | 23 `@RequestHeader` parameters in controllers, 19 of them `loanType` | `grep -rn @RequestHeader J/controller` (count at pin `14c1804`) | No → none (rule 12) |
| 13 | Widest role wins: Admin > Approval Manager > Agent > none | `J/serviceimpl/collection/BusinessRoles.java:58-69` | Yes in spirit: widest **scope** wins per code (rule 7) |
| 14 | Admin sees all business loans; Approval Manager sees loans in their branches; Agent sees loans assigned to them today | `J/serviceimpl/collection/LoanAccessGuard.java:87-135` | Yes as scopes: ALL / BRANCH / OWN (rule 11) |
| 15 | Agent's loan must also be in one of the agent's branches (G-35) | `J/serviceimpl/collection/LoanAccessGuard.java:151-157` | Yes: OWN also requires the branch (rule 11) |
| 16 | A single loan outside scope → `AccessDeniedException` ("not allocated to you" / "not in your branches") → 403 | `J/serviceimpl/collection/LoanAccessGuard.java:143-187,212-218` | Yes: 403 `FORBIDDEN` |
| 17 | Admin's branches = every BUSINESS/BOTH branch; others = their `user_branch_mapping` rows filtered by branch loan type | `J/serviceimpl/branch/BusinessBranchAccessService.java:62-87` | Changed: ALL means no branch filter; `branchIds` = mapped branches of the workspace or BOTH (rule 8) |
| 18 | Single branch check: branch of the right loan type **and** (admin or mapped) | `J/serviceimpl/branch/BusinessBranchAccessService.java:89-104` | Yes: `ScopeFilter.assertBranch` |
| 19 | An empty branch set is bound as `{-1}` so `IN ()` never appears and nothing matches | `J/serviceimpl/dashboard/DashboardScope.java:78-80` | Yes: `ScopeFilter.branchParam()` |
| 20 | Agent / branch filters on lists are applied only for Admin/AM and ignored for agents | `J/serviceimpl/collection/LoanAccessGuard.java:84-86,117-133` | Yes, generalised: filters only narrow (rule 13) |
| 21 | Frontend permission check is OR over the user's actions | `fe-main/src/utils/permissionUtils.js:5-12` | Yes (`hasAnyAuthority` = OR; T-00 `<Can>`) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Role names in `@PreAuthorize` and services | Permission codes only; build fails on role names | CLAUDE.md rule 5; architecture §5 |
| 2 | 108 of 180 APIs unchecked; group APIs unchecked | Every endpoint checked; generic 401/403 test over all endpoints | features A8 |
| 3 | Catalogue created at start-up by `@PostConstruct`, duplicated per loan type | Declared in code, seeded by Flyway, compared by a test; `BOTH` rows for shared codes | features A13; CLAUDE.md rule 6 |
| 4 | Kebab-case names (`agent-collection`) | `area.thing.verb` (`collection.record`) | T-07 legacy row 16; `database.md` |
| 5 | No data scope on a grant; scope derived from role name | Scope `OWN`/`BRANCH`/`ALL` per grant, widest wins | features A14; architecture §5 |
| 6 | Loan type and role name read from headers | Workspace from the login; no headers; banned parameter names | features A14; T-02 folded in |
| 7 | Roles read from the DB per request (change applies at once) | Grants in the access claims; a change applies at the next token refresh | order-of-work A4 ("read from the token"); Open question 1 |
| 8 | Admin = role named `ADMIN` | Role `ADMIN` seeded as **data** with `system_role = 1`; nothing in code tests the name | CLAUDE.md rule 5 |
| 9 | Admin's branch list = all branches | Scope ALL = no branch filter (same result, no list to keep in sync) | simpler; same visible behaviour |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | Changed (data + checks) | 2 rows seeded: `home.view`, `permission.view`; CHECKs on `kind`, `loan_type` |
| `sn_core.roles` | Changed (data + check) | 1 row: `ADMIN`, `loan_type BOTH`, `system_role 1`; CHECK on `loan_type` |
| `sn_core.role_permission` | Changed (data + check) | `ADMIN` × every catalogue row, scope `ALL`; CHECK on `scope` |

No new tables: T-07 creates `permission`, `role_permission`, `roles`, `user_role` and `user_branch`.

Version: T-00 = V1, T-07 = V2. T-32 was not built first, so this ticket is **V3** and T-32 takes V4 (Assumption 2).

> CHANGED during build (owner review 2026-12-08): the branch shipped the file as V4 with no V3; renamed to V3 in the
> review session because Flyway (no `outOfOrder`) would reject T-32's later V3 on any database where V4 had run.

```sql
-- backend/src/main/resources/db/migration/V3__T-03_permission_catalogue_admin_role.sql
-- T-03: value checks on the permission tables, the first catalogue rows, the system admin role and its grants.
-- created_by = 1 (system user, T-07). Every later migration that adds permission rows also grants them to ADMIN.

ALTER TABLE sn_core.permission
    ADD CONSTRAINT ck_permission_kind      CHECK (kind IN ('MENU', 'SCREEN', 'BUTTON', 'API')),
    ADD CONSTRAINT ck_permission_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

ALTER TABLE sn_core.roles
    ADD CONSTRAINT ck_roles_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

ALTER TABLE sn_core.role_permission
    ADD CONSTRAINT ck_role_permission_scope CHECK (scope IN ('OWN', 'BRANCH', 'ALL'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('home.view',       'SCREEN', NULL, 'Home',                                   'BOTH', 10, 0, @now, 1),
 ('permission.view', 'API',    NULL, 'Read the permission catalogue (Roles)',  'BOTH', 20, 0, @now, 1);

INSERT INTO sn_core.roles (code, name, description, loan_type, system_role, active, created_at, created_by) VALUES
 ('ADMIN', 'Administrator', 'Holds every permission with scope All. Cannot be deleted.', 'BOTH', 1, 1, @now, 1);

-- ADMIN gets every row already in the catalogue (this ticket's two, plus T-32's eight if V3 ran first).
INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
```

**Pattern for later tickets** (copy into every migration that adds catalogue rows):
```sql
INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('<new codes>');
```

**Action seeds** (`sn_core.permission`, `role_permission`): the two rows above, plus `ADMIN` granted every row with
scope `ALL`. If T-32 builds **after** T-03, T-32's migration adds the `ADMIN` grant for its 8 codes, as T-32 §5
already says. If T-32 builds first, the `INSERT … SELECT` above covers them.

**Data from legacy** (input for T-46; nothing is copied here): legacy `actions` (kebab names × loan type) and
`role_action_mapping` map **by hand** to catalogue codes once the business tickets have registered theirs. The
legacy role `ADMIN` (business) and the group admin role map to the seeded `ADMIN`. The other roles are copied as
non-system roles. Check per role: the legacy action count against the mapped permission count (T-07 §5).

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `DataScope` | `common.security` | **Moved** from `core.identity.domain` (T-07) | enum `OWN, BRANCH, ALL`; `widest(a, b)`; `letter()` `O`/`B`/`A`; `fromLetter(String)`. Moved because `CurrentUser` (common) needs it and common cannot import core; the T-07 entity imports it from common |
| `CurrentUser` | `common.security` | Changed (T-00) | `record(Long userId, String username, String displayName, LoanType loanType, Set<Long> branchIds, Map<String, DataScope> grants)`; `actions()` = `grants.keySet()` (kept for T-00 callers); `hasAction(code)`; `scopeOf(code) → Optional<DataScope>` |
| `PermissionDef` | `common.security` | New | annotation on a `String` constant: `PermissionKind kind()`, `String label()`, `RoleLoanType loanType()`, `String parent() default ""`, `int sortOrder()`, `boolean scopeApplies() default false` |
| `PermissionKind`, `RoleLoanType` | `common.security` | **Moved** from `core.identity.domain` (T-07), same reason | enums `MENU, SCREEN, BUTTON, API`; `BUSINESS, GROUP, BOTH` |
| `AccessClaims` | `common.security` | New | `record(Long userId, LoanType workspace, Set<Long> branchIds, Map<String, DataScope> grants)` |
| `AccessClaimsCodec` | `common.security` | New | `Map<String, Object> encode(AccessClaims)`; `AccessClaims decode(Map<String, ?>)` (rule 9) |
| `AccessAuthentications` | `common.security` | New | `static Authentication from(AccessClaims, String username, String displayName)`: principal `CurrentUser`, authorities = `SimpleGrantedAuthority(code)` per grant, authenticated |
| `ScopeFilter` | `common.security` | New | `record(String code, DataScope scope, Long userId, Set<Long> branchIds)`; `isAll()/isBranch()/isOwn()`; `allowsBranch(Long)`; `assertBranch(Long)` → `ForbiddenException`; `branchParam()` (never empty, `{-1}`); `narrowToBranch(Long branchId) → ScopeFilter` (rule 13) |
| `DataScopes` | `common.security` | New | `static ScopeFilter filter(String code)`: from `CurrentUsers.require()`; no grant → `ForbiddenException`; a code whose `@PermissionDef.scopeApplies` is false → `IllegalArgumentException` (developer error) |
| `ScopeSpecifications` | `common.security` | New | `static <T> Specification<T> of(ScopeFilter f, String branchAttributePath, Function<ScopeFilter, Specification<T>> own)`: ALL → none; BRANCH → `branch IN branchParam`; OWN → `own.apply(f)` AND branch (null `own` → `IllegalStateException`) |
| `PermissionCatalogueScanner` | `common.security` | New | finds every `@PermissionDef` constant under `com.shreenidhi.microfin` (Spring `ClassPathScanningCandidateComponentProvider` over `*Permissions` classes) → `List<PermissionSpec(code, kind, label, loanType, parent, sortOrder, scopeApplies)>`; validates rules 2–3 at start-up (fails the context on a bad code, an unknown parent or a cycle) |
| `CorePermissions` | `core.identity` | New | `HOME_VIEW = "home.view"`, `PERMISSION_VIEW = "permission.view"`, each with `@PermissionDef` as the seed row |
| `SettingsPermissions` | `core.settings` | New **only if T-32 is merged before this build** | T-32's 8 codes as annotated constants; T-32's controllers switch from literals to these constants. If T-32 builds later, T-32 adds the class |
| `Grants` | `core.identity` | New | `record(Long userId, LoanType workspace, Set<Long> branchIds, Map<String, DataScope> grants)`; `toClaims() → AccessClaims` |
| `GrantResolver` | `core.identity` | New | `Grants resolve(Long userId, LoanType workspace)` (rules 7–8), `@Transactional(readOnly = true)` |
| `PermissionCatalogueService` | `core.identity` | New | `List<PermissionNode> tree()` |
| `PermissionNode` | `core.identity.api` | New | `record(String code, PermissionKind kind, String label, RoleLoanType loanType, int sortOrder, boolean scopeApplies, List<PermissionNode> children)` |
| `PermissionController` | `core.identity.api` | New | one endpoint (section 7) |
| Repository methods | `core.identity.domain` | New | `RolePermissionRepository.findGrantRows(userId, workspace)` (one JPQL query: user_role → roles active, loan type in (ws, BOTH) → role_permission → permission loan type in (ws, BOTH), selecting code, scope, scopeApplies); `UserBranchRepository.findActiveBranchIds(userId, workspace)`; `PermissionRepository.findAllByOrderBySortOrderAscCodeAsc()` |
| `WithCurrentUser` (test) | test `common.security` | Changed (T-00) | adds `scopes` (`"code=BRANCH"` strings; default `ALL` for every listed action); builds through `AccessAuthentications.from` |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/permissions` | `permission.view` | — | `PermissionNode[]` (roots, children nested, rule 15) | 401, 403 |

Acting user comes from the security context, never from the payload. No other endpoint is added.
`SecurityConfig` stays deny-all for anything unauthenticated until T-01 adds the token filter (Assumption 3).

> CHANGED during build: `SecurityConfig` now ends with `.anyRequest().authenticated()` instead of `denyAll()`, so
> that tests with a security-context principal (I5, I6) reach method security and get 403 instead of a flat 401.
> Anonymous requests still get 401; nothing new is `permitAll`. T-01 keeps `/api/**` as `authenticated()`.
Method security keeps `@EnableMethodSecurity`.

## 8. Service logic

**`GrantResolver.resolve(userId, workspace)`** (read-only transaction):
1. `workspace` must be `BUSINESS` or `GROUP`, else `IllegalArgumentException`.
2. If the `users` row is missing or `active = 0` → return `Grants` with empty grants and branches.
3. `rows = findGrantRows(userId, workspace)` → `(code, scope, scopeApplies)`.
4. For each row: `s = scopeApplies ? scope : ALL`; `map.merge(code, s, DataScope::widest)`.
5. `branchIds = findActiveBranchIds(userId, workspace)`: `user_branch` joined to `branch` with `active = 1` and
   `loan_type IN (ws, 'BOTH')`.
6. Return immutable `Grants`. No logging of the grant list. Debug logs only the count.

**`AccessClaimsCodec.encode/decode`**: as rule 9. `decode` accepts numbers as `Integer` or `Long` (JSON libraries
differ). It builds unmodifiable sets and maps.

**`DataScopes.filter(code)`**:
1. `u = CurrentUsers.require()`.
2. `scope = u.scopeOf(code)`, else `ForbiddenException("FORBIDDEN")`.
3. Return `new ScopeFilter(code, scope, u.userId(), u.branchIds())`.

**`ScopeFilter.narrowToBranch(b)`**: `b == null` → this. Otherwise, if `isAll()` → copy with scope `BRANCH` and
`branchIds = {b}`. If `allowsBranch(b)` → copy with `branchIds = {b}`. Else → copy with `branchIds = {}`, which
matches nothing. A single-record caller uses `assertBranch` instead.

**`PermissionCatalogueService.tree()`**: load all rows ordered, index by id, attach children to parents, return the
roots. Never cached across requests (the table only changes with a deploy, but there is no need to cache yet).

**Start-up check**: `PermissionCatalogueScanner` runs in an `ApplicationRunner` and fails start-up when the code
catalogue is invalid (rules 2–3). The **DB comparison** is a test (I2), not a start-up step, so production start
never depends on it.

No stage or status values are involved.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | **N/A** — no screen in this ticket. The Roles screen with the tree picker is T-24; the menu tree is T-06 |
| Route + required action | N/A. The T-00 route `/app/home` keeps `home.view`, which is now in the catalogue |
| Menu entry | N/A |
| Replaces legacy screens | None |

The frontend `Session.actions: string[]` from T-00 does not change. T-01 decides whether the login response also
carries scopes. No frontend file changes, so there is no Playwright test (CLAUDE.md rule 10 applies to FE changes).

## 10. Edge cases

- A user holds the same code through two roles with `OWN` and `BRANCH` → `BRANCH` (widest).
- A `GROUP` role held by a user working in the `BUSINESS` workspace → ignored. A `BOTH` role → counted, but only its
  permissions whose loan type is `BUSINESS` or `BOTH`.
- A role is deactivated after login → the user keeps the grants until the token is refreshed (Open question 1).
- A user with scope `BRANCH` and no branches → every scoped list is empty, and every single record gives 403. This is
  not an error.
- `scope_applies = 0` with a stored scope of `OWN` (bad data from a future screen) → treated as `ALL`. T-24 must
  validate on save.
- `DataScopes.filter` for a code with `scopeApplies = false` → `IllegalArgumentException`, caught by the endpoint's
  tests (developer error, 500).
- `hasAnyAuthority('a','b')` with different scopes on `a` and `b` → the service picks which code's scope it uses and
  says so in its spec. Default: the code named first.
- A claims map with an unknown code (a code removed in a later deploy) → kept, harmless. One with a bad scope letter
  → 401.
- A permission row in the DB with no constant in code, or a constant with no row → the build fails (I2), never a
  run-time error.
- A test-only controller (`src/test`) uses codes such as `test.me` → these are excluded from the catalogue tests;
  the scan covers `src/main` classes only.
- The migration runs on a DB where T-32's rows already exist → `ADMIN` gets them too, and `NOT EXISTS` keeps a re-run
  safe.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `DataScopeTest` | `widest(OWN, BRANCH) = BRANCH`, `widest(BRANCH, ALL) = ALL`; letters round-trip; `fromLetter("X")` throws |
| U2 | `AccessClaimsCodecTest` | encode → decode returns an equal `AccessClaims`; `uid` as `Integer` accepted; missing `uid`, `ws = "OTHER"`, scope `"Z"` → `UnauthenticatedException` |
| U3 | `AccessAuthenticationsTest` | grants `{a=ALL, b=OWN}` → authorities exactly `{a, b}`, principal `CurrentUser` with the same branches and grants, `isAuthenticated()` true |
| U4 | `ScopeFilterTest` | ALL allows any branch; BRANCH `{1,2}` allows 1, refuses 3 (`assertBranch(3)` → `ForbiddenException`); empty set → `branchParam() = {-1}`; OWN `{1}` → `assertBranch(2)` 403; `narrowToBranch` for ALL → BRANCH `{b}`, for BRANCH outside → empty, `null` → unchanged |
| U5 | `DataScopesTest` | no user → `UnauthenticatedException`; user without the code → `ForbiddenException`; a code with `scopeApplies = false` → `IllegalArgumentException` |
| U6 | `PermissionCatalogueScannerTest` | fixture classes: bad code `Home.View` → error; unknown parent → error; cycle a→b→a → error; duplicate code in two classes → error; valid set → specs in sort order |
| U7 | `ScopeSpecificationsTest` | OWN with `own = null` → `IllegalStateException` |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V3 on an empty DB | — | `roles` has `ADMIN` (`BOTH`, `system_role 1`, active); **every** `permission` row has an `ADMIN` grant with scope `ALL` (this test stays and catches later migrations that forget the grant); the CHECKs reject `kind = 'X'` and `scope = 'NONE'` inserts |
| I2 | `PermissionCatalogueConsistencyIT` | — | the set of `@PermissionDef` constants in `src/main` equals the `permission` rows on code, kind, parent code, label, loan type, sort order and scope_applies; the diff is printed on failure |
| I3 | `PreAuthorizeRulesIT` (reflection over `RequestMappingHandlerMapping`) | — | every handler in `com.shreenidhi.microfin` from `src/main` has `@PreAuthorize` on the method or the class; its value matches rule 5's grammar; every code is in the catalogue; no `hasRole`/`ROLE_`/`permitAll`/`isAuthenticated` |
| I4 | `EndpointSecurityIT`: every handler, path variables = `1`, body `{}` when it has one | no user | **401** problem `code = UNAUTHENTICATED` |
| I5 | same | user holding **every** catalogue code **except** the handler's code(s), scope ALL | **403** problem `code = FORBIDDEN` |
| I6 | same | user holding the handler's code, scope ALL | status is neither 401 nor 403 (400/404/422 allowed) |
| I7 | `GET /api/permissions` | `permission.view` | 200; roots include `home.view` and `permission.view`; with T-32 present, `settings.product.edit` is a child of `settings.view`; children sorted by `sort_order` |
| I8 | `GrantResolverIT` (synthetic users, roles, branches inserted by the test) | — | (a) user with `ADMIN` in BUSINESS → every BUSINESS/BOTH code ALL; (b) roles R1 `OWN` and R2 `BRANCH` on the same `scope_applies = 1` test code → `BRANCH`; (c) a GROUP role in the BUSINESS workspace ignored; (d) an inactive role ignored; (e) an inactive user → empty; (f) branches: active BUSINESS and BOTH branches kept, a GROUP branch and an inactive branch dropped; (g) `scope_applies = 0` row stored as `OWN` → `ALL` |
| I9 | `RequestIdentityRulesIT` + ArchUnit | — | no `@RequestHeader` parameter on any controller; no controller parameter and no request-record component named `userId`, `actingUserId`, `createdBy`, `loanType`, `workspace`, `roleName`, `scope`; no `@Secured`/`@RolesAllowed` anywhere in main |
| I10 | `ScopeSpecificationsIT` on `sn_core.branch` (3 synthetic branches, attribute `id` as the branch path) | ALL / BRANCH `{b1}` / BRANCH `{}` / OWN `{b1,b2}` with an own-spec "code starts with T" | 3 / 1 / 0 / only the branches matching both |
| I11 | Context start with a test `*Permissions` class holding an invalid code | — | context fails with a message naming the code |

The test codes used by I8/I10 (`test.scoped`) are inserted by the test itself and removed after it. They are
never in a migration.

**Playwright (`frontend/e2e/T-03-*.spec.ts`)**: **N/A** — no frontend change (section 9).

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Add `@GetMapping` with no `@PreAuthorize` to any controller, run `mvn verify` | build fails in ArchUnit / I3 naming the method |
| M2 | Add a constant `@PermissionDef` with no migration row, run `mvn verify` | I2 fails listing the missing row |

## 12. Rollback

Code: revert the PR.

DB (Flyway has no undo; run by hand, then delete the V3 row from `flyway_schema_history`):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code = 'ADMIN';
DELETE FROM sn_core.user_role WHERE role_id = (SELECT id FROM (SELECT id FROM sn_core.roles WHERE code = 'ADMIN') x);
DELETE FROM sn_core.roles WHERE code = 'ADMIN';
DELETE FROM sn_core.permission WHERE code IN ('home.view', 'permission.view');
ALTER TABLE sn_core.role_permission DROP CHECK ck_role_permission_scope;
ALTER TABLE sn_core.roles          DROP CHECK ck_roles_loan_type;
ALTER TABLE sn_core.permission     DROP CHECK ck_permission_kind, DROP CHECK ck_permission_loan_type;
```
Data impact: anyone holding `ADMIN` (the first admin, after T-01) loses every permission. Roll back T-01 first, or
re-grant by hand.

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md`: the CHECKs; the seeded `ADMIN` role; the "every new code is granted to ADMIN" rule
- [ ] `docs/base/api.md`: `GET /api/permissions`
- [ ] `docs/base/screens.md`: N/A
- [ ] `docs/architecture.md` §5: `DataScope`, `PermissionKind` and `RoleLoanType` live in `common.security`; the access-claims contract (rule 9); "filters narrow, never widen"
- [ ] `docs/developer-setup.md`: how to add a permission (constant + migration row + ADMIN grant + tests)
- [ ] `docs/features/T-07-core-ledger-tables/spec.md` note: enums moved to `common.security`
- [ ] `docs/KNOWN_GAPS.md`: none expected

## 14. Assumptions

1. **T-07 and T-00 are APPROVED, not MERGED.** The owner chose to write this spec ahead (2026-12-04), as with T-32.
   `/build T-03` must not start until T-00 and T-07 are on `develop`. Before building, re-check the table and
   column names in section 5 against the merged V2.
2. **Migration V3.** T-03 built before T-32, so it is V3 and T-32 renumbers to V4. The `INSERT … SELECT` grant
   works in either order.
3. **No token filter here.** T-01 issues the token and installs the filter, using `AccessClaimsCodec` and
   `AccessAuthentications.from`. Until then, real requests stay 401 (`authenticated()`, see §7), and tests authenticate through
   `@WithCurrentUser`, which uses the same factory. "Data scope read from the token" is met by the claims contract.
4. **Grants are embedded in the access claims** (order-of-work A4 says "read from the token"). The size is about
   30 bytes per code, so about 6 KB at 200 codes. That is acceptable for a bearer header. If it grows too big, T-04
   can switch to a per-request lookup behind the same `AccessAuthentications` call.
5. **Only one role is seeded (`ADMIN`).** The other legacy roles (APPROVAL_MANAGER, AGENT, TELE_MANAGER, MANAGER,
   USER and the group roles) arrive as data through T-46, and new ones through T-24. None is named in code.
6. **The first admin gets the `system_role = 1` roles** (T-01). There is no role code in Java or in config.
7. **Only two codes are seeded here.** `home.view` comes from T-00 §5. `permission.view` is for this ticket's
   endpoint. Every later ticket registers and seeds its own codes, plus the `ADMIN` grant.
8. **`DataScope`, `PermissionKind` and `RoleLoanType` move to `common.security`** so that `CurrentUser` and
   `@PermissionDef` can use them. This is a package change to T-07's approved design, not a column change.
9. **Single-record out-of-scope access is 403**, as legacy and T-00 rule 3, not 404.
10. **OWN is enforced only once a module supplies its own-predicate** (T-36 for loans). Until then, no endpoint has a
    `scope_applies = 1` code. The helper refuses OWN without a predicate rather than widening it.

## 15. Open questions

1. **When does a role change take effect?** Legacy applies it at once (roles read per request). With grants in the
   token, a change applies at the next refresh. Suggestion: keep grants in the token, with a short access-token life
   (T-04, about 15 minutes), and have T-24 revoke the refresh tokens of affected users when a role's grants change.
   The alternative is to read grants per request from the DB, which is immediate and costs one query per call.
2. **Default scope for `hasAnyAuthority` endpoints** with two codes at different scopes: is "the first code named"
   acceptable, or should every such endpoint state it in its spec? (Suggestion: the default, overridable per spec.)
3. **Should `ADMIN` be editable on the Roles screen** (T-24)? Suggestion: no. A `system_role` role is read-only and
   always holds everything, and test I1 keeps it that way.
4. **Catalogue read action**: is `permission.view` a separate grant, or should it ride on T-24's Roles screen code?
   (Suggestion: separate. T-24 sets its parent to the Roles screen.)
