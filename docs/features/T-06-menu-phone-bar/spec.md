# T-06 — Menu and phone bottom bar built from permissions

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A9) — `docs/order-of-work.md` |
| Loan type | Both (menu data in `sn_core`) |
| Branch | `feature/T-06-menu-phone-bar` (from `develop`) |
| PR | none for the build (pushed to `develop` directly, on `main` via #41); review fixes [#43](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/43); merged 2026-12-11 |
| Depends on | T-03, T-24 (specs APPROVED and on `main`; code not yet built: Assumption 1). Decision N2 (DECIDED: web app wrapped with Capacitor, layout by screen width works inside it). Open question L4 (suggestion taken: Assumption 2) |
| Approved by / date | Owner, 2026-12-04 (approved before T-03 and T-24 are built; build waits for them) |

## 1. Requirement

Every member of staff should see, in the side menu and on the phone's bottom bar, **only the screens they can
open**. The admin decides what a role can do (T-24). The menu should follow without a developer adding role
names to the code.

Today (legacy) the menu is a list per **role name** in the layout (`admin`, `agent`, `tele_manager`,
`approval_manager`, default). On the phone the bottom bar is fixed: Home, New Loan, Collections, More. The screen
behind each button is again chosen by role name. A new role sees almost nothing, and the admin's business menu
shows entries even when the action is missing.

This ticket gives the new app:

1. A **menu tree held on the server** (`sn_core.menu_item`, seeded by Flyway like the permission catalogue). Each
   screen entry names the permission that opens it. `GET /api/me/menu` returns only the entries the caller holds in
   the current workspace. The frontend's static registry `app/menu.ts` (T-00) goes away.
2. A **phone bottom bar** of up to **4 shortcuts plus "More"**. Each role can have its own ordered shortcuts,
   picked by the admin on the role form (L4). Gaps are filled from the menu order. The first shortcut is the
   landing page after login.
3. One layout for desktop and phone, chosen by **screen width**, as T-00 already does. Inside the Capacitor app
   (N2, T-30) the same rule applies.

Users: every staff member (menu, bottom bar), and admins (the shortcuts on the role form).

Hiding an entry is convenience only. The server still checks every call (T-03), and the route guard still checks
every page (T-00 rule 17).

Not in this ticket: the Capacitor wrap and APK download (T-30), the menu entries of screens that do not exist yet
(each later ticket adds its own row, section 5 "Pattern"), and dashboards (the business/group dashboard tickets).

## 2. Business rules

**Menu data**

1. **Menu items live in `sn_core.menu_item`** and are written only by Flyway, like `permission` (T-03 rule 4). No
   endpoint creates, edits or deletes them.
2. **Two kinds.** `GROUP` is a heading with children, with no path and no permission. `ITEM` is a screen, with a
   `path` and a `permission_id`. The tree has at most two levels: a top-level `ITEM`, or a top-level `GROUP` whose
   children are `ITEM`s. An `ITEM`'s permission must have kind `SCREEN` or `MENU` (test I1).
3. **Key and path.** `item_key` is unique and matches `^[a-z][a-z0-9-]{1,59}$`. `path` starts with `/app/` and is
   unique per loan type (two rows can share a path only if one is `BUSINESS` and the other `GROUP`).
4. **Label.** `label_key` is an i18n key (`menu.<item_key>`, namespace `shell`). `label` is the English text, sent
   too and used when the key is missing (`t(labelKey, {defaultValue: label})`).
5. **Icon.** `icon` is a name from the frontend's fixed icon map (`app/menuIcons.ts`, for example `home`, `people`,
   `shield`, `tune`, `wallet`). An unknown name shows the default icon (`circle`). It is never an error.
6. **Loan type.** `BUSINESS`, `GROUP` or `BOTH`. An item is shown only in a workspace it fits.
7. **Phone-bar flag.** `phone_bar_allowed = 0` marks desktop-only screens (Roles, Users, Loan Settings). They can
   never become a shortcut. They stay in the menu and in "More".

**Menu for the caller** (`GET /api/me/menu`)

8. The workspace and grants come **only** from the security context (`CurrentUser.loanType()`, `hasAction`).
   Nothing comes from the request (T-03 rule 12).
9. An `ITEM` is kept when its `loan_type` fits the workspace **and** the caller holds its permission code.
10. A `GROUP` is kept when its `loan_type` fits and at least one child is kept. An empty group is dropped.
11. Order: `sort_order`, then `item_key`, at each level. **Drawer order** is the kept items read depth-first.

**Phone bottom bar**

12. **Role shortcuts** (`sn_core.role_phone_bar`): each role has 0–4 rows `(slot 1..4, menu_item)`.
13. **Bar for the caller**, at most 4 items:
    1. Roles taken: the caller's **active** roles whose `loan_type` fits the workspace (the same set T-03's
       `GrantResolver` uses).
    2. Their shortcut rows, ordered by `slot`, then role `name`, then role `id`.
    3. Walk those rows. Add an item if it is kept by rules 9–10, has `phone_bar_allowed = 1` and is not already in
       the bar. Stop at 4.
    4. If there are fewer than 4, fill from the drawer order (rule 11) with the remaining items that have
       `phone_bar_allowed = 1`.
14. **"More"** is shown when at least one kept item is not on the bar. It opens a sheet with the remaining menu
    (groups as headings).
15. **Landing page** (`landingPath`): the first bar item's path. If the bar is empty, the first item in drawer
    order. If there is no item at all, `null`, and the client goes to `/unauthorized` (T-00 rule 17). This
    replaces T-00's "first allowed menu entry".

**Shortcuts on the role form**

16. `PUT /api/roles/{id}/phone-bar {itemKeys}` replaces the role's shortcuts in one transaction. `itemKeys[i]`
    goes to slot `i + 1`. All checks run, and every violation is reported together as `400 VALIDATION_FAILED`
    with field `itemKeys`:
    - more than 4 → `PHONE_BAR_TOO_MANY`;
    - the same key twice → `PHONE_BAR_DUPLICATE`;
    - an unknown key, or a `GROUP` → `PHONE_BAR_UNKNOWN`;
    - `phone_bar_allowed = 0` → `PHONE_BAR_NOT_ALLOWED`;
    - the item's loan type does not fit the role's `loan_type` (T-05 `fits`) → `PHONE_BAR_LOAN_TYPE`;
    - the role does not hold the item's permission (saved `role_permission` rows) → `PHONE_BAR_NOT_GRANTED`.

    An empty list clears the shortcuts.
17. Shortcuts change **presentation, not access**. They do not revoke sessions or create an escalation check
    (T-24 rules 9 and 22 do not apply). Holders see the new bar the next time their menu loads (rule 21).
18. System roles (`ADMIN`) **may** have shortcuts (Open question 1). T-24 rule 7 locks their access, and this is
    not access. Inactive roles may also be edited, but they give nothing (rule 13.1).
19. Every save writes one `audit_log` row (`AuditLogService.record`, T-07): table `role_phone_bar`, `row_id` =
    role id, action `UPDATE`, `before_json`/`after_json` = `{"itemKeys": [...]}`. Nothing is written when the list
    is unchanged.
20. When a role later loses a permission (T-24 save), its shortcut rows for that item stay. Rule 13.3 skips them,
    and the role form marks them (section 9). Nothing is cleaned up automatically.

**Client**

21. The menu is loaded after a `FULL` session has a workspace. It is loaded again when the workspace changes or
    when the session's `actions` change (T-04 refresh with new grants). It is held in memory, not in
    `localStorage`.
22. A menu `ITEM` whose `path` has no route in the frontend route table is **not shown** (a `console.warn` in
    dev). The route guard (`RequireAction`) stays the authority for opening a page.
23. If the menu fails to load, the drawer shows "Menu could not be loaded" with **Retry**, the bottom bar is
    hidden, and `/app` lands on T-00's fallback (the first route whose action the user holds).

## 3. Legacy behaviour (reference)

`F` = `fe-main/src`. `fe-gl` is the same apart from two group entries (Loan Settings, Agent Efficiency;
`fe-gl/src/components/Layout/MainLayout.jsx:180-185,226-231`).

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Business menu is a hard-coded list per role name (`admin`, `agent`, `tele_manager`, `approval_manager`, default) | `F/components/Layout/MainLayout.jsx:225-311` | No → items by permission (rule 9) |
| 2 | Admin's business list carries `visible:` flags but is never filtered, so Roles/Users/Loan Settings show without the action; most admin entries have no action check | `F/components/Layout/MainLayout.jsx:236-265` (no `.filter` on the business arrays, compare `:221`) | No → every item needs its code |
| 3 | Group menu is action-based: an item is shown if `allowedActions.includes(...)`; groups "System" and "Master" are shown when any child is allowed, and their children are filtered | `F/components/Layout/MainLayout.jsx:132-221` | Yes (rules 9–10) |
| 4 | The group "Dashboard" entry is always visible | `F/components/Layout/MainLayout.jsx:133-138` | No → needs its code like every item |
| 5 | The parent group auto-expands when a child route is active | `F/components/Layout/MainLayout.jsx:324-338` | Yes (section 9) |
| 6 | Drawer 240 px with logo; groups collapsible | `F/components/Layout/MainLayout.jsx:60,340-498` | Yes (T-00 layout) |
| 7 | Phone layout only in the Capacitor app (`Capacitor.isNativePlatform()`) | `F/components/Layout/MainLayout.jsx:73,500` | Changed: by screen width (T-00 rule 18) |
| 8 | Phone page title is guessed from path substrings | `F/components/Layout/MainLayout.jsx:502-531` | Changed: label of the matching menu item |
| 9 | Bottom bar fixed: Home, New Loan, Collections, More; Collections goes to `AgentCollection` for role `agent`, `collections` otherwise | `F/components/Layout/MainLayout.jsx:533-546,580-601,678-689` | No → per-role shortcuts + fill (rules 12–13) |
| 10 | "More" lists every menu item not among the fixed primary paths; groups always included | `F/components/Layout/MainLayout.jsx:548-551` | Yes in spirit (rule 14) |
| 11 | The "Applications" tab target depends on the role name (tele manager → televerification, approval manager → disbursement) | `F/utils/Navigation.js:71-77` | No → the admin picks per role |
| 12 | Landing page by role name: business admin → `/app/dashboard`, agent → `/app/agent-dashboard`; group → `/app/GL-dashboard` | `F/utils/Navigation.js:10-36` | No → first shortcut (rule 15) |
| 13 | If the landing route is not allowed, go to the first allowed of a fixed candidate list, else `/app/profile` | `F/utils/Navigation.js:46-66`; `F/components/Auth/SecureRoute.jsx:47-52` | Changed: `landingPath` from the server; T-00 fallback on error |
| 14 | The user's actions are fetched with loan type and role name from headers | `be-main/src/main/java/sreenidhi/microfinanceSystem/controller/AuthController.java:184-191` | No → from the security context (T-03) |
| 15 | Permission check is OR over the user's actions | `F/utils/permissionUtils.js:5-12` | Yes (T-00 `<Can>`), unchanged |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Menu per role name in code | Menu rows on the server, filtered by the caller's grants | features A10; CLAUDE.md rule 5 |
| 2 | Some entries shown without a permission | Every item needs its code; empty groups dropped | features A10 |
| 3 | Fixed bottom bar (Home / New Loan / Collections) with role-name targets | Up to 4 shortcuts per role set by the admin, filled from the menu | L4 (suggestion taken) |
| 4 | Landing page by role name | First shortcut, else first menu item | follows from 3; no role names |
| 5 | Phone layout only inside the native app | By screen width, in the browser and in the app | T-00 rule 18; N2 |
| 6 | Title guessed from the URL | Label of the matching menu item | one source for labels |
| 7 | Menu list is in the frontend | Menu tree is on the server (architecture §8: "the server sends the tree") | architecture §8; T-00 rule 18 |
| 8 | T-00 placeholder: bottom bar "up to 5 entries plus More" | 4 + More | L4 asks for 3–4; legacy has 3 + More |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.menu_item` | New | `id`, `item_key` U, `kind` (GROUP, ITEM), `parent_id` FK→menu_item ∅, `label_key`, `label`, `path` ∅, `icon`, `permission_id` FK→permission ∅, `loan_type`, `sort_order`, `phone_bar_allowed`, who-did-it columns |
| `sn_core.role_phone_bar` | New | `id`, `role_id` FK→roles, `menu_item_id` FK→menu_item, `slot` 1..4; unique `(role_id, slot)` and `(role_id, menu_item_id)`; who-did-it columns |
| `sn_core.permission` | Changed (data) | + `account.menu.view` (API, parent `account.view`, implicit in stage FULL; see "Action seeds") |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × `account.menu.view`, scope `ALL` (T-03 rule 14) |

Version: T-00 = V1, T-07 = V2, T-32 = V3, T-03 = V4, T-01 = V5, T-04 = V6, T-05 = V7, T-24 = V8 (all approved,
none built). This ticket is **V9**. Renumber at build time if the order changes (Assumption 3).

The rules "an `ITEM` has a permission of kind SCREEN or MENU, a `GROUP` has none", "a parent is a `GROUP`" and
"a `BOTH` row shares no path with another row" are checked by test I1, not by CHECK constraints: a CHECK cannot
look at another row or table, and MySQL refuses CHECKs on columns used by foreign keys with referential actions.

```sql
-- backend/src/main/resources/db/migration/V9__T-06_menu_items_phone_bar.sql
-- T-06: server-side menu tree, per-role phone shortcuts, the implicit menu permission, first menu rows.
-- created_by = 1 (system user, T-07). Later tickets add their own menu_item rows (pattern below).

CREATE TABLE sn_core.menu_item (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    item_key          VARCHAR(60)  NOT NULL,                  -- e.g. users, loan-settings
    kind              VARCHAR(10)  NOT NULL,                  -- GROUP, ITEM
    parent_id         BIGINT       NULL,                      -- a GROUP; NULL = top level
    label_key         VARCHAR(80)  NOT NULL,                  -- i18n key, namespace shell: menu.<item_key>
    label             VARCHAR(120) NOT NULL,                  -- English fallback
    path              VARCHAR(120) NULL,                      -- ITEM only, starts with /app/
    icon              VARCHAR(40)  NOT NULL,                  -- name in frontend app/menuIcons.ts
    permission_id     BIGINT       NULL,                      -- ITEM only; kind SCREEN or MENU
    loan_type         VARCHAR(30)  NOT NULL,                  -- BUSINESS, GROUP, BOTH
    sort_order        INT          NOT NULL DEFAULT 0,
    phone_bar_allowed TINYINT(1)   NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_menu_item_key (item_key),
    UNIQUE KEY uk_menu_item_path_type (path, loan_type),
    KEY ix_menu_item_parent (parent_id),
    KEY ix_menu_item_permission (permission_id),
    CONSTRAINT fk_menu_item_parent     FOREIGN KEY (parent_id)     REFERENCES sn_core.menu_item (id),
    CONSTRAINT fk_menu_item_permission FOREIGN KEY (permission_id) REFERENCES sn_core.permission (id),
    CONSTRAINT ck_menu_item_kind       CHECK (kind IN ('GROUP', 'ITEM')),
    CONSTRAINT ck_menu_item_loan_type  CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH')),
    CONSTRAINT ck_menu_item_path       CHECK ((kind = 'GROUP' AND path IS NULL) OR (kind = 'ITEM' AND path LIKE '/app/%'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.role_phone_bar (
    id           BIGINT  NOT NULL AUTO_INCREMENT,
    role_id      BIGINT  NOT NULL,
    menu_item_id BIGINT  NOT NULL,
    slot         TINYINT NOT NULL,                            -- 1..4, left to right
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_phone_bar_slot (role_id, slot),
    UNIQUE KEY uk_role_phone_bar_item (role_id, menu_item_id),
    KEY ix_role_phone_bar_item (menu_item_id),
    CONSTRAINT fk_role_phone_bar_role FOREIGN KEY (role_id)      REFERENCES sn_core.roles (id),
    CONSTRAINT fk_role_phone_bar_item FOREIGN KEY (menu_item_id) REFERENCES sn_core.menu_item (id),
    CONSTRAINT ck_role_phone_bar_slot CHECK (slot BETWEEN 1 AND 4)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

SET @now = CURRENT_TIMESTAMP(3);
SET @account_view = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.menu.view', 'API', @account_view, 'Load own menu and phone bar', 'BOTH', 804, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('account.menu.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

-- Top level and groups
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by) VALUES
 ('home',     'ITEM',  NULL, 'menu.home',     'Home',           '/app/home', 'home',  (SELECT id FROM sn_core.permission WHERE code = 'home.view'), 'BOTH', 10,  1, @now, 1),
 ('admin',    'GROUP', NULL, 'menu.admin',    'Administration', NULL,        'admin', NULL,                                                          'BOTH', 800, 0, @now, 1),
 ('settings', 'GROUP', NULL, 'menu.settings', 'Settings',       NULL,        'tune',  NULL,                                                          'BOTH', 900, 0, @now, 1);

SET @g_admin    = (SELECT id FROM sn_core.menu_item WHERE item_key = 'admin');
SET @g_settings = (SELECT id FROM sn_core.menu_item WHERE item_key = 'settings');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by) VALUES
 ('users',         'ITEM', @g_admin,    'menu.users',         'Users',         '/app/users',         'people', (SELECT id FROM sn_core.permission WHERE code = 'user.view'),     'BOTH', 810, 0, @now, 1),
 ('roles',         'ITEM', @g_admin,    'menu.roles',         'Roles',         '/app/roles',         'shield', (SELECT id FROM sn_core.permission WHERE code = 'role.view'),     'BOTH', 820, 0, @now, 1),
 ('loan-settings', 'ITEM', @g_settings, 'menu.loan-settings', 'Loan Settings', '/app/settings/loan', 'tune',   (SELECT id FROM sn_core.permission WHERE code = 'settings.view'), 'BOTH', 910, 0, @now, 1);
```

**Pattern for later tickets.** Every ticket that adds a screen inserts its `menu_item` row in its own migration
(and its route in the frontend route table) instead of editing `app/menu.ts`:
```sql
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
VALUES ('<key>', 'ITEM', (SELECT id FROM (SELECT id FROM sn_core.menu_item WHERE item_key = '<group>') g), 'menu.<key>', '<Label>',
        '/app/<path>', '<icon>', (SELECT id FROM sn_core.permission WHERE code = '<screen code>'), '<BUSINESS|GROUP|BOTH>', <n>, <0|1>, @now, 1);
```

**Action seeds** (`sn_core.permission`, `role_permission`): `account.menu.view` above, granted to `ADMIN` with
scope `ALL`. Like the other `account.*` codes it is **implicit** for every person in stage `FULL` (T-01 rule 9).
This ticket adds it to `AccountPermissions.IMPLICIT` and to `ImplicitGrants.forStage(FULL)` **only** (not `PWD`
or `WS`: there is no workspace yet). T-24's tree picker already hides `account.*`, and its save already refuses them
(`PERMISSION_IMPLICIT`).

**Data from legacy** (input for T-46): none. Legacy has no menu table, and its bars are fixed per role name.
T-46 may seed `role_phone_bar` for the copied roles to match today's bars once the collection and application
screens have menu rows (for example agent: agent dashboard, new loan, my collections). That is listed for T-46,
not done here.

## 6. Domain / DTOs

Backend, package root `com.shreenidhi.microfin`.

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `MenuItem` entity | `core.menu.domain` | New | maps `menu_item` (`@Table(catalog = "sn_core")`, T-00 X1); `kind` as enum `MenuItemKind {GROUP, ITEM}`; `loanType` as `RoleLoanType` (T-03 `common.security`); `permission` `@ManyToOne(fetch = LAZY)` |
| `RolePhoneBar` entity | `core.menu.domain` | New | maps `role_phone_bar`; extends `AuditedEntity` (T-07) |
| `MenuItemRepository` | `core.menu.domain` | New | `findAllWithPermissionCode()`: one JPQL query returning `(id, key, kind, parentId, labelKey, label, path, icon, permissionCode, permissionKind, loanType, sortOrder, phoneBarAllowed)` ordered by `sortOrder, itemKey`; `findByItemKeyIn(Collection<String>)` |
| `RolePhoneBarRepository` | `core.menu.domain` | New | `findForUser(Long userId, Set<RoleLoanType> loanTypes)` (built as the set `{ws, BOTH}`, the same set `GrantResolver` uses; review 2026-12-11): shortcut rows of the user's active roles with `loan_type IN (ws, 'BOTH')`, selecting `(itemId, slot, roleName, roleId)` ordered by `slot, roleName, roleId`; `findByRoleIdOrderBySlot(Long)`; `deleteByRoleId(Long)` |
| `MenuService` | `core.menu` | New | `MenuView forCurrentUser()` (rules 8–15), `@Transactional(readOnly = true)` |
| `RolePhoneBarService` | `core.menu` | New | `RolePhoneBarView get(Long roleId)`, `RolePhoneBarView replace(Long roleId, List<String> itemKeys)` (rules 16–19), `@Transactional` |
| `MenuView` | `core.menu.api` | New | `record(LoanType workspace, List<MenuNode> items, List<MenuLeaf> phoneBar, String landingPath)` |
| `MenuNode` | `core.menu.api` | New | `record(String key, MenuItemKind kind, String labelKey, String label, String path, String icon, List<MenuNode> children)` (path null and children non-empty for GROUP; children empty for ITEM) |
| `MenuLeaf` | `core.menu.api` | New | `record(String key, String labelKey, String label, String path, String icon)` |
| `RolePhoneBarView` | `core.menu.api` | New | `record(Long roleId, List<String> itemKeys, List<PhoneBarOption> options)` |
| `PhoneBarOption` | `core.menu.api` | New | `record(String key, String labelKey, String label, String icon, String permissionCode, RoleLoanType loanType)`: every `ITEM` with `phone_bar_allowed = 1` that fits the role's loan type |
| `PhoneBarRequest` | `core.menu.api` | New | `@NotNull List<@NotBlank String> itemKeys` (the size check is rule 16, so that all violations come back together) |
| `MeMenuController`, `RolePhoneBarController` | `core.menu.api` | New | section 7 |
| `AccountPermissions` | `core.auth` | Changed (T-01) | + `ACCOUNT_MENU_VIEW = "account.menu.view"` with `@PermissionDef(kind = API, parent = "account.view", sortOrder = 804, …)`; added to `IMPLICIT` |
| `SessionService` | `core.auth` | Changed (T-01) | the `WS` stage uses `ImplicitGrants.WS_CODES`, so the `WS` list stays unchanged when `FULL` gains `account.menu.view` (review 2026-12-11) |
| `ImplicitGrants` | `common.security.token` | Changed (T-01) | `forStage(FULL)` adds `account.menu.view`; `PWD`, `WS` unchanged (test U6 of T-01 keeps the two lists equal) |
| `RoleRules.fits` | `core.identity` | Reused (T-05) | item loan type vs role loan type |

Package `core.menu` is new, inside `core`. It reads `core.identity` repositories for roles and `role_permission`,
and nothing in `business` or `group`.

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| `MenuView`, `MenuNode`, `MenuLeaf` types | `shared/api/types.ts` | new, same shape as the backend |
| `menuSlice` | `features/core/menu/menuSlice.ts` | new: `{status: 'idle'|'loading'|'ready'|'error', view: MenuView|null, loadedFor: string|null}`; thunk `loadMenu()` → `GET /api/me/menu`; `loadedFor` = `` `${userId}|${workspace}|${sortedActions}` `` (rule 21); cleared on `loggedOut` and `workspacePicked` |
| `useMenu()` | `features/core/menu/useMenu.ts` | new: loads when `loadedFor` differs from the session key; returns the view with items filtered to known routes (rule 22) |
| `menuIcons` | `app/menuIcons.ts` | new: `Record<string, SvgIconComponent>` (`home`, `admin`, `people`, `shield`, `tune`, `wallet`, `add_loan`, `dashboard`, `document`, `phone`, `rupee`, `store`, `report`, `circle`) + `iconFor(name)` with fallback `circle` |
| `appRoutes` | `app/appRoutes.ts` (built under this name, not `app/routes.ts`; review 2026-12-11) | new or extracted from the T-00 router: `APP_ROUTES: {path: string; requiredAction: string}[]` and `matchRoute(pathname)`; the router and `useMenu` both use it |
| `menu.ts` | `app/menu.ts` | **removed** (with T-24's and T-32's entries, now rows in V9) |
| `menuHelpers` | `features/core/menu/menuHelpers.ts` | new, pure: `flatten(items)`, `activeItem(items, pathname)` (longest path prefix), `moreItems(items, phoneBar)`, `titleFor(items, pathname)` |
| `AppLayout` | `app/layout/AppLayout.tsx` | changed: drawer from `items`, bottom bar from `phoneBar`, "More" sheet, title (section 9) |
| Landing | `app/router` `/app` index | changed: navigate to `view.landingPath`; on menu error, T-00's first allowed route |
| `PhoneBarEditor` | `features/core/roles/PhoneBarEditor.tsx` | new card on `RoleFormPage` (T-24), section 9 |
| `rolesApi` | `features/core/roles/rolesApi.ts` | + `getPhoneBar(id)`, `putPhoneBar(id, itemKeys)` |
| i18n | `shared/i18n/en/shell.json` | + `menu.*` labels, `menu.more`, `menu.loadFailed`, `menu.retry`; `roles.phoneBar.*` |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/me/menu` | `account.menu.view` | — | `MenuView` | 401, 403 |
| GET | `/api/roles/{id}/phone-bar` | `role.view` | — | `RolePhoneBarView` | 401, 403, 404 `NOT_FOUND` |
| PUT | `/api/roles/{id}/phone-bar` | `role.edit` | `PhoneBarRequest` | `RolePhoneBarView` | 400 `VALIDATION_FAILED` (rule 16 codes), 401, 403, 404 |

The acting user and the workspace come from the security context, never from the payload. `GET /api/me/menu`
answers `Cache-Control: no-store`. No scope applies (all codes have `scope_applies = 0`).

## 8. Service logic

**`MenuService.forCurrentUser()`** (read-only transaction):
1. `u = CurrentUsers.require()`; `ws = u.loanType()`. If `ws` is null (this cannot happen in stage FULL), return an
   empty view with `landingPath = null`.
2. `rows = menuItemRepository.findAllWithPermissionCode()`. The table is small and changes only with a deploy.
   There is no cache (Assumption 6).
3. Build the tree from the rows by `parentId`. Keep `ITEM`s with `fits(row.loanType, ws)` and
   `u.hasAction(row.permissionCode)`. Keep `GROUP`s that fit and have a kept child (rules 9–10). Sort each level by
   `sortOrder`, then `key`.
4. `drawer = flatten(tree)`, depth-first.
5. `pins = rolePhoneBarRepository.findForUser(u.userId(), ws)`. Walk them as in rule 13 into `bar` (up to 4,
   kept, `phoneBarAllowed`, no repeats). Then fill from `drawer` with `phoneBarAllowed` items.
6. `landingPath = bar.isEmpty() ? (drawer.isEmpty() ? null : drawer[0].path) : bar[0].path`.
7. Return `MenuView(ws, tree, bar, landingPath)`. Log at debug the item count only, never the codes.

**`RolePhoneBarService.get(roleId)`**: load the role (missing → `NotFoundException`). `itemKeys` = its rows by
slot. `options` = `ITEM`s with `phoneBarAllowed` and `fits(item.loanType, role.loanType)`, in drawer order of the
**full** tree (no grant filter: the form filters by the role's grants).

**`RolePhoneBarService.replace(roleId, keys)`** (`@Transactional`):
1. Load the role `FOR UPDATE` (missing → 404).
2. Load the items for `keys`, and the role's granted codes (`role_permission` → `permission.code`).
3. Collect violations in key order (rule 16). If there are any, throw `FieldValidationException(field = "itemKeys")`
   (400).
4. `before = current keys`. If `before.equals(keys)`, return the view with no write.
5. `deleteByRoleId`, `flush()`, insert rows with `slot = index + 1` (`created_by` from `CurrentUser`, T-07
   `AuditedEntity`).
6. `AuditLogService.record("sn_core", "role_phone_bar", roleId, UPDATE, {"itemKeys": before}, {"itemKeys": keys})`.
7. Return `get(roleId)`.

No stage or loan status values are involved. No money.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `app/layout/AppLayout.tsx` (drawer, bottom bar, "More" sheet, title); `features/core/roles/PhoneBarEditor.tsx` on `RoleFormPage` (T-24) |
| Route + required action | No new route. `/app` index → `landingPath`. Role form routes as T-24 |
| Menu entry | All entries now come from `GET /api/me/menu`. V9 seeds `home`, the group `admin` (`users`, `roles`) and the group `settings` (`loan-settings`) |
| Replaces legacy screens | `F/components/Layout/MainLayout.jsx` (menu lists, bottom bar, More drawer, title), `F/utils/Navigation.js` (landing by role) |

Behaviour:
- **Desktop (≥ `md`)**: the T-00 240 px drawer. A top-level `ITEM` is a list entry with its icon. A `GROUP` is a
  collapsible entry with its icon and its children indented. The group holding the active route opens on load and
  on navigation (legacy `MainLayout.jsx:324-338`). The active item (longest path prefix of the current URL) is
  highlighted with the left border, as legacy. While loading: 5 skeleton rows. On error: the message and a
  **Retry** button.
- **Phone (< `md`)**: no drawer. Bottom bar 56 px (T-00) with the `phoneBar` items (icon + label) and, when rule 14
  applies, **More** (`menu` icon). The active tab is the bar item matching the current path, else "More". "More"
  opens a bottom sheet (MUI `Drawer anchor="bottom"`, max height 70 vh) listing the remaining items: top-level
  items first, then each group as a heading with its items. Tapping an item navigates and closes the sheet. The
  sheet closes on route change (legacy `MainLayout.jsx:75-77`).
- **Title (phone top bar)**: the label of the active item, else "Shreenidhi Finance".
- **Role form, card "Phone bottom bar"** (edit and view modes, not on create; hidden until the role is saved):
  - Up to 4 rows "1.–4.", each a select over `options` limited to codes ticked in the **saved** grants of the role,
    with up / down / remove buttons and "Add shortcut" (disabled at 4).
  - A stored key the role no longer grants shows as a warning chip "Not granted, skipped" (rule 20).
  - Hint: "Staff see these first on the phone. Empty slots are filled from the menu. The first one is where they
    land after login."
  - **Save shortcuts** (own button, behind `<Can action="role.edit">`) → `PUT`; success snackbar; server `errors[]`
    shown above the list. In view mode the list is read-only.
  - Shown for system roles too (rule 18).

## 10. Edge cases

- A user with no permitted item: empty drawer, no bottom bar, `landingPath = null` → `/unauthorized`. The user menu
  (My account, Log out; T-01) still works.
- Two roles both pin slot 1 (agent pins "Collections", tele-manager pins "Televerification"): ordered by role name
  then id. Both appear, in slots 1 and 2.
- A pin to an item of the other loan type: skipped for that workspace; a `BOTH` role can pin both kinds.
- A pinned item whose permission the role lost: skipped (rule 13.3). The admin sees the warning chip.
- The menu has 3 phone-eligible items and all fit the bar: no "More" if nothing else is left. With desktop-only
  items left, "More" shows them.
- A grants change at token refresh (T-04): `actions` change → `loadedFor` differs → the menu reloads. A narrowing
  revokes the session anyway (T-24 rule 9).
- A workspace switch: the slice is cleared on `workspacePicked`, the menu reloads, and `/app` lands on the new
  workspace's `landingPath`.
- The backend sends an item whose path the frontend does not know (the frontend is older than the backend):
  hidden, with a warning in dev (rule 22). If the server's `landingPath` itself has no route, the client lands on
  the first bar item, else the first drawer item (`useMenu.ts`; review 2026-12-11).
- An unknown icon name: the `circle` icon.
- `PUT` with `itemKeys: []`: the shortcuts are cleared; the bar is filled from the menu.
- Two admins saving shortcuts of the same role at once: the row lock (step 1) serialises them, and the last one
  wins. Both are audited.
- A role id that is not a number → 400 from T-00's type-mismatch handler. Unknown id → 404.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `MenuTreeBuilderTest` (pure helper inside `MenuService`) | rows: home (BOTH), group admin with users + roles, a BUSINESS-only item, a GROUP-only item. User in BUSINESS with `{home.view, user.view}` → `[home, admin[users]]`; the GROUP-only item dropped; with no admin codes the group is dropped; siblings with equal `sort_order` sorted by key |
| U2 | `PhoneBarComposerTest` | pins `[(1, X, "Agent"), (1, Y, "Tele"), (2, X, "Tele")]` → `[X, Y, …fill]`; a pinned item not kept → skipped; a `phone_bar_allowed = 0` pin → skipped; no pins + drawer `[A(desk-only), B, C]` → `[B, C]`; never more than 4 |
| U3 | `LandingPathTest` | bar non-empty → bar[0]; bar empty, drawer `[A(desk-only)]` → A; both empty → null |
| U4 | `PhoneBarRulesTest` | 5 keys → `PHONE_BAR_TOO_MANY`; duplicate → `PHONE_BAR_DUPLICATE`; group key → `PHONE_BAR_UNKNOWN`; desk-only → `PHONE_BAR_NOT_ALLOWED`; BUSINESS item on GROUP role → `PHONE_BAR_LOAN_TYPE`; not granted → `PHONE_BAR_NOT_GRANTED`; three faults → three errors in one exception |
| U5 | `ImplicitGrantsTest` (T-01 U4 changed) | FULL → five codes including `account.menu.view`; PWD and WS unchanged |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `MenuSeedIT` after Flyway V1..V9 | — | every `ITEM` has a permission of kind `SCREEN` or `MENU`, a path starting `/app/`, and a parent that is null or a `GROUP`; every `GROUP` has no permission, no path, a null parent and at least one child; keys match rule 3; no path is shared by a `BOTH` row and any other row; `label_key = 'menu.' + item_key`. This test stays and checks every later migration's rows |
| I2 | T-03 I1 / I2 (existing) | — | `account.menu.view` is granted to `ADMIN`; the `@PermissionDef` constant matches the row |
| I3 | `GET /api/me/menu` | BUSINESS, `{home.view, user.view, role.view, account.menu.view}` | 200; `items = [home, admin[users, roles]]`; no `settings` group; `phoneBar = [home]` (users/roles are desk-only); `landingPath = "/app/home"`; header `Cache-Control: no-store` |
| I4 | same | BUSINESS, only `account.menu.view` | 200; `items = []`, `phoneBar = []`, `landingPath = null` |
| I5 | same, synthetic rows inserted by the test: items `t-a` (BUSINESS), `t-b` (BOTH), `t-c` (GROUP), all phone-allowed, codes `test.a/b/c` | user with roles R1 (pins `t-b` slot 1) and R2 (inactive, pins `t-a` slot 1), all codes held, workspace BUSINESS | `phoneBar` starts `[t-b, …]`; `t-a` only by fill; `t-c` absent |
| I6 | same | user without `account.menu.view` (T-03 I5 style) | 403 `FORBIDDEN`; no token → 401 |
| I7 | `GET /api/roles/{id}/phone-bar` | `role.view` | 200; `itemKeys` by slot; `options` exclude desk-only items and items not fitting the role's loan type; unknown id → 404; without `role.view` → 403 |
| I8 | `PUT /api/roles/{id}/phone-bar` `{itemKeys: ["home"]}` | `role.edit`; role granted `home.view` | 200; one `role_phone_bar` row (slot 1); one `audit_log` row (`role_phone_bar`, `UPDATE`, before `[]`, after `["home"]`); repeating the same PUT writes no new audit row |
| I9 | same with `["users", "nope", "home", "home", "x", "y"]` | `role.edit` | 400 `VALIDATION_FAILED`, `errors` hold `PHONE_BAR_TOO_MANY`, `PHONE_BAR_NOT_ALLOWED`, `PHONE_BAR_UNKNOWN`, `PHONE_BAR_DUPLICATE`; nothing written |
| I10 | same, role does not grant `home.view` | `role.edit` | 400 `PHONE_BAR_NOT_GRANTED` |
| I11 | PUT on `ADMIN` | `role.edit` | 200 (rule 18), no session revoked (`refresh_token` rows unchanged) |
| I12 | PUT | user without `role.edit` | 403; no token → 401 |
| I13 | T-03 I3–I6 generic endpoint tests | — | pick up the three new handlers with no change |

Test-only menu rows and codes (`t-*`, `test.*`) are inserted and removed by the tests. They are never in a
migration.

**Frontend unit (Vitest)**: `menuHelpers.test.ts`: `activeItem` longest prefix (`/app/roles/5/edit` → roles);
`moreItems` excludes bar items and empty groups; `titleFor` fallback; `useMenu` drops unknown paths.

**Playwright (`frontend/e2e/T-06-menu-phone-bar.spec.ts`)**, API mocked with `page.route` as in T-00; synthetic
data only

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | admin, desktop 1280×800, menu mock = home + admin[users, roles] + settings[loan-settings] | log in | lands on `/app/home`; drawer shows Home, Administration, Settings; bottom bar hidden |
| P2 | same | open `/app/roles/3` directly | the Administration group is expanded; Roles is highlighted |
| P3 | user with a mock holding only home | log in | drawer shows Home only; no Administration or Settings |
| P4 | phone 390×844, `phoneBar = [home, t-collect, t-apply]`, plus desk-only users | log in | bottom bar shows 3 items + More; More opens a sheet listing Users under "Administration"; tapping Users navigates and closes the sheet |
| P5 | phone, `phoneBar` holds every item | log in | no More button |
| P6 | mock with `landingPath = "/app/roles"` (built with the real Roles route instead of a test-registered `/app/t-collect`; review 2026-12-11) | log in | lands on `/app/roles` |
| P7 | mock with `items = []`, `landingPath = null` | log in | `/unauthorized`; user menu still has Log out |
| P8 | menu endpoint answers 500, then 200 | log in, click Retry | error text, then the drawer is filled; `/app` landed on the T-00 fallback before the retry |
| P9 | workspace switch (two workspaces, different mocks) | switch via user menu | the menu is reloaded (second request seen) and the new items are shown |
| P10 | menu mock holds an item with path `/app/unknown` | log in | the item is not shown |
| P11 | phone, title | open `/app/roles` | top bar title "Roles" |
| P12 | admin, role form edit, role grants `home.view` and `t.collect` | add Home and Collect, move Collect up, Save shortcuts | `PUT` body `{"itemKeys":["t-collect","home"]}`; success snackbar |
| P13 | same, mock answers 400 `PHONE_BAR_NOT_GRANTED` | Save | the error is listed above the card |
| P14 | user with `role.view` only | open a role | the card is read-only; no Save button |
| P15 | T-24 P1 and P14, T-32 P8, T-00 P5/P6/P10 | re-run with menu mocks | still pass (menu entries now from the mock) |

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | On an Android phone (Chrome, and the Capacitor build once T-30 exists): log in as a user with pinned shortcuts | bar under the content and above the gesture area (`env(safe-area-inset-bottom)`); More sheet does not close on the opening tap (legacy `MainLayout.jsx:592-596`) |

## 12. Rollback

Code: revert the PR. `app/menu.ts` comes back with the revert.

DB (Flyway has no undo; run by hand, then delete the V9 row from `flyway_schema_history`):
```sql
DROP TABLE sn_core.role_phone_bar;
DROP TABLE sn_core.menu_item;
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code = 'account.menu.view';
DELETE FROM sn_core.permission WHERE code = 'account.menu.view';
```
Data impact: the per-role shortcuts that admins saved are lost. Nothing else depends on them.

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md`: `menu_item`, `role_phone_bar`; `account.menu.view`
- [ ] `docs/base/api.md`: `GET /api/me/menu`, `GET/PUT /api/roles/{id}/phone-bar`
- [ ] `docs/base/screens.md`: drawer, bottom bar, More sheet; role form "Phone bottom bar" card
- [ ] `docs/architecture.md` §8: "Menu" row → server table + per-role phone shortcuts; `core.menu` package
- [ ] `docs/developer-setup.md`: "How to add a screen": permission row + menu row + route in `app/appRoutes.ts`
- [ ] `docs/base/open-questions.md` L4: answered (per-role shortcuts, fill from menu)
- [ ] `docs/features/T-00-shared-pieces/spec.md` note: bottom bar 4 + More; `app/menu.ts` removed
- [ ] `docs/KNOWN_GAPS.md`: none expected

## 14. Assumptions

1. **T-03 and T-24 are approved specs, not built code.** The owner confirmed on 2026-12-04 that their approved
   specs on `main` are enough to write this spec. `/build T-06` must not start until T-00, T-07, T-32, T-03,
   T-01, T-04, T-05 and T-24 are merged on `develop`. Re-check the names in sections 5–6 against the merged code
   before building.
2. **L4 is taken as suggested**: shortcuts per role, set by the admin; the first four permitted screens fill the
   rest. The open-questions file has no recorded answer yet. Approving this spec records it.
3. **Migration V9** follows T-24's V8. Renumber at build time if the order changes.
4. **The menu needs its own implicit code** (`account.menu.view`, FULL only), because every endpoint needs a code
   (T-03 rule 5) and not every user holds `home.view`. It changes T-01's `AccountPermissions.IMPLICIT` and
   `ImplicitGrants` in this PR.
5. **Labels in English plus an i18n key.** The `label` column is the fallback. Kannada (T-49) adds resources, not
   rows.
6. **No server cache** for menu rows. It is one query on a table of fewer than 100 rows. Add a cache only if
   profiling asks for it.
7. **Desktop-only flag set to 0** for Users, Roles and Loan Settings. Their forms are wide, and legacy kept them
   off the phone bar too.
8. **The bar holds 4 shortcuts** (legacy 3, L4 "3–4"), plus More. MUI suggests 3–5 destinations, and 5 fits a
   360 px screen.

## 15. Open questions

All answered by the owner on 2026-12-04, each with the suggestion:

1. **Shortcuts on system roles** (`ADMIN`): **allowed**. They are presentation, not access (rule 18).
2. **Landing page = first shortcut on desktop too**: **yes**, one rule for both (rule 15).
3. **Personal override of the bar**: **not now**. It can be added later as a `user_phone_bar` table read before
   the role rows.
4. **Desktop-only screens in "More" on the phone**: **shown**, as legacy's More did (rule 7).
