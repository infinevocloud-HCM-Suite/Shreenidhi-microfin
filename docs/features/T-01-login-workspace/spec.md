# T-01 — One login per person, workspace pick, first admin, password policy, lockout, login audit

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A5) — `docs/order-of-work.md` |
| Loan type | Both (login and accounts in `sn_core`) |
| Branch | `feature/T-01-login-workspace` (from `develop`) |
| PR | [#30](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/30) (merged to develop 2026-12-09) |
| Superseded | Assumptions 3–5 and 11 (12 h token, no revocation, reset does not cut tokens) are replaced by T-04 (merged 2026-12-10, PR #33): 15 min access token, refresh-token sessions, cut-off on reset / deactivation / admin end |
| Depends on | T-07, T-03 (specs APPROVED and on `main`; code not yet merged, Assumption 1), T-00 (same); decision 4 DECIDED. Open-questions L1 and L3 are taken at their suggestion (Assumptions 6, 7) |
| Approved by / date | Owner, 2026-12-04 (approved before T-00, T-07 and T-03 code merged; build waits for all three) |

## 1. Requirement

Staff need to log in once and work in business loans, group loans or both. In the legacy app each person has **one
account per loan type**, picks the loan type with a radio button **before** logging in, and then picks a role. The
token lasts 24 hours and is signed with a key written in the source. There is no lockout and no login log. Seed
users with fixed passwords are created every time the app starts.

This ticket gives the new app:

1. **One login per person** (decision 4): one `user_login` row. The login id is the **user name or the email**.
2. **Workspace pick** after login. The person sees only the loan types their roles allow (a role's `loan_type`
   BUSINESS, GROUP or BOTH). A person with one workspace goes straight in. They can switch later without logging out.
3. An **access token** (signed JWT, key from the environment) that carries the T-03 access claims, and the
   **token filter** that turns it into `CurrentUser` on every request.
4. **Forced password change**: a new or reset account must set its own password before it can do anything else.
5. **Password policy** and **lockout** after repeated failures.
6. **First admin from the environment**: no seed users and no fixed passwords. On an empty database the app creates
   one administrator from environment settings, who must change the password at first login.
7. **Login audit**: every login, failure, lock, logout and password change is written to `sn_core.login_audit`.
8. **Change own password**, **My account** (read-only profile) and **admin reset password** (which also unlocks).

Users: every staff member (login, workspace, own password, profile); administrators (reset a password).

Not in this ticket: refresh tokens, token revocation on logout or deactivation, idle timeout (T-04); combined-role
rules beyond "workspaces = loan types of the person's roles" (T-05); the menu tree (T-06); the Users and Roles
screens, including the button that calls the reset endpoint (T-24); forgot password by email (T-40); 2FA.

## 2. Business rules

1. **Login id.** The request field `username` holds a user name or an email. It is trimmed. If it contains `@` it
   is matched against `user_login.email`, otherwise against `user_login.username`. Matching is case-insensitive (the
   `utf8mb4_0900_ai_ci` collation). Phone is not a login id (Assumption 7).
2. **Who can log in.** `user_login.active = 1`, the linked `users.active = 1`, `user_login.id <> 1` (the system user
   has hash `!` and is inactive anyway), and the password matches the BCrypt hash.
3. **Same answer for every credential failure.** Unknown login id, wrong password, inactive login or inactive user
   → `401 BAD_CREDENTIALS`, with the same detail text. For an unknown login id the service still runs one BCrypt
   check against a fixed dummy hash, so the response time does not reveal whether the account exists.
4. **Lockout.** Each wrong password on an existing, active login adds 1 to `failed_attempts`. When it reaches
   `app.auth.lockout.max-failures` (default **5**), the login is locked: `locked_until = now +
   app.auth.lockout.lock-minutes` (default **15**), `failed_attempts = 0`, a `LOCKED` row is written, and the
   response is `401 ACCOUNT_LOCKED`. While `locked_until > now`, every login attempt gets `401 ACCOUNT_LOCKED`
   (the password is not checked and the counter does not move). The lock ends by itself at `locked_until`, or when
   an admin resets the password (rule 15). A successful login sets `failed_attempts = 0`, `locked_until = NULL`,
   `last_login_at = now`. The counter update locks the `user_login` row (`SELECT … FOR UPDATE`), so parallel
   attempts cannot skip the limit.
5. **No access.** A person whose credentials are right but who holds no **active** role (`roles.active = 1`) →
   `403 NO_ACCESS`, a `LOGIN_FAIL` row, and the failure counter is **not** increased.
6. **Workspaces.** `workspaces(user)` = the union over the user's active roles of `{BUSINESS}`, `{GROUP}` or
   `{BUSINESS, GROUP}` (for BOTH), always ordered BUSINESS, GROUP. It is computed from the database at login,
   at workspace pick and at password change, never read from the token or the request.
7. **Token stages.** The access token has a claim `st`:
   - `PWD` (must change password): `must_reset_password = 1`. Only the account codes `account.view`,
     `account.password.change` and `account.logout` are granted.
   - `WS` (pick a workspace): password is fine and the person has **two** workspaces and has not picked one yet.
     Granted: the four account codes (rule 9).
   - `FULL`: a workspace is chosen. Granted: `GrantResolver.resolve(userId, workspace)` (T-03 rule 7) plus the four
     account codes, all with scope `ALL` for the account codes.
   A person with exactly one workspace gets a `FULL` token for it straight from login (or straight from the
   password change).
8. **Token content.** HS256 JWT signed with the key in `APP_JWT_SECRET` (base64, at least 32 bytes decoded; the app
   refuses to start otherwise). Claims: `iss` = `app.auth.token.issuer` (default `shreenidhi-microfin`), `iat`,
   `exp`, `jti` (random UUID, for T-04), `st`, `un` (username), `dn` (display name = `first_name` + space +
   `last_name`, trimmed). For `FULL` also the T-03 claims `uid`, `ws`, `br`, `pm` written by `AccessClaimsCodec`.
   For `PWD`/`WS` only `uid`. Life: `FULL` and `WS` = `app.auth.token.access-minutes` (default **720**, Assumption
   4); `PWD` = 15 minutes. Only `HS256` is accepted on read; `alg: none` and any other algorithm → 401.
9. **Account codes are implicit.** `account.view`, `account.password.change`, `account.workspace.pick` and
   `account.logout` are catalogue rows (T-03 rule 1) but every logged-in person gets them from the token stage
   (rule 7), not from roles. They are declared in `core.auth.AccountPermissions` with a constant set
   `IMPLICIT`. `account.workspace.pick` is not granted in stage `PWD`. They are also granted to `ADMIN` in the
   migration, because T-03 test I1 requires every catalogue row to be granted to `ADMIN`.
10. **Token filter.** For every request with `Authorization: Bearer <jwt>`: verify signature, `iss` and `exp`
    (injected clock, 30 seconds leeway). Then build the principal **only** through T-03's
    `AccessAuthentications.from(...)`: for `FULL` from `AccessClaimsCodec.decode(claims)`; for `PWD`/`WS` from
    `new AccessClaims(uid, null, Set.of(), implicitGrants(st))`, so `CurrentUser.loanType` is null (allowed by T-00
    rule 1). A bad, expired or unreadable token → `401 UNAUTHENTICATED` through T-00's `ProblemAuthEntryPoint`. No
    header → anonymous, so protected endpoints answer 401. The filter makes **no database call** (T-04 adds the
    deactivation cut-off).
11. **Public endpoints.** Only `POST /api/auth/login` (plus T-00's actuator health/info) is reachable without a
    token. The paths are one constant, `PublicEndpoints.PATHS`, used by `SecurityConfig` and by T-03's tests I3–I6
    as the exception list. Everything else under `/api/**` needs a token; anything outside `/api/**` and actuator
    stays `denyAll`.
12. **Workspace pick.** `POST /api/auth/workspace {choice}`: `choice` must be in `workspaces(user)`, else
    `403 WORKSPACE_NOT_ALLOWED`. Allowed from a `WS` or `FULL` token (switching), refused from `PWD` (no
    `account.workspace.pick`). Returns a new `FULL` session. The request field is `choice`, not `loanType`, because
    T-03 rule 12 bans request fields named `loanType` or `workspace`.
13. **Password policy** (`app.auth.password.*`), checked on every new password (own change, first-admin bootstrap;
    generated passwords satisfy it by construction):
    - length **10 to 64** characters, and at most 72 bytes in UTF-8 (BCrypt's limit);
    - at least one letter and at least one digit;
    - does not contain the username (case-insensitive) and is not equal to the email;
    - is not the current password.
    No expiry and no history (Assumption 6). Each failed rule is one entry in the 400 `VALIDATION_FAILED` `errors`
    list on field `newPassword`, codes `PASSWORD_LENGTH`, `PASSWORD_LETTER_DIGIT`, `PASSWORD_HAS_USERNAME`,
    `PASSWORD_REUSED`.
14. **Change own password.** `POST /api/auth/password {currentPassword, newPassword}`: wrong current password →
    `400 CURRENT_PASSWORD_WRONG` (does not count towards the lockout); policy failure → rule 13. On success: new
    BCrypt hash (strength 12), `must_reset_password = 0`, `failed_attempts = 0`, `locked_until = NULL`, a
    `PASSWORD_RESET` row, and a new session: from `PWD` → `WS` or `FULL` (rule 7); from `WS` → `WS`; from `FULL` →
    `FULL` in the same workspace, re-resolved.
15. **Admin reset.** `POST /api/users/{id}/password-reset` (action `user.password.reset`): generates a temporary
    password of 12 characters from letters and digits without look-alikes (`0 O o 1 l I`), containing at least one
    letter and one digit, with `SecureRandom`. Sets the hash, `must_reset_password = 1`, `failed_attempts = 0`,
    `locked_until = NULL`. Returns the temporary password **once** in the response (header `Cache-Control:
    no-store`); it is never stored in plain text, logged or put in an audit row. Writes a `PASSWORD_RESET`
    `login_audit` row for the target and an `audit_log` row (`sn_core`, `user_login`, target id, action `UPDATE`,
    before `{mustResetPassword, lockedUntil}`, after the same, reason `"admin password reset"`). Refused for
    `id = 1` (system) → `404 NOT_FOUND`, for an unknown or inactive user → `404 NOT_FOUND`, and for the caller's own
    account → `400 RESET_OWN_PASSWORD` (use rule 14). Existing tokens of the target stay valid until they expire
    (T-04 revokes them; Assumption 5).
16. **Logout.** `POST /api/auth/logout` → `204`, writes a `LOGOUT` row. The token is not revoked here (T-04); the
    frontend drops it.
17. **My account.** `GET /api/auth/me` returns the caller's profile (section 6): names, username, email, phone
    **masked** (T-00 masking, last 4 digits), employee code, designation, workspaces, current workspace, active roles
    (code, name, loan type), and branches of the current workspace (id, code, name; empty before a pick), last login
    time. Read-only.
18. **First admin from the environment.** At start-up `FirstAdminBootstrap` (an `ApplicationRunner`, run as the
    system user through `JobActor`):
    1. If an active user (`users.active = 1`, `id <> 1`, active login) holds an active role with `system_role = 1`
       → do nothing (log INFO "administrator present").
    2. Else, if `APP_BOOTSTRAP_ADMIN_USERNAME` or `APP_BOOTSTRAP_ADMIN_PASSWORD` is blank → log WARN "no
       administrator and no bootstrap settings: nobody can log in" and continue.
    3. Else, if the username (or `APP_BOOTSTRAP_ADMIN_EMAIL`) is already taken → log WARN naming the username, do
       nothing. An existing account is never changed by the bootstrap.
    4. Else, check the password against rule 13 (without the "current password" rule). A failure **stops start-up**
       with a message naming the failed rule, never the value.
    5. Else create in one transaction: `user_login` (username, email, BCrypt hash, `must_reset_password = 1`,
       `active = 1`), `users` (`first_name` = `APP_BOOTSTRAP_ADMIN_NAME`, default `Administrator`), one `user_role`
       per active role with `system_role = 1`, and an `audit_log` row (`users`, new id, `INSERT`, after
       `{username, roles}`, reason `"first admin from environment"`). A unique-key clash from a second app copy
       starting at the same time is caught and logged as INFO ("created by another instance").
    No role code or name appears in code or config: the bootstrap uses `system_role = 1` (T-03 rule 14).
19. **Who did it for anonymous writes.** Login happens before there is a `CurrentUser`, but it writes
    `user_login` and `login_audit`. The auth service runs those writes with `JobActor` set to the person's
    `users.id` when the login id is known, else to `SystemUser.ID`, and clears it in `finally`. This is the only
    place outside jobs that sets `JobActor` (deliberate, T-00 rule 2 note).
20. **Login audit rows.** `login_audit(login_id, username_tried, event, ip, at)`: `login_id` is NULL for an unknown
    login id; `username_tried` is the trimmed input cut to 60 characters; `ip` is `request.getRemoteAddr()` with
    `server.forward-headers-strategy: framework` (so the Front Door client address is used, T-28 restricts the
    trusted proxy); `at` from the injected clock. Events: `LOGIN_OK`, `LOGIN_FAIL`, `LOGOUT`, `LOCKED`,
    `PASSWORD_RESET` (T-07). The 5th failure writes `LOGIN_FAIL` and then `LOCKED`. The attempt rows are committed
    even though the response is an error (the service returns an outcome; the controller throws after commit).
21. **Nothing secret leaves or is logged.** Passwords, hashes, tokens and the JWT key never appear in a response
    (except rule 15's one-time temporary password), a log line or an audit row. Requests and responses of
    `/api/auth/**` carry `Cache-Control: no-store`. Request records cap `password` fields at 128 characters.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`; `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Login id is trimmed; with `@` it is an email, an alphanumeric id is the user id with phone as fallback, anything else a phone | `J/controller/AuthController.java:71-111`; label `F/components/Auth/LoginForm.jsx:105` | Changed: user name or email (rule 1; L3) |
| 2 | The loan type is a request header on login; users are looked up per loan type, so one person has one account per loan type | `J/controller/AuthController.java:62,89,97,101`; `J/model/Users.java:34-35` | No → one login, workspace pick after (decision 4) |
| 3 | The loan type is picked with a radio button before login | `F/components/Auth/LoginForm.jsx:32-34,126-130` | No → picked after login, only the allowed ones |
| 4 | Unknown user or wrong password → 401 with an empty body | `J/controller/AuthController.java:113-122` | Yes, as one `BAD_CREDENTIALS` problem (rule 3) |
| 5 | Token: JWT HS256 with claims userId, username, email; 24-hour life; no refresh | `J/controller/AuthController.java:125-130`; `J/security/JwtTokenProvider.java:14,27-28` | Changed: access claims, stages, 12 h (rule 8; T-04 shortens) |
| 6 | The signing key is a string in the source code | `J/security/JwtTokenProvider.java:13` (value not copied) | No → `APP_JWT_SECRET` from the environment |
| 7 | BCrypt with default strength | `J/config/SecurityConfig.java:51-52` | Yes, strength 12 |
| 8 | Only `/api/auth/login` is public; stateless | `J/config/SecurityConfig.java:62-65` | Yes (rule 11) |
| 9 | After login, roles are fetched with the loan type from a header, and actions with the role name from a header | `J/controller/AuthController.java:141-181,188-223` | No → grants resolved at the workspace pick (T-03 rule 7) |
| 10 | After login the user picks a role if they have more than one; the landing page depends on the role name | `F/components/Auth/LoginForm.jsx:54-70`; `F/components/Auth/AuthContext.jsx:35-45,100` | No → workspace pick; landing = first allowed menu entry (T-00 rule 17) |
| 11 | A super-admin per loan type with a fixed phone and fixed password is created at every start, plus the admin role and its actions | `J/config/AdminInitializer.java:38-42,72-76,96-115` (values not copied) | No → first admin from the environment, forced reset (rule 18) |
| 12 | More seed users with real e-mail addresses and plain passwords in the source, created at every start | `J/config/AdminUserInitializer.java:398-433` (values not copied) | No |
| 13 | Change password: old password must match (400 otherwise); new must differ from old; no other policy | `J/controller/UsersController.java:112-148` | Yes, plus the policy (rules 13, 14) |
| 14 | Change-password screen checks only that the two new fields match | `F/pages/Profile.jsx:91-114` | Yes (confirm field), plus the policy hint |
| 15 | `/me` and change-password parse the user id out of the `Authorization` header by hand | `J/controller/UsersController.java:85-110,112-130` | No → `CurrentUser` (CLAUDE.md rule 4) |
| 16 | No lockout, no login log, no active flag on users | `J/model/Users.java:11-38`; `J/controller/AuthController.java:113-122` | No → lockout, `login_audit`, `active` (rules 2, 4, 20) |
| 17 | User registration is open to any logged-in user and takes the loan type from a header | `J/controller/AuthController.java:48-54` | Not here: user creation is T-24, behind an action |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | One account per loan type; loan type picked before login | One login; workspace picked after login from the person's roles | Decision 4; features A1, A2 |
| 2 | Role pick after login | No role pick: all active roles of the workspace combine, widest scope wins | Decision 5; T-03 rule 7 |
| 3 | Login by user id, email or phone | User name or email | L3 suggestion (Assumption 7) |
| 4 | Fixed seed users and passwords at every start | One first admin from environment settings, forced change at first login | features A11; CLAUDE.md rule 8 |
| 5 | Key in source, 24 h token, claims without permissions | Key from the environment, 12 h token with T-03 access claims and a stage | architecture §8; X4 |
| 6 | No password policy | 10–64 characters, letter and digit, not the username, not the current one | L1 suggestion (Assumption 6) |
| 7 | No lockout | 5 failures → locked 15 minutes; admin reset unlocks | L1 suggestion |
| 8 | No login log | `login_audit` for every login, failure, lock, logout, password change | L5 (T-07) |
| 9 | No admin reset (features A6) | Admin reset with a one-time temporary password | order-of-work T-40 row: "admin reset ships in T-01" |
| 10 | Profile editable by the user | My account is read-only; staff details are edited on the Users screen | Keeps one form for user data (T-24) |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.login_audit` | Changed (check) | CHECK on `event` |
| `sn_core.permission` | Changed (data) | 5 rows: `account.view`, `account.password.change`, `account.workspace.pick`, `account.logout`, `user.password.reset` |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × the 5 new rows, scope `ALL` |

No new tables or columns: T-07 already has `user_login` (`failed_attempts`, `locked_until`,
`must_reset_password`, `last_login_at`, `active`), `users`, `user_role`, `user_branch` and `login_audit`. The first
admin is **not** seeded by Flyway (rule 18).

Version: T-00 = V1, T-07 = V2, T-03 = V3, T-47 = V4, T-32 = V5 are merged on `develop`, so at build time this ticket uses **V6** (`V6__T-01_login_account_permissions.sql`; renumbered from V5 on 2026-12-09 when T-32 merged first).

```sql
-- backend/src/main/resources/db/migration/V6__T-01_login_account_permissions.sql
-- T-01: login audit event check; account and password-reset permissions, granted to ADMIN (T-03 rule 14).
-- created_by = 1 (system user, T-07). No users are seeded: the first admin comes from the environment.

ALTER TABLE sn_core.login_audit
    ADD CONSTRAINT ck_login_audit_event
        CHECK (event IN ('LOGIN_OK', 'LOGIN_FAIL', 'LOGOUT', 'LOCKED', 'PASSWORD_RESET'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.view',        'SCREEN', NULL, 'My account',                                       'BOTH', 800, 0, @now, 1),
 ('user.password.reset', 'API',    NULL, 'Reset a user''s password and unlock the account',  'BOTH', 810, 0, @now, 1);

SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.password.change', 'API', @account, 'Change own password',         'BOTH', 801, 0, @now, 1),
 ('account.workspace.pick',  'API', @account, 'Pick or switch the workspace', 'BOTH', 802, 0, @now, 1),
 ('account.logout',          'API', @account, 'Log out',                      'BOTH', 803, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('account.view', 'account.password.change', 'account.workspace.pick', 'account.logout',
                  'user.password.reset')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
```

**Action seeds** (`sn_core.permission`, `role_permission`): the 5 rows above; `ADMIN` gets all 5 with scope `ALL`.
The four `account.*` codes are implicit for every logged-in person (rule 9); only `user.password.reset` is a
real grant, held by `ADMIN` until T-24 lets an admin give it to other roles.

**Configuration** (no values in the repo; names added to `.env.example` and `docs/developer-setup.md`):

| Env var | Property | Default | Notes |
|---|---|---|---|
| `APP_JWT_SECRET` | `app.auth.token.secret` | none, required | base64, ≥ 32 bytes; Key Vault in production (T-28) |
| `APP_ACCESS_TOKEN_MINUTES` | `app.auth.token.access-minutes` | 720 | T-04 lowers it when refresh lands |
| — | `app.auth.token.issuer` | `shreenidhi-microfin` | |
| — | `app.auth.lockout.max-failures` / `lock-minutes` | 5 / 15 | |
| — | `app.auth.password.min-length` / `max-length` | 10 / 64 | |
| `APP_BOOTSTRAP_ADMIN_USERNAME` | `app.auth.bootstrap-admin.username` | blank | rule 18 |
| `APP_BOOTSTRAP_ADMIN_EMAIL` | `…email` | blank | optional |
| `APP_BOOTSTRAP_ADMIN_NAME` | `…name` | `Administrator` | |
| `APP_BOOTSTRAP_ADMIN_PASSWORD` | `…password` | blank | temporary; must meet rule 13; remove from Key Vault after first login |

Tests generate a random key per run with `@DynamicPropertySource`; no key is committed.

**Data from legacy** (input for T-46; nothing is copied here):

| Legacy | New | Check |
|---|---|---|
| `users` rows of both loan types (one person can have two) | one `user_login` + `users` per person, merged by email, else by phone | count of distinct persons = count of `users` (excluding id 1) |
| `users.user_id` (`10000 + id`), `username` (from names, not unique) | `user_login.username` = the legacy `user_id` of the business account, else the group one (Open question 3) | every migrated person can be found by the old id |
| `users.email`, `phone_no` | `user_login.email`, `phone` | duplicates listed by hand before copying |
| `users.password` | **not copied**: `password_hash = '!'`, `must_reset_password = 1` (T-07) | no legacy hash in `sn_core` |
| `user_role_mapping` (both loan types) | `user_role` to the mapped roles | per person: legacy role count vs new |
| legacy seed users (super-admin, hard-coded users) | not copied | — |

Because legacy hashes are not copied, every migrated person needs a temporary password at the switch: the
admin uses the reset endpoint per person (or T-46 adds a one-off bulk reset; Open question 3).

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `AccessTokenProperties` | `common.security.token` | New | `@ConfigurationProperties("app.auth.token")`: `secret`, `issuer`, `accessMinutes`; validated at start (rule 8) |
| `TokenStage` | `common.security.token` | New | enum `PWD, WS, FULL` |
| `AccessTokenCodec` | `common.security.token` | New | `IssuedToken encode(TokenStage, Long userId, String username, String displayName, AccessClaims full /* null unless FULL */)`; `DecodedToken decode(String jwt)` → stage, uid, un, dn, claims map; throws `UnauthenticatedException`. Uses Nimbus (`spring-boot-starter-oauth2-resource-server` dependency) `NimbusJwtEncoder`/`NimbusJwtDecoder` with HS256 only, the injected `Clock`, leeway 30 s |
| `IssuedToken` | `common.security.token` | New | `record(String token, OffsetDateTime expiresAt)` |
| `ImplicitGrants` | `common.security.token` | New | `Map<String, DataScope> forStage(TokenStage)` — the account codes as string constants mirrored from `AccountPermissions` (common cannot import core; test U6 keeps them equal) |
| `AccessTokenFilter` | `common.security.token` | New | `OncePerRequestFilter` before `AuthorizationFilter`; rule 10 |
| `PublicEndpoints` | `common.security` | New | `PATHS = List.of("/api/auth/login")` |
| `SecurityConfig` | `common.security` | Changed | public = `PublicEndpoints.PATHS` (POST) + actuator health/info; `/api/**` authenticated; rest `denyAll`; registers `AccessTokenFilter`; `Cache-Control: no-store` header writer for `/api/auth/**` |
| `AccountPermissions` | `core.auth` | New | `ACCOUNT_VIEW`, `ACCOUNT_PASSWORD_CHANGE`, `ACCOUNT_WORKSPACE_PICK`, `ACCOUNT_LOGOUT`, each `@PermissionDef` as in section 5; `IMPLICIT` set |
| `CorePermissions` | `core.identity` | Changed | `USER_PASSWORD_RESET = "user.password.reset"` with `@PermissionDef(API, …, sortOrder 810)` |
| `AuthProperties` | `core.auth` | New | `@ConfigurationProperties("app.auth")`: `lockout.maxFailures`, `lockout.lockMinutes`, `password.minLength`, `password.maxLength`, `bootstrapAdmin.{username,email,name,password}` |
| `PasswordPolicy` | `core.auth` | New | `List<PolicyViolation> check(String candidate, String username, String email, String currentHash /* nullable */)` |
| `TemporaryPasswords` | `core.auth` | New | `String generate()` (rule 15) |
| `FieldValidationException` | `common.error` | New | `(List<FieldError> errors)` → 400 `VALIDATION_FAILED` with the same `errors` list as Bean Validation; one more case in T-00's `ApiExceptionHandler`. `PasswordService` throws it for rule 13 |
| `PasswordConfig` | `core.auth` | New | `PasswordEncoder` bean = `BCryptPasswordEncoder(12)`; `DUMMY_HASH` computed once at start |
| `Workspaces` | `core.auth` | New | `List<LoanType> of(Long userId)` (rule 6) via `UserRoleRepository.findActiveRoleLoanTypes(userId)` |
| `LoginService` | `core.auth` | New | `LoginOutcome attempt(String loginId, String password, String ip)` `@Transactional` (rules 1–5, 19, 20) |
| `LoginOutcome` | `core.auth` | New | sealed: `Success(SessionView)`, `BadCredentials`, `Locked`, `NoAccess` |
| `SessionService` | `core.auth` | New | `SessionView open(Long userId)` (picks stage per rule 7), `SessionView pick(Long userId, LoanType choice)`; uses `GrantResolver`, `Workspaces`, `AccessTokenCodec`. > CHANGED during build: the planned `reissue(CurrentUser)` wrapper was dropped; `PasswordService.changeOwn` reissues directly via `open` / `pick` (same behaviour, one method fewer) |
| `PasswordService` | `core.auth` | New | `SessionView changeOwn(CurrentUser, String current, String next, String ip)`; `String adminReset(Long targetUserId, CurrentUser admin, String ip)` |
| `LoginAuditWriter` | `core.auth` | New | `void write(Long loginId, String usernameTried, LoginEvent event, String ip)` |
| `FirstAdminBootstrap` | `core.auth` | New | `ApplicationRunner` (rule 18) |
| `ProfileService` | `core.auth` | New | `ProfileView me(CurrentUser)` |
| `AuthController` | `core.auth.api` | New | 6 endpoints (section 7) |
| `UserPasswordController` | `core.identity.api` | New | `POST /api/users/{id}/password-reset` |
| `LoginRequest` | `core.auth.api` | New | `record(@NotBlank @Size(max=120) String username, @NotBlank @Size(max=128) String password)` |
| `WorkspacePickRequest` | `core.auth.api` | New | `record(@NotNull LoanType choice)` |
| `ChangePasswordRequest` | `core.auth.api` | New | `record(@NotBlank @Size(max=128) String currentPassword, @NotBlank @Size(max=128) String newPassword)` |
| `SessionView` | `core.auth.api` | New | `record(String accessToken, OffsetDateTime expiresAt, SessionUser user, LoanType workspace /* null */, List<String> actions /* sorted */, boolean mustResetPassword)`; `SessionUser(Long id, String username, String displayName, List<LoanType> workspaces, List<Long> branchIds)` |
| `ProfileView` | `core.auth.api` | New | `record(Long id, String username, String firstName, String lastName, String displayName, String email, String phoneMasked, String employeeCode, String designation, List<LoanType> workspaces, LoanType workspace, List<RoleRef> roles, List<BranchRef> branches, OffsetDateTime lastLoginAt)`; `RoleRef(code, name, loanType)`, `BranchRef(id, code, name)` |
| `TemporaryPasswordView` | `core.identity.api` | New | `record(String temporaryPassword)` |
| Repository methods | `core.identity.domain` | New | `UserLoginRepository.findForLoginByUsername(String)` / `findForLoginByEmail(String)` with `@Lock(PESSIMISTIC_WRITE)`; `UserRoleRepository.findActiveRoleLoanTypes(Long userId)`, `existsActiveSystemAdmin()`, `RoleRepository.findAllBySystemRoleTrueAndActiveTrue()`; `UserRepository.findByLoginId(Long)` |

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| `Session` | `shared/api/types.ts` | adds `expiresAt: string` and `mustResetPassword: boolean` |
| `authApi` | `features/core/auth/authApi.ts` | New: `login`, `pickWorkspace(choice)`, `changePassword`, `me`, `logout` |
| `authSlice` | `features/core/auth/authSlice.ts` | `sessionStarted` used for every session response (login, pick, password change); `loggedOut` after the logout call (even when it fails) |
| `RequireAuth` | `app/routing/RequireAuth.tsx` | session with `mustResetPassword` → `/change-password` for every route except `/change-password` |
| `PasswordForm` | `features/core/auth/PasswordForm.tsx` | New: current, new, confirm; policy hint; maps `errors[].code` to messages |
| `ChangePasswordPage` | `features/core/auth/ChangePasswordPage.tsx` | New: forced change, outside the app layout |
| `AccountPage` | `features/core/account/AccountPage.tsx` | New: profile (read-only) + `PasswordForm` + "Switch workspace" when two workspaces |
| `LoginPage` | `features/core/auth/LoginPage.tsx` | label "User name or email"; error codes of rule 3–5 |
| `SelectWorkspacePage` | `features/core/auth/SelectWorkspacePage.tsx` | posts `{choice}`; shows only `user.workspaces` |
| `AppLayout` | `app/layout/AppLayout.tsx` | top-bar user menu: My account, Switch workspace (if two), Log out |
| i18n | `shared/i18n/en/{auth,account,errors}.json` | new strings; error codes `BAD_CREDENTIALS`, `ACCOUNT_LOCKED`, `NO_ACCESS`, `WORKSPACE_NOT_ALLOWED`, `CURRENT_PASSWORD_WRONG`, `RESET_OWN_PASSWORD`, the four `PASSWORD_*` codes |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| POST | `/api/auth/login` | **public** (`PublicEndpoints`, rule 11) | `LoginRequest` | 200 `SessionView` (stage per rule 7) | 400 `VALIDATION_FAILED`; 401 `BAD_CREDENTIALS`, `ACCOUNT_LOCKED`; 403 `NO_ACCESS` |
| POST | `/api/auth/workspace` | `account.workspace.pick` | `WorkspacePickRequest` | 200 `SessionView` (`FULL`) | 400; 401; 403 `FORBIDDEN` (stage PWD), `WORKSPACE_NOT_ALLOWED`, `NO_ACCESS` (roles gone) |
| POST | `/api/auth/password` | `account.password.change` | `ChangePasswordRequest` | 200 `SessionView` | 400 `VALIDATION_FAILED` (policy), `CURRENT_PASSWORD_WRONG`; 401; 403 |
| GET | `/api/auth/me` | `account.view` | — | 200 `ProfileView` | 401; 403 |
| POST | `/api/auth/logout` | `account.logout` | — | 204 | 401; 403 |
| POST | `/api/users/{id}/password-reset` | `user.password.reset` | — | 200 `TemporaryPasswordView` | 400 `RESET_OWN_PASSWORD`; 401; 403; 404 `NOT_FOUND` |

Acting user comes from the security context, never from the payload. Example `SessionView` (made-up data):

```json
{"accessToken":"eyJ…","expiresAt":"2026-12-05T09:30:00+05:30",
 "user":{"id":7,"username":"asha.k","displayName":"Asha K","workspaces":["BUSINESS","GROUP"],"branchIds":[]},
 "workspace":null,
 "actions":["account.logout","account.password.change","account.view","account.workspace.pick"],
 "mustResetPassword":false}
```

## 8. Service logic

**`LoginService.attempt(loginId, password, ip)`** (one transaction; the controller throws after it commits):
1. `id = loginId.trim()`; look up with `PESSIMISTIC_WRITE` by email (contains `@`) or username.
2. Not found → `encoder.matches(password, DUMMY_HASH)`; actor = system; `LOGIN_FAIL` (login_id NULL) →
   `BadCredentials`.
3. Actor = `users.id` of the row. If `locked_until > now` → `encoder.matches(password, DUMMY_HASH)` (timing);
   `LOGIN_FAIL` → `Locked`.
4. If `id = 1`, login inactive or user inactive → `encoder.matches(password, hash)`; `LOGIN_FAIL` →
   `BadCredentials` (counter unchanged).
5. If the password does not match → `failed_attempts + 1`; `LOGIN_FAIL`. If it reaches `maxFailures` →
   `locked_until = now + lockMinutes`, `failed_attempts = 0`, `LOCKED` → `Locked`. Else → `BadCredentials`.
6. `ws = Workspaces.of(userId)`. Empty → `LOGIN_FAIL` → `NoAccess`.
7. `failed_attempts = 0`, `locked_until = NULL`, `last_login_at = now`; `LOGIN_OK`.
8. `Success(SessionService.open(userId))`.

**`SessionService.open(userId)`**: `must_reset_password = 1` → stage `PWD`, workspace null, actions = implicit
(PWD). Else `ws = Workspaces.of(userId)`: one → `pick(userId, ws[0])`; two → stage `WS`, actions = implicit (WS);
none → `NoAccessException` (403 `NO_ACCESS`).

**`SessionService.pick(userId, choice)`**: `choice ∉ Workspaces.of(userId)` → `ForbiddenException
("WORKSPACE_NOT_ALLOWED")`. `g = GrantResolver.resolve(userId, choice)`; `grants = g.grants ∪ implicit(FULL)`;
token `FULL` with `new AccessClaims(userId, choice, g.branchIds, grants)`; `actions` = sorted grant codes;
`user.branchIds` = sorted `g.branchIds`. No log line lists the grants.

**`PasswordService.changeOwn(u, current, next, ip)`** (transaction): load login by `u.userId()`'s `login_id`;
`!matches(current)` → `RuleViolationException("CURRENT_PASSWORD_WRONG")`; `PasswordPolicy.check(next, username,
email, hash)` non-empty → `FieldValidationException` with the list; save hash, `must_reset_password = 0`, counters
cleared; `PASSWORD_RESET` row; return `u.loanType() == null ? open(userId) : pick(userId, u.loanType())`.

**`PasswordService.adminReset(targetUserId, admin, ip)`** (transaction): rule 15, in this order: system id or
missing/inactive → 404; `targetUserId == admin.userId()` → 400; generate; save; `login_audit`; `audit_log` via
`AuditLogService.record` (T-07). Returns the plain temporary password to the controller only.

**`AccessTokenFilter`**: no `Authorization` header or not `Bearer ` → continue anonymous. Else `decode`; on
`UnauthenticatedException` → clear the context and call the entry point (401). Else build the `Authentication`
per rule 10 and set it on a fresh `SecurityContext`.

**`FirstAdminBootstrap.run`**: rule 18, inside `JobActor.set(SystemUser.ID)` / `finally clear()`, in its own
transaction. Never logs the password or the email.

No stage or loan status values are involved.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `features/core/auth/LoginPage.tsx` (changed), `SelectWorkspacePage.tsx` (changed), `ChangePasswordPage.tsx` (new), `features/core/account/AccountPage.tsx` (new), `app/layout/AppLayout.tsx` (user menu) |
| Route + required action | `/login`: none. `/select-workspace`: logged in. `/change-password`: logged in (any stage). `/app/account`: `account.view` |
| Menu entry | No drawer entry. Top-bar user menu: "My account" (`/app/account`), "Switch workspace" (shown when `user.workspaces.length > 1`, goes to `/select-workspace`), "Log out" |
| Replaces legacy screens | `LoginForm.jsx` / `WebLogin.jsx` / `NativeLogin.jsx` (loan-type radio removed), `SelectRole*.jsx` (already replaced by the T-00 workspace page), `pages/Profile.jsx` (read-only profile + change password) |

Behaviour:
- **Login**: fields "User name or email" and "Password"; on 401/403 the banner shows the text for the problem
  `code`. On success: `mustResetPassword` → `/change-password`; else T-00 rule 17 (workspace page or landing).
- **Change password** (forced): explains why ("Set your own password to continue"), `PasswordForm`, and a "Log
  out" link. On success the returned session replaces the old one and the T-00 flow continues.
- **PasswordForm**: current, new, confirm. Client checks only "confirm equals new" and shows the policy hint
  ("At least 10 characters, with a letter and a digit, not containing your user name"). Server `errors[]` are shown
  under "New password", one line per code. Submit is disabled while the call runs.
- **My account**: name, user name, email, phone (masked), employee code, designation, workspace chip, roles,
  branches, last login (`dd-MM-yyyy HH:mm`, IST, T-00 formatter); below it the same `PasswordForm`. Success shows a
  snackbar and keeps the user logged in with the new session.
- **Log out**: calls `POST /api/auth/logout`, then clears the session whatever the result, then `/login`.
- All text through i18n; from T-01 the eslint rule `i18next/no-literal-string` is an **error** (T-00 rule 19).

## 10. Edge cases

- Login id with spaces around it → trimmed; email in another case → found.
- Email that two accounts share → impossible: `uk_user_login_email`. Email NULL on many accounts → allowed (MySQL
  unique ignores NULL); such people log in by user name.
- A username that contains `@` → can only log in by email (rule 1). User creation in T-24 must refuse `@` in
  usernames (note for T-24).
- 10 wrong passwords sent at once for one login → row lock serialises them; exactly one `LOCKED` row; the rest
  answer `ACCOUNT_LOCKED`.
- Lock expires during a request → `locked_until <= now` is treated as unlocked; the counter starts from 0.
- Right password while locked → still `ACCOUNT_LOCKED` (rule 4).
- Admin resets a locked person → unlocked at once; they log in with the temporary password, then must change it.
- Person whose last active role is deactivated after login → keeps the token until it expires (T-04); a later
  workspace pick or password change re-checks and answers `403 NO_ACCESS`.
- Person with a BOTH role and a GROUP role → workspaces `[BUSINESS, GROUP]`.
- Role active but with no permission in the chosen workspace → `FULL` token with only the account codes; the
  frontend lands on `/unauthorized` except My account (T-00 rule 17).
- `PWD` token used on any other endpoint → 403 `FORBIDDEN` (the code is not in its authorities).
- Token signed with another key, edited payload, expired, `alg: none` → 401.
- `APP_JWT_SECRET` missing or shorter than 32 bytes → the app does not start.
- Bootstrap settings left in place after the admin changed the password → step 1 finds the admin; nothing happens.
- Bootstrap admin later deactivated and no other admin → next start with the settings present: username taken →
  WARN, nothing happens (rule 18.3). Recovery is a new bootstrap username (documented in developer-setup).
- Two app copies start together on an empty DB → one creates the admin, the other logs INFO.
- Password with multi-byte characters → the 72-byte limit applies (rule 13).
- Very long username or password in the request → 400 `VALIDATION_FAILED` before any lookup.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `PasswordPolicyTest` | `abc12` → `PASSWORD_LENGTH`; `abcdefghijk` → `PASSWORD_LETTER_DIGIT`; `asha.k2026x` with username `Asha.K` → `PASSWORD_HAS_USERNAME`; equal to current (BCrypt match) → `PASSWORD_REUSED`; 65 chars → `PASSWORD_LENGTH`; 30 three-byte characters plus digits (> 72 bytes) → `PASSWORD_LENGTH`; `Tulip2026river` → none |
| U2 | `TemporaryPasswordsTest` | 1 000 generated: length 12, no look-alikes, each passes `PasswordPolicy` for username `asha.k`; no two equal |
| U3 | `AccessTokenCodecTest` (fixed clock, random key) | encode FULL → decode gives the same `AccessClaims`, `st`, `un`, `dn`; PWD token has only `uid`; `exp` = now + 720 min (PWD 15); expired + 31 s → `UnauthenticatedException`; altered payload → same; other key → same; header `alg: none` → same; key of 16 bytes → properties validation fails |
| U4 | `ImplicitGrantsTest` | PWD → `{account.view, account.password.change, account.logout}`; WS and FULL → the four codes, all `ALL` |
| U5 | `WorkspacesTest` (mocked repo) | `[BUSINESS]` → `[BUSINESS]`; `[BOTH]` → `[BUSINESS, GROUP]`; `[GROUP, BUSINESS]` → `[BUSINESS, GROUP]`; `[]` → `[]` |
| U6 | `AccountPermissionsTest` | `ImplicitGrants` codes = `AccountPermissions.IMPLICIT` |
| U7 | `LoginServiceTest` (mocks, fixed clock) | unknown id calls `matches` once against `DUMMY_HASH`; 4th failure → `BadCredentials`, 5th → `Locked` with `locked_until = now + 15 min` and counter 0; locked → no counter change |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action. Users, roles
and branches are made-up rows inserted by each test.

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V6 on an empty DB | — | 5 new `permission` rows with the parents of section 5; each granted to `ADMIN` scope `ALL`; inserting `login_audit.event = 'X'` fails; T-03 I1 and I2 still pass; no `user_login` row except id 1 |
| I2 | `POST /api/auth/login` by username | person with a BUSINESS role | 200, `workspace = BUSINESS`, `mustResetPassword false`, actions = role grants + 4 account codes; token decodes to `FULL`; `last_login_at` set; `LOGIN_OK` row with `ip`; `Cache-Control: no-store` |
| I3 | login with `"  Asha.K@Example.TEST  "` | same person, email `asha.k@example.test` | 200 |
| I4 | wrong password | person | 401 `BAD_CREDENTIALS`; `failed_attempts = 1`; `LOGIN_FAIL` |
| I5 | 5 wrong, then right | person | 5th → 401 `ACCOUNT_LOCKED`, `LOGIN_FAIL` + `LOCKED` rows; right password → `ACCOUNT_LOCKED`; clock + 15 min → 200 |
| I6 | unknown id; inactive login; inactive user; `system` | — | all 401 `BAD_CREDENTIALS` with identical body except `requestId`; unknown → row with `login_id` NULL |
| I7 | login, no active role | person whose only role is inactive | 403 `NO_ACCESS`; counter 0 |
| I8 | login with `must_reset_password = 1` | person | `mustResetPassword true`, stage PWD; with that token `GET /api/permissions` → 403 even when the person holds `ADMIN`; `POST /api/auth/workspace` → 403; `POST /api/auth/password` valid → 200 FULL or WS session, flag 0, `PASSWORD_RESET` row |
| I9 | `POST /api/auth/password` | FULL person | wrong current → 400 `CURRENT_PASSWORD_WRONG`, counter unchanged; `short1` → 400 `VALIDATION_FAILED` with `PASSWORD_LENGTH`; current reused → `PASSWORD_REUSED`; valid → 200, same workspace, old password refused at login, new accepted |
| I10 | login then `POST /api/auth/workspace {choice: GROUP}` | person holding a BOTH role and a GROUP role, branches: 1 BUSINESS, 1 GROUP | login → `workspace null`, stage WS, `branchIds []`; pick → `workspace GROUP`, `branchIds` = the GROUP branch; switch to BUSINESS from the FULL token → 200 |
| I11 | `POST /api/auth/workspace {choice: GROUP}` | person with BUSINESS roles only | 403 `WORKSPACE_NOT_ALLOWED` |
| I12 | any protected call with: another key; edited payload; expired (clock + 721 min); `alg none`; `Bearer garbage` | — | 401 `UNAUTHENTICATED` problem |
| I13 | `GET /api/auth/me` | FULL person with phone `9000012345` | 200; `phoneMasked` ends with `2345` and does not contain the first 6 digits; roles and branches of the workspace; no `passwordHash` field anywhere in the JSON |
| I14 | `POST /api/auth/logout` | FULL person | 204; `LOGOUT` row |
| I15 | `POST /api/users/{id}/password-reset` | `ADMIN` holder, target locked | 200 12-char password; target `must_reset_password 1`, unlocked; old password refused, temporary accepted with `mustResetPassword true`; `audit_log` row `UPDATE` on `user_login` whose JSON contains no password; `PASSWORD_RESET` row; `Cache-Control: no-store` |
| I16 | reset of id 1, unknown id, own id | `ADMIN` holder | 404, 404, 400 `RESET_OWN_PASSWORD` |
| I17 | Generic T-03 I4–I6 over all handlers | — | the 5 new endpoints answer 401 without a token and 403 without their code; `/api/auth/login` is skipped only because it is in `PublicEndpoints.PATHS`; T-03 I3 accepts no other exception |
| I18 | `FirstAdminBootstrapIT`: start with `APP_BOOTSTRAP_ADMIN_*` set on an empty DB | — | one admin login, `must_reset_password 1`, `user_role` = every active `system_role = 1` role, `audit_log` INSERT row; restart → still one; weak password → context fails naming `PASSWORD_LENGTH`; settings blank → no user, WARN logged; captured log never contains the password value |
| I19 | 10 parallel wrong logins for one person | — | exactly one `LOCKED` row; `locked_until` set; `failed_attempts 0` |
| I20 | Context start without `APP_JWT_SECRET` | — | fails with a message naming `app.auth.token.secret` |
| I21 | Log capture over I2–I15 | — | no log line contains a password, a hash, a JWT or the key |

**Playwright (`frontend/e2e/T-01-login-workspace.spec.ts`)**, API mocked with `page.route` as in T-00

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | anonymous | open `/login` | field label "User name or email"; no loan-type radio |
| P2 | anonymous | login, mock 401 `ACCOUNT_LOCKED` | banner shows the locked text; stays on `/login` |
| P3 | anonymous | login, mock 403 `NO_ACCESS` | banner shows the no-access text |
| P4 | must reset | login (mock `mustResetPassword true`) | lands on `/change-password`; opening `/app/home` returns to `/change-password` |
| P5 | must reset | submit with confirm ≠ new | inline error; no request sent |
| P6 | must reset | submit, mock 400 with `PASSWORD_LENGTH` and `PASSWORD_LETTER_DIGIT` | both messages under "New password" |
| P7 | must reset | submit, mock 200 WS session | `/select-workspace`; pick Group → request body is `{"choice":"GROUP"}` |
| P8 | FULL user | user menu → My account | profile shows masked phone and roles; change password success → snackbar, still on page, new token stored |
| P9 | FULL user, two workspaces | user menu → Switch workspace | `/select-workspace` with both cards; one-workspace user sees no menu item |
| P10 | FULL user | user menu → Log out | `POST /api/auth/logout` called; `sn.session` removed; `/login`; also when the mock answers 500 |

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Fresh local DB, `.env` with the bootstrap settings, start the app, log in as the bootstrap admin | forced change, then workspace pick (ADMIN is BOTH), Home |
| M2 | Remove the bootstrap settings, restart | starts; INFO "administrator present" |

## 12. Rollback

Code: revert the PR.

DB (Flyway has no undo; run by hand, then delete the V6 row from `flyway_schema_history`):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('account.view', 'account.password.change', 'account.workspace.pick', 'account.logout',
                  'user.password.reset');
DELETE FROM sn_core.permission
 WHERE code IN ('account.password.change', 'account.workspace.pick', 'account.logout');
DELETE FROM sn_core.permission WHERE code IN ('account.view', 'user.password.reset');
ALTER TABLE sn_core.login_audit DROP CHECK ck_login_audit_event;
```
Data impact: accounts created by the bootstrap and `login_audit` rows stay (they are valid T-07 rows). Without this
ticket nobody can log in again (T-00 deny-all).

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md`: `ck_login_audit_event`; no seeded users; first admin from the environment
- [ ] `docs/base/api.md`: the six endpoints, `SessionView`, `ProfileView`, error codes; workspace pick body `{choice}`
- [ ] `docs/base/screens.md`: Login (changed), Change password, My account, user menu
- [ ] `docs/architecture.md` §8: token stages, implicit account codes, HS256 key from the environment (X4 answered for T-01; refresh in T-04)
- [ ] `docs/developer-setup.md`: the env vars of section 5; how to create the first admin locally; recovery when the admin is lost
- [ ] `docs/features/T-00-shared-pieces/spec.md` note: login contract confirmed with `expiresAt`, `mustResetPassword` and `{choice}`
- [ ] `docs/KNOWN_GAPS.md`: none expected

## 14. Assumptions

1. **T-07, T-03 and T-00 are APPROVED and on `main` as specs, not built.** The owner confirmed on 2026-12-04 that
   this is enough to write the spec. `/build T-01` must not start until T-00, T-07 and T-03 are merged to
   `develop`; re-check table, column and class names against the merged code first.
2. **Migration V6** follows T-32's V5. If the build order changes, renumber at build time.
3. **No refresh token, no revocation here.** T-04 adds the refresh token (`sn_core.refresh_token` from T-07),
   revocation on logout and deactivation, and the idle timeout, and then lowers the access life.
4. **Access token life 12 hours** until T-04, so office staff do not log in again during a working day. Legacy was
   24 hours.
5. **Reset and deactivation do not cut existing tokens** until T-04 (at most 12 hours). Accepted for the gap
   between T-01 and T-04, which are built back to back.
6. **Password policy = L1 suggestion**: 10+ characters, lockout after 5 failures, no expiry; plus "letter and
   digit" and "not the username". No password history (it would need a new table). 2FA later.
7. **Login id = L3 suggestion**: user name or email; phone later.
8. **Account codes are implicit** (rule 9) rather than granted per role: every person must be able to change their
   password and pick a workspace whatever their roles. T-24's tree picker should hide `account.*` (note for T-24).
9. **Workspaces come only from role loan types** (decision 5). `users.default_workspace` is used by T-05 (default workspace, rules 6-9); superseded there.
10. **Same origin.** The frontend calls `/api` on the same host (Front Door in production, the Vite proxy in
    development), so no CORS set-up is added.
11. **Token in `localStorage`** as T-00 decided (`sn.session`), sent as a Bearer header; no cookie, so no CSRF
    token is needed. T-04 may revisit with the refresh token.
12. **`spring-boot-starter-oauth2-resource-server`** is added only for Nimbus JWT encode/decode; the token filter is
    ours, so the principal goes through `AccessAuthentications.from` (T-03 rule 10).

## 15. Open questions

1. **Lockout message.** `ACCOUNT_LOCKED` tells the caller the account exists (5 tries reveal it). Suggestion: keep
   it, because staff need to know to call the admin, and the app is not public. The alternative is
   `BAD_CREDENTIALS` for locked accounts too.
2. **Admin reset: generated or typed temporary password?** Suggestion: generated, shown once to the admin, who
   passes it on by phone. Email delivery comes with T-40.
3. **Migrated staff logins (T-46).** Suggestion: `username` = the legacy numeric user id (the id staff type
   today), and a one-off bulk reset at the switch that lists temporary passwords for the admin. Or every person
   is reset by hand on the Users screen.
4. **Who else may reset passwords?** Suggestion: only roles granted `user.password.reset` (ADMIN at first);
   `scope_applies = 0` for now. If branch managers should reset their branch's staff, T-24 turns on the scope.
5. **Rate limit by IP** (many accounts tried from one address)? Suggestion: not in release 1; Front Door's
   firewall rate rule covers it at T-28.
