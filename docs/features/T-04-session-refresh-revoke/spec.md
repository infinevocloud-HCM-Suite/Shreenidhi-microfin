# T-04 — Short-lived token with refresh; revoke on logout or deactivation; idle timeout

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A6) — `docs/order-of-work.md` |
| Loan type | Both (sessions in `sn_core`) |
| Branch | `feature/T-04-session-refresh-revoke` (from `develop`) |
| PR | #33 (review fixes; build commits were pushed to `develop` directly on 2026-12-09), merged 2026-12-10, `main` fast-forwarded |
| Depends on | T-01 (MERGED, PR #30), T-00, T-07, T-03, T-32 (all MERGED). Open question L2 answered by the owner on 2026-12-04: the suggested answer (Assumption 2) |
| Approved by / date | Owner, 2026-12-04 |

> **CHANGED during build (2026-12-09; items 1-4 approved by the owner at review, 2026-12-10):**
> 1. Migration renumbered from `V6` to **`V7`** because `T-32` merged as `V5` and `T-01` merged as `V6`.
> 2. Added `AppSettingValidator` hook in `core.settings` (`AppSettingsImpl`) implemented by `SessionSettingsValidator` in `core.auth` throwing `FieldValidationException` (`400 VALIDATION_FAILED`) so `core.settings` remains independent of `core.auth`.
> 3. Entity timestamps in `RefreshToken` (`sessionStartedAt`) and `UserLogin` (`sessionsValidAfter`) use IST `LocalDateTime` matching `T-01` (`V2`/`V6` Hibernate `validate`), while API DTOs emit `OffsetDateTime` (`+05:30`). Repository and `revoke` signatures take `LocalDateTime`, not `Instant`.
> 4. Review 2026-12-10: `RefreshService` locks `user_login` **before** the token row (same order as `SessionRevoker`), see §8. Signatures as built: `SessionService.open(login, user, ctx)`, `pick(userId, choice, sid, ctx)`, `SessionStore.enforceLimit(loginId, username, ip)`; `RefreshService` uses a `TransactionTemplate` (same effect as `@Transactional`). Rule 19: the client refreshes on every `TOKEN_EXPIRED` except from `/auth/login|workspace|password|logout|refresh` (so `/auth/me` is retried). Rule 21: the idle redirect is `/login?reason=idle&minutes={n}`.

## 1. Requirement

Today a login token lasts 24 hours and cannot be stopped. A stolen token works for a day, a person who is
deactivated keeps working until the token runs out, and logging out only deletes the token in the browser
(`docs/review/01-review.md:53`). T-01 shortens nothing: it issues a 12-hour token and says "T-04 revokes".

This ticket gives the new app:

1. A **short access token** (15 minutes) plus a **refresh token** that the server stores and can revoke.
2. **Logout** ends the session on the server, not only in the browser.
3. **Cut-off**: deactivating a person, resetting their password, or an admin ending their sessions stops their
   access within about 30 seconds, on every device.
4. **Idle timeout** (L2, decided 2026-12-04): 30 minutes without use in the office (web), 12 hours on the agents'
   phone app. A session also ends after 12 hours in any case.
5. **At most 2 sessions per person**. A third login ends the oldest one.
6. **Admins can see and end a person's sessions** (API now; the button is on the Users screen, T-24).

Users: every staff member (stays logged in while working, is logged out when idle); administrators (end
sessions). Developers of T-24 (deactivate, role change) call the revoke service from here.

Not in this ticket: the Users screen and its buttons (T-24); revoking sessions when a role's grants change (T-24
calls `SessionRevoker`, Open question 3); minimum app version check (T-30); 2FA; "my devices" page for staff.

## 2. Business rules

**Tokens and sessions**

1. **Access token life** `app.auth.token.access-minutes` default changes from 720 (T-01) to **15**. `PWD` tokens
   stay 15 minutes (T-01 rule 8). The access token is the T-01 JWT plus one claim `sid` (the session id, below)
   for `WS` and `FULL` tokens. `PWD` tokens have no `sid` and no refresh token.
2. **Session = a refresh-token family.** Each successful login that ends in stage `WS` or `FULL` (and each password
   change out of `PWD`) starts a **session**: a new `family_id` (random UUID, = `sid`), `session_started_at = now`,
   `client_kind` (rule 4), `device` (the `User-Agent` header cut to 120 characters, null when absent), `ip` (as T-01
   rule 20), and one `refresh_token` row.
3. **Refresh token value.** 32 bytes from `SecureRandom`, base64url without padding (43 characters). Only its
   SHA-256 hex (64 characters) is stored in `token_hash`. The value is returned once in the response and never
   logged or stored in plain text.
4. **Client kind.** The frontend sends header `X-Client: WEB` or `X-Client: APP` on every call (APP only in the
   Capacitor build, T-30). Missing or any other value → `WEB` (the stricter idle limit). It is read at login and at a
   password change out of `PWD`, and stored on the session; later calls cannot change it.
5. **Expiry of a refresh token** = `min(issued_at + idle(client_kind), session_started_at + max_hours)`, where
   `idle(WEB) = session.idle_minutes_office` (default **30**), `idle(APP) = session.idle_minutes_app` (default
   **720**), `max_hours = session.max_hours` (default **12**), read from `AppSettings` (T-32) at each issue. Because
   each refresh issues a new token with a new expiry, the idle limit slides with use; the 12-hour limit does not.
6. **Refresh** (`POST /api/auth/refresh {refreshToken}`, public; rule 18). In one transaction, row-locking the
   presented row and the person's `user_login` row:
   1. Hash not found → `401 SESSION_EXPIRED`.
   2. Row revoked with reason `ROTATED`:
      - rotated less than `app.auth.refresh.reuse-grace-seconds` (default **10**) ago → `409 REFRESH_RACE` (another
        tab refreshed first; nothing changes);
      - else **reuse**: revoke every live row of the family with reason `REUSE`, write a `TOKEN_REUSE` login-audit
        row → `401 SESSION_REVOKED`.
   3. Row revoked with any other reason → `401 SESSION_REVOKED`.
   4. `expires_at <= now` → `401 SESSION_EXPIRED`.
   5. The person may no longer work: login or user inactive, `must_reset_password = 1`, or no workspace left
      (T-01 rule 6) → revoke the family (reason `ACCESS_CHANGED`) → `401 SESSION_REVOKED`.
   6. Session workspace (stored on the row) no longer in `Workspaces.of(user)` → same as 5.
   7. Else **rotate**: the presented row gets `revoked_at = now`, `revoke_reason = 'ROTATED'`; a new row in the same
      family with a new value, `issued_at = now`, expiry by rule 5, same `client_kind`, `workspace`, `device`,
      `session_started_at`; `ip` of this request. The new access token is built exactly as T-01 builds it for the
      stored stage: `workspace` null → `WS` (re-checked: still two workspaces, else `pick` the one left); else
      `FULL` via `SessionService.pick` (grants re-resolved, so role changes apply here). Response: `SessionView`.
   Refresh does **not** write `login_audit` (it would be one row every 15 minutes per person) and does not touch
   `last_login_at`.
7. **Workspace pick and own password change** (T-01 rules 12, 14) rotate the session's refresh token like rule 6.7
   and store the new `workspace` on the new row. A change out of `PWD` starts a session (rule 2). An own password
   change also ends **every other session** of the person (reason `PASSWORD_CHANGED`) and moves the cut-off (rule
   10), so the new access token is the only one that still works.
8. **Session limit** `session.max_active` (default **2**). At login, after the password is accepted and before the
   new session is created (inside T-01's `user_login` row lock): live sessions = families with a row where
   `revoked_at IS NULL AND expires_at > now`. While their count ≥ the limit, revoke the one with the **oldest
   `issued_at`** (least recently used), reason `SESSION_LIMIT`, and write a `SESSION_ENDED` login-audit row. A
   `PWD` login does not create a session, so it ends nothing; the change out of `PWD` applies the limit.
9. **Logout** (`POST /api/auth/logout`, T-01 rule 16, unchanged URL and action): revokes the live row of the token's
   `sid` (reason `LOGOUT`) and writes the T-01 `LOGOUT` row. Token without `sid` (`PWD`) → only the `LOGOUT` row.
   The access token of that session keeps working until it expires (at most 15 minutes); the frontend has already
   dropped it (Assumption 6).

**Cut-off**

10. **`user_login.sessions_valid_after`** (new, nullable). `SessionRevoker.revokeAll(loginId, reason)` revokes every
    live row of the person with that reason **and** sets `sessions_valid_after = now`. Called by:
    - admin password reset (T-01 rule 15; reason `PASSWORD_RESET`) — replaces T-01 Assumption 5;
    - admin "end all sessions" (rule 13; reason `ADMIN_ENDED`);
    - own password change for the *other* sessions (rule 7): there `sessions_valid_after = now` is set first and the
      new access token is issued after it, in the same second or later, so it passes rule 11;
    - T-24 deactivation and role-grant changes (reason `DEACTIVATED` / `ACCESS_CHANGED`; T-24 calls it).
11. **Session check in the token filter.** After T-01 rule 10 verifies the JWT, `AccessTokenFilter` asks
    `SessionGuard.accepts(userId, iat)`. It refuses when the login or the user is inactive, or when
    `iat < sessions_valid_after` compared in whole seconds (`iat` is in seconds; `sessions_valid_after` is cut to
    seconds). Refused → `401 SESSION_REVOKED`. The answer per `userId` is cached for
    `app.auth.session-check-seconds` (default **30**, Caffeine, max 10 000 entries); `revokeAll` evicts the entry on
    the instance that ran it. So the filter makes at most one small query per person per 30 seconds per app
    instance, and a deactivation made even by direct SQL takes effect within 30 seconds.
    `PWD` tokens are checked the same way.
12. **Access-token errors are split.** An expired JWT (signature good, `exp` passed beyond the 30 s leeway) →
    `401 TOKEN_EXPIRED`. Every other bad token stays `401 UNAUTHENTICATED` (T-01). The frontend refreshes only on
    `TOKEN_EXPIRED` (rule 19).

**Admin**

13. **Admin session endpoints** (`user.session.view`, `user.session.end`; ADMIN at first, T-24 lets admins grant
    them):
    - `GET /api/users/{id}/sessions` → the person's **live** sessions (rule 8 definition), newest first: `sessionId`,
      `clientKind`, `device`, `ip`, `startedAt`, `lastActiveAt` (= `issued_at` of the live row), `expiresAt`,
      `workspace`. Never the hash.
    - `DELETE /api/users/{id}/sessions/{sessionId}` → revokes that family (reason `ADMIN_ENDED`), `SESSION_ENDED`
      login-audit row, `audit_log` row (rule 14). Its access token lives up to 15 more minutes (Assumption 6).
    - `DELETE /api/users/{id}/sessions` → `SessionRevoker.revokeAll(…, ADMIN_ENDED)`: immediate cut-off (rule 11).
    - `id = 1`, unknown user → `404 NOT_FOUND`; unknown or already-ended `sessionId` of that person → `404
      NOT_FOUND`. Ending one's **own** sessions here is allowed (it logs the admin out).
14. **Audit.** Admin ends write `audit_log` (`sn_core`, `user_login`, target login id, action `UPDATE`, before
    `{liveSessions: n}`, after `{liveSessions: m}`, reason `"admin ended sessions"`), through `AuditLogService`
    (T-07). Login-audit events added: `SESSION_ENDED` (admin end, session limit) and `TOKEN_REUSE`.
15. **Purge.** Job `refresh-token-purge`, daily 02:30 IST through `JobRunner.runOnce` (T-00 rule 10): deletes rows
    whose `expires_at < now − 30 days` (revoked or not). Sessions and their history older than that are not needed;
    `login_audit` keeps the trail.
16. **Settings.** The four `session.*` keys are seeded in `sn_core.app_setting` (section 5) and editable on T-32's
    Loan Settings screen (`settings.app.edit`). Allowed ranges, checked by a validator registered with T-32's
    `AppSettings.update`: `idle_minutes_office` 5–240, `idle_minutes_app` 30–1440, `max_hours` 1–24,
    `max_active` 1–5. A change applies to tokens issued after it.
17. **Nothing secret leaves or is logged** (T-01 rule 21): refresh-token values and hashes never appear in a log
    line, an audit row or any response other than the one that issues them. `/api/auth/**` keeps `Cache-Control:
    no-store`. Request records cap `refreshToken` at 128 characters.
18. **Public endpoints.** `PublicEndpoints.PATHS` = `/api/auth/login`, `/api/auth/refresh` (T-01 rule 11 list grows
    by one). Refresh needs no access token because it is used when the access token has expired. A refresh request
    that also carries a Bearer header ignores it.

**Frontend**

19. **Refresh in the API client.** On a `401` with code `TOKEN_EXPIRED` from any call except `/auth/*`: run one
    refresh (single flight across tabs, rule 20), store the new session, and retry the original call once. Refresh
    answers `401` (`SESSION_EXPIRED`, `SESSION_REVOKED`) → clear the session, go to `/login?reason=expired` or
    `?reason=revoked` (with `returnTo`). Any other `401` → as T-00 rule 15. `409 REFRESH_RACE` → re-read
    `sn.session`; if another tab stored a newer token, retry with it, else treat as `SESSION_EXPIRED`.
20. **Tabs.** The session (`sn.session`, T-00 rule 16) now also holds `refreshToken`, `refreshExpiresAt` and
    `idleMinutes`. A refresh runs inside `navigator.locks.request('sn.refresh', …)`; inside the lock the client
    re-reads `sn.session` and skips the call if the stored refresh token already differs from the one it held.
    Other tabs pick up the new session through the `storage` event.
21. **Idle timer.** Activity = `pointerdown`, `keydown`, `touchstart`, `wheel`, and the tab becoming visible.
    The last activity time is written to `localStorage` key `sn.lastActivity` (at most every 15 s) so all tabs share
    it. Every 30 s, and when the tab becomes visible, if `now − sn.lastActivity ≥ idleMinutes` → call logout (rule
    9; failure ignored), clear the session, go to `/login?reason=idle`. One minute before, a dialog "You will be
    logged out in 60 seconds" with "Stay logged in" (counts as activity). The server limit (rule 5) is the backstop:
    the client limit is the one people see.
22. **Login page messages** for `reason=idle | expired | revoked`, through i18n.

## 3. Legacy behaviour (reference)

`J` = `be-main/src/main/java/sreenidhi/microfinanceSystem`; `F` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | One JWT, HS256, 24-hour life, no refresh token | `J/security/JwtTokenProvider.java:14,22-29` | No → 15-minute access + refresh (rules 1–6) |
| 2 | Signing key is a string in the source | `J/security/JwtTokenProvider.java:13` (value not copied) | No (already T-01: `APP_JWT_SECRET`) |
| 3 | Filter verifies the token, then loads the user from the DB on every request (no active check; there is no active flag) | `J/security/JwtAuthenticationFilter.java:44-67` | Changed: cached check of active + cut-off, once per 30 s (rule 11) |
| 4 | Any invalid or expired token is treated the same: request continues anonymous → 401 | `J/security/JwtAuthenticationFilter.java:44`; `J/security/JwtTokenProvider.java:36-43` | Changed: `TOKEN_EXPIRED` vs `UNAUTHENTICATED` (rule 12) |
| 5 | No logout endpoint; logout clears Redux and `localStorage` only | `F/components/Layout/MainLayout.jsx:112-120`; `F/components/Auth/AuthContext.jsx:22-32`; `F/redux/slices/authSlice.js:30-32` | Changed: server revokes the session, then the client clears (rule 9) |
| 6 | Any 401 → logout and purge the persisted store; no refresh, no retry | `F/api/axiosInstance.js:38-48` | Changed: refresh and retry on `TOKEN_EXPIRED` (rule 19) |
| 7 | No idle timeout; no session limit; no way to end another person's session | (no code in `be-main` security or `fe-main` auth; searched `idle`, `logout`, `refresh`) | No → rules 8, 13, 21 |
| 8 | The phone app is the same web app; native is detected with `Capacitor.isNativePlatform()` | `F/api/axiosInstance.js:1,16`; `F/App.jsx:169` | Changed: build flag → `X-Client: APP` (rule 4; Capacitor comes in T-30) |
| 9 | Token, user and roles in `localStorage` | `F/components/Auth/AuthContext.jsx:187,195,207` | Yes, one key `sn.session` (T-00), now with the refresh token (Assumption 5) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | 24 h token, cannot be revoked | 15 min access + revocable refresh token, rotated on use | features A3; review 01 line 53; architecture §8 |
| 2 | Logout only in the browser | Server-side session end | features A3 |
| 3 | Deactivated person works until the token ends | Cut-off within 30 s on all devices | features A3; order-of-work A6 |
| 4 | No idle timeout | 30 min office, 12 h phone, 12 h maximum | L2 (owner, 2026-12-04) |
| 5 | Unlimited parallel logins | 2 sessions; the third ends the oldest | L2 |
| 6 | No admin control of sessions | List and end sessions (API) | L2 |
| 7 | (T-01) 12 h access token | 15 min | T-01 Assumption 4 said T-04 lowers it |
| 8 | (T-01) reset does not cut tokens | Reset ends all sessions at once | T-01 Assumption 5 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.refresh_token` | Changed | + `family_id`, `client_kind`, `workspace`, `session_started_at`, `revoke_reason`, `ip`; index `(login_id, revoked_at, expires_at)`, index `family_id`; CHECKs |
| `sn_core.user_login` | Changed | + `sessions_valid_after DATETIME(3) NULL` |
| `sn_core.login_audit` | Changed (check) | `ck_login_audit_event` re-created with `SESSION_ENDED`, `TOKEN_REUSE` |
| `sn_core.app_setting` | Changed (data) | 4 `session.*` keys |
| `sn_core.permission` | Changed (data) | `user.session.view`, `user.session.end` |
| `sn_core.role_permission` | Changed (data) | `ADMIN` × the 2 new rows, scope `ALL` |

`refresh_token` has no rows before this ticket (T-07 created it, nobody writes it until now), so the `NOT NULL`
columns need no default. Version: T-00 = V1, T-07 = V2, T-03 = V3, T-47 = V4, T-32 = V5, T-01 = V6, so this ticket is
**V7**.

```sql
-- backend/src/main/resources/db/migration/V7__T-04_sessions_refresh_tokens.sql
-- T-04: refresh-token sessions (family, client kind, workspace), per-login cut-off, login-audit events,
-- session settings, admin session permissions granted to ADMIN. created_by = 1 (system user, T-07).

ALTER TABLE sn_core.refresh_token
    ADD COLUMN family_id          CHAR(36)    NOT NULL AFTER login_id,
    ADD COLUMN client_kind        VARCHAR(10) NOT NULL AFTER family_id,
    ADD COLUMN workspace          VARCHAR(10) NULL     AFTER client_kind,
    ADD COLUMN session_started_at DATETIME(3) NOT NULL AFTER device,
    ADD COLUMN revoke_reason      VARCHAR(30) NULL     AFTER revoked_at,
    ADD COLUMN ip                 VARCHAR(45) NULL     AFTER revoke_reason,
    ADD KEY ix_refresh_token_family (family_id),
    ADD KEY ix_refresh_token_live (login_id, revoked_at, expires_at),
    ADD CONSTRAINT ck_refresh_token_client CHECK (client_kind IN ('WEB', 'APP')),
    ADD CONSTRAINT ck_refresh_token_workspace CHECK (workspace IS NULL OR workspace IN ('BUSINESS', 'GROUP')),
    ADD CONSTRAINT ck_refresh_token_reason CHECK (revoke_reason IS NULL OR revoke_reason IN
        ('ROTATED', 'LOGOUT', 'SESSION_LIMIT', 'REUSE', 'PASSWORD_CHANGED', 'PASSWORD_RESET',
         'ADMIN_ENDED', 'DEACTIVATED', 'ACCESS_CHANGED')),
    ADD CONSTRAINT ck_refresh_token_revoked CHECK ((revoked_at IS NULL) = (revoke_reason IS NULL));

ALTER TABLE sn_core.user_login
    ADD COLUMN sessions_valid_after DATETIME(3) NULL AFTER last_login_at;

ALTER TABLE sn_core.login_audit DROP CHECK ck_login_audit_event;
ALTER TABLE sn_core.login_audit
    ADD CONSTRAINT ck_login_audit_event
        CHECK (event IN ('LOGIN_OK', 'LOGIN_FAIL', 'LOGOUT', 'LOCKED', 'PASSWORD_RESET',
                         'SESSION_ENDED', 'TOKEN_REUSE'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('session.idle_minutes_office', '30',  'INT', 0, 'Minutes without use before a web session ends (L2)',        @now, 1),
 ('session.idle_minutes_app',    '720', 'INT', 0, 'Minutes without use before a phone-app session ends (L2)',  @now, 1),
 ('session.max_hours',           '12',  'INT', 0, 'Hours after login when any session ends',                   @now, 1),
 ('session.max_active',          '2',   'INT', 0, 'Sessions one person may have at once; a new login ends the oldest', @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('user.session.view', 'API', NULL, 'See a user''s active sessions', 'BOTH', 811, 0, @now, 1),
 ('user.session.end',  'API', NULL, 'End a user''s sessions',        'BOTH', 812, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('user.session.view', 'user.session.end')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);
```

`ix_refresh_token_login` (T-07) is now a prefix of `ix_refresh_token_live`; it stays (dropping it would need the FK
re-pointed; harmless).

**Action seeds:** `user.session.view`, `user.session.end` in `sn_core.permission`, granted to `ADMIN` with scope
`ALL` (T-03 rule 14 and test I1: every catalogue row is granted to `ADMIN`). T-24 gives them a parent under the
Users screen.

**Configuration** (no secrets; names in `.env.example` and `docs/developer-setup.md`):

| Env var | Property | Default | Notes |
|---|---|---|---|
| `APP_ACCESS_TOKEN_MINUTES` | `app.auth.token.access-minutes` | **15** (was 720) | allowed 5–60, validated at start |
| — | `app.auth.refresh.reuse-grace-seconds` | 10 | rule 6.2 |
| — | `app.auth.session-check-seconds` | 30 | rule 11 cache life |
| — | `app.auth.refresh.purge-after-days` | 30 | rule 15 |
| `VITE_CLIENT_KIND` (frontend build) | — | `WEB` | `APP` in the Capacitor build (T-30) |

**Data from legacy:** none. Legacy has no sessions or refresh tokens; migrated people start with no session
(T-46). Nothing to reconcile.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `RefreshToken` | `core.identity.domain` | Changed (T-07 entity) | + `familyId`, `clientKind` (`ClientKind`), `workspace` (`LoanType`, nullable), `sessionStartedAt`, `revokeReason` (`RevokeReason`), `ip`; `revoke(RevokeReason, Instant)` |
| `RefreshTokenRepository` | `core.identity.domain` | Changed | `findByTokenHashForUpdate(String)` (`PESSIMISTIC_WRITE`); `findLiveByLoginId(Long loginId, Instant now)`; `findLiveByFamily(String familyId, Instant now)`; `@Modifying revokeLiveByLoginId(loginId, reason, now)`; `@Modifying revokeLiveByFamily(familyId, reason, now)`; `@Modifying deleteExpiredBefore(Instant)` |
| `UserLogin` | `core.identity.domain` | Changed | + `sessionsValidAfter` |
| `ClientKind` | `core.auth` | New | enum `WEB, APP`; `from(String header)` → `WEB` unless exactly `APP` |
| `RevokeReason` | `core.auth` | New | enum, the 9 values of the CHECK |
| `SessionSettings` | `core.auth` | New | reads the 4 `session.*` keys from `AppSettings` (T-32); `Duration idle(ClientKind)`, `Duration maxLife()`, `int maxActive()`; registers the range validator of rule 16 |
| `RefreshTokens` | `core.auth` | New | `NewToken generate()` → `record(String value, String hash)`; `String hash(String value)` (SHA-256 hex) |
| `RefreshService` | `core.auth` | New | `RefreshOutcome refresh(String value, String ip)` (rule 6), `@Transactional` |
| `RefreshOutcome` | `core.auth` | New | sealed: `Success(SessionView)`, `Expired`, `Revoked`, `Race` |
| `SessionStore` | `core.auth` | New | `IssuedRefresh start(Long loginId, ClientKind, LoanType ws, String device, String ip)`; `IssuedRefresh rotate(RefreshToken current, LoanType ws, String ip)`; `void enforceLimit(Long loginId, String ip)` (rule 8); `List<SessionInfo> live(Long loginId)` |
| `IssuedRefresh` | `core.auth` | New | `record(String familyId, String value, OffsetDateTime expiresAt)` |
| `SessionRevoker` | `core.auth` | New | `void revokeAll(Long loginId, RevokeReason)` (rule 10, evicts the guard cache); `boolean revokeSession(Long loginId, String familyId, RevokeReason)`; `void revokeOthers(Long loginId, String keepFamilyId, RevokeReason)` — the **public** API T-24 uses |
| `SessionGuard` | `common.security.token` | New | interface `boolean accepts(long userId, long iatEpochSeconds)`; `void evict(long userId)` |
| `CachedSessionGuard` | `core.auth` | New | implements it with Caffeine (rule 11); one query `SELECT ul.active, u.active, ul.sessions_valid_after FROM sn_core.users u JOIN sn_core.user_login ul ON ul.id = u.login_id WHERE u.id = ?`; unknown user → refuse |
| `AccessTokenCodec` | `common.security.token` | Changed (T-01) | `encode(…, String sid /* null for PWD */)`; `DecodedToken` + `sid`, `issuedAt`; throws `TokenExpiredException` (subclass of `UnauthenticatedException`, code `TOKEN_EXPIRED`) for `exp` passed |
| `AccessTokenFilter` | `common.security.token` | Changed (T-01) | after decode: `SessionGuard.accepts` else 401 `SESSION_REVOKED` (rule 11); `TOKEN_EXPIRED` passed to the entry point |
| `ProblemAuthEntryPoint` | `common.security` | Changed (T-00) | uses the exception's code (`TOKEN_EXPIRED`, `SESSION_REVOKED`, else `UNAUTHENTICATED`) |
| `PublicEndpoints` | `common.security` | Changed (T-01) | `PATHS` + `/api/auth/refresh` |
| `SessionService` | `core.auth` | Changed (T-01) | `open`/`pick` take a `SessionContext(ClientKind, String device, String ip, RefreshToken current /* null */)` and start or rotate the session (rules 2, 7, 8); add `refreshToken`, `refreshExpiresAt`, `idleMinutes` to `SessionView` |
| `LoginService` | `core.auth` | Changed (T-01) | step 8 calls `SessionStore.enforceLimit` then `SessionService.open` |
| `PasswordService` | `core.auth` | Changed (T-01) | `changeOwn`: rule 7 (revoke others, set cut-off, rotate or start); `adminReset`: `SessionRevoker.revokeAll(target, PASSWORD_RESET)` |
| `LogoutService` | `core.auth` | New | `void logout(CurrentUser, String sid, String ip)` (rule 9) |
| `RefreshTokenPurgeJob` | `core.auth` | New | `@Scheduled(cron = "0 30 2 * * *", zone = "Asia/Kolkata")` → `JobRunner.runOnce("refresh-token-purge", today, …)` |
| `SessionAdminService` | `core.auth` | New | `list`, `endOne`, `endAll` (rules 13, 14) |
| `AccountPermissions` / `CorePermissions` | `core.auth` / `core.identity` | Changed | `USER_SESSION_VIEW`, `USER_SESSION_END` with `@PermissionDef(API, …, 811/812)` in `CorePermissions` |
| `AuthController` | `core.auth.api` | Changed | + `POST /api/auth/refresh`; `logout` passes `sid`; reads `X-Client` and `User-Agent` |
| `UserSessionController` | `core.identity.api` | New | the 3 admin endpoints |
| `RefreshRequest` | `core.auth.api` | New | `record(@NotBlank @Size(max = 128) String refreshToken)` |
| `SessionView` | `core.auth.api` | Changed (T-01) | + `String refreshToken` (null for `PWD`), `OffsetDateTime refreshExpiresAt` (null for `PWD`), `int idleMinutes` |
| `SessionInfo` | `core.identity.api` | New | `record(String sessionId, ClientKind clientKind, String device, String ip, OffsetDateTime startedAt, OffsetDateTime lastActiveAt, OffsetDateTime expiresAt, LoanType workspace)` |

`DataScope`, `LoanType`, `CurrentUser` as in T-00/T-03. `core.auth` may use `core.settings` (T-32); `common` uses
only the `SessionGuard` interface (common never imports core).

Frontend, `frontend/src`

| Item | Path | Change |
|---|---|---|
| `Session` | `shared/api/types.ts` | + `refreshToken: string \| null`, `refreshExpiresAt: string \| null`, `idleMinutes: number` |
| `client` | `shared/api/client.ts` | `X-Client` header from `VITE_CLIENT_KIND`; 401 handling of rule 19; single-flight refresh (rule 20) in `shared/api/refresh.ts` |
| `authApi` | `features/core/auth/authApi.ts` | + `refresh(refreshToken)` (bypasses the 401 interceptor) |
| `authSlice` | `features/core/auth/authSlice.ts` | `sessionStarted` stores the new fields; `storage` listener dispatches `sessionStarted`/`loggedOut` from other tabs |
| `useIdleLogout` | `shared/session/useIdleLogout.ts` | New: rule 21; mounted in `AppLayout` |
| `IdleWarningDialog` | `shared/session/IdleWarningDialog.tsx` | New |
| `LoginPage` | `features/core/auth/LoginPage.tsx` | info banner for `reason` (rule 22) |
| i18n | `shared/i18n/en/{auth,errors}.json` | `TOKEN_EXPIRED`, `SESSION_EXPIRED`, `SESSION_REVOKED`, `REFRESH_RACE`; idle dialog and login banners |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| POST | `/api/auth/refresh` | **public** (`PublicEndpoints`, rule 18) | `RefreshRequest` | 200 `SessionView` (new access + refresh token) | 400 `VALIDATION_FAILED`; 401 `SESSION_EXPIRED`, `SESSION_REVOKED`; 409 `REFRESH_RACE` |
| POST | `/api/auth/login` | public (T-01) | unchanged | `SessionView` + refresh fields | unchanged |
| POST | `/api/auth/workspace` | `account.workspace.pick` (T-01) | unchanged | `SessionView` with a rotated refresh token | unchanged |
| POST | `/api/auth/password` | `account.password.change` (T-01) | unchanged | `SessionView` with a new or rotated refresh token | unchanged |
| POST | `/api/auth/logout` | `account.logout` (T-01) | — | 204; session revoked | 401; 403 |
| GET | `/api/users/{id}/sessions` | `user.session.view` | — | 200 `SessionInfo[]` | 401; 403; 404 `NOT_FOUND` |
| DELETE | `/api/users/{id}/sessions/{sessionId}` | `user.session.end` | — | 204 | 401; 403; 404 `NOT_FOUND` |
| DELETE | `/api/users/{id}/sessions` | `user.session.end` | — | 204 | 401; 403; 404 `NOT_FOUND` |

Every protected endpoint may now also answer `401 TOKEN_EXPIRED` or `401 SESSION_REVOKED`. Acting user comes from
the security context, never from the payload; `{id}` is the **target** `users.id`. Example `SessionView` (made-up):

```json
{"accessToken":"eyJ…","expiresAt":"2026-12-05T09:45:00+05:30",
 "refreshToken":"q7Yk…(43 chars)","refreshExpiresAt":"2026-12-05T10:00:00+05:30","idleMinutes":30,
 "user":{"id":7,"username":"asha.k","displayName":"Asha K","workspaces":["BUSINESS"],"branchIds":[3]},
 "workspace":"BUSINESS","actions":["account.logout","…"],"mustResetPassword":false}
```

## 8. Service logic

**Login** (T-01 `LoginService.attempt`, step 8 replaced): with the `user_login` row still locked →
`must_reset_password = 1` → `SessionService.open` returns a `PWD` view (no session). Else
`SessionStore.enforceLimit(loginId, ip)` → `SessionService.open(userId, ctx)`; when the result is `WS` or `FULL`,
`SessionStore.start(loginId, clientKind, workspace, device, ip)` and the view carries the refresh token and `sid`.

**`SessionStore.enforceLimit`**: `live = findLiveByLoginId(loginId, now)` grouped by family (one row each);
`while live.size() >= maxActive`: oldest by `issued_at` → `revokeLiveByFamily(f, SESSION_LIMIT)`,
`SESSION_ENDED` login-audit row, remove from list.

**`SessionStore.start`**: `NewToken t = RefreshTokens.generate()`; insert row (`family_id = UUID`, `token_hash =
t.hash`, `client_kind`, `workspace`, `device`, `ip`, `issued_at = session_started_at = now`, `expires_at` by rule
5). Returns `IssuedRefresh`.

**`SessionStore.rotate(current, ws, ip)`**: `current.revoke(ROTATED, now)`; insert the successor (same family,
`client_kind`, `device`, `session_started_at`; new `workspace`, `ip`, hash, `issued_at = now`, expiry by rule 5).
If the computed expiry ≤ now (12 h reached) → do not insert; throw `SessionExpiredException` (→ 401
`SESSION_EXPIRED`).

**`RefreshService.refresh(value, ip)`**: rule 6, in order, one transaction; the token's `login_id` is read without a
lock, then the `user_login` row is locked (`SELECT … FOR UPDATE`), then the token row — the same order as
`SessionRevoker`, so a concurrent `revokeAll` and refresh serialise instead of deadlocking. Outcomes are
returned (not thrown) so the `REUSE` revocation and the `TOKEN_REUSE` row commit; the controller then throws the
matching 401/409.

**`SessionService.pick(userId, choice, ctx)`** (T-01 logic unchanged) then: `ctx.current == null` → `start`, else
`rotate(ctx.current, choice, ip)`. For a pick from the API, `ctx.current` = the live row of the token's `sid` (if
it is no longer live → 401 `SESSION_REVOKED`).

**`PasswordService.changeOwn`** (T-01 steps, then): `sid == null` (from `PWD`) → `sessions_valid_after = now`,
`revokeAll(loginId, PASSWORD_CHANGED)` (there is nothing live unless an older session exists), `enforceLimit`,
`open` with a new session. Else `revokeOthers(loginId, sid, PASSWORD_CHANGED)`, `sessions_valid_after = now`,
rotate the current session. Guard cache evicted for the user.

**`SessionRevoker.revokeAll(loginId, reason)`**: `revokeLiveByLoginId(loginId, reason, now)`;
`user_login.sessions_valid_after = now`; after commit (`TransactionSynchronization.afterCommit`)
`SessionGuard.evict(userId)`. Runs in the caller's transaction.

**`AccessTokenFilter`** (T-01 order): decode (expired → `TOKEN_EXPIRED`) → `guard.accepts(uid, iat)` → else
`SESSION_REVOKED` → build `Authentication` as T-01.

**`SessionAdminService`**: load target by `users.id` (id 1 or missing → 404) → its `login_id`; `list` → `live`;
`endOne` → `revokeSession(loginId, sessionId, ADMIN_ENDED)` false → 404; `endAll` → `revokeAll`; both write
`SESSION_ENDED` (login_audit, `login_id` = target) and `audit_log` (rule 14).

No loan stage or status values are involved.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | No new page. `shared/session/IdleWarningDialog.tsx` (new), `features/core/auth/LoginPage.tsx` (banner), API client behaviour |
| Route + required action | unchanged; `/login?reason=idle\|expired\|revoked` |
| Menu entry | none. The admin session list and "End sessions" buttons are on the Users screen (T-24) |
| Replaces legacy screens | none; replaces the client-only logout of `MainLayout.jsx:112-120` and the 401 purge of `axiosInstance.js:38-48` |

Behaviour:
- **Idle dialog**: modal, title "Still there?", text "You will be logged out in 60 seconds because the app has not
  been used", countdown, buttons "Stay logged in" (primary) and "Log out". Not shown on `/login`,
  `/change-password` or `/select-workspace` (no `AppLayout`).
- **Login banners** (info, not error): idle → "You were logged out after {n} minutes without use."; expired →
  "Your session has ended. Please log in again."; revoked → "You were logged out. If this was not you, tell your
  administrator."
- A refresh is invisible to the user; the retried call returns its normal result.
- All text through i18n; dates via the T-00 formatter.

## 10. Edge cases

- Two tabs hit `TOKEN_EXPIRED` together → the lock lets one refresh; the other finds a new token in storage and
  retries with it. Browsers without `navigator.locks` (old WebView): the second call gets `409 REFRESH_RACE` and
  re-reads storage (rule 19).
- Stolen refresh token used after the owner already refreshed → `REUSE`: the whole session ends for both, a
  `TOKEN_REUSE` row is written. Used before the owner refreshes → the thief gets a session; the owner's next refresh
  is a reuse and ends it for both. Accepted (standard rotation behaviour).
- Refresh after 12 h since login → 401 `SESSION_EXPIRED` even when used every minute.
- Laptop asleep 2 hours, then woken → idle timer fires on `visibilitychange` → logout and banner; if the timer
  fails, the refresh is refused by the server (expired).
- Agent phone offline for hours with the app open → no calls, no refresh; first call after 12 h idle → login.
- Third login on a new device → oldest session revoked; its access token works ≤ 15 min, then its refresh answers
  `SESSION_REVOKED` → banner "You were logged out…".
- Person logs in on 2 devices, changes password on one → the other is cut at once (rule 7 sets the cut-off).
- Admin resets the password of a person in the middle of a request → requests in flight finish; the next one
  (after the guard cache expires, ≤ 30 s, or at once on the same instance) gets 401 `SESSION_REVOKED`.
- Admin ends their own sessions → their next call is 401 `SESSION_REVOKED` (on this instance at once).
- A role loses its last permission (T-24) → next refresh re-resolves grants; only the account codes remain.
- Person's only workspace role is deactivated → next refresh → `SESSION_REVOKED` (rule 6.5).
- Workspace pick with a token whose session was revoked meanwhile → 401 `SESSION_REVOKED`.
- `sessions_valid_after` in the same second as a newly issued token → token accepted (rule 11, whole seconds).
- Clock skew between app instances → `iat` and `sessions_valid_after` both come from the instance that wrote them;
  Azure hosts are NTP-synced; leeway is not applied to the cut-off.
- Refresh token sent with whitespace or > 128 chars → 400 `VALIDATION_FAILED`, no lookup.
- Settings changed to idle 5 min → tokens already issued keep their expiry; new ones use 5 min.
- `X-Client: app` (lower case) → `WEB` (exact match only).
- Purge job runs twice (two instances) → `JobRunner` lock; second `SKIPPED`.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `RefreshTokensTest` | 1 000 values: 43 chars, base64url alphabet, all distinct; `hash` = known SHA-256 hex of a fixed input; hash length 64 |
| U2 | `SessionSettingsTest` (fixed clock) | WEB issue at 10:00 with start 09:00 → expiry 10:30; APP → 21:00 (12 h cap from 09:00); WEB at 20:45 with start 09:00 → 21:00 (cap) |
| U3 | `ClientKindTest` | `APP` → APP; `WEB`, `app`, null, `x` → WEB |
| U4 | `AccessTokenCodecTest` (T-01 U3 extended) | FULL token carries `sid`; PWD has none; default life 15 min; expired + 31 s → `TokenExpiredException` code `TOKEN_EXPIRED`; altered payload → plain `UnauthenticatedException`; `access-minutes = 120` → start fails |
| U5 | `CachedSessionGuardTest` (mocked query, fake ticker) | active, no cut-off → true; inactive login → false; inactive user → false; `iat` 1 s before cut-off → false; same second → true; second call within 30 s → 1 query; after `evict` → new query; after 31 s → new query |
| U6 | `SessionSettingsValidatorTest` | `session.idle_minutes_office = 4` → refused; `241` → refused; `30` → ok; `max_active = 0` → refused |

**Backend integration (Testcontainers)**: made-up users, roles, branches per test; injected clock.

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway V1..V7 on an empty DB | — | new columns exist; `revoke_reason = 'X'` insert fails; `revoked_at` set with null reason fails; `login_audit.event = 'TOKEN_REUSE'` accepted, `'X'` refused; 4 `session.*` settings; 2 new permissions granted to `ADMIN`; T-03 I1/I2 and T-01 I1 still pass |
| I2 | login (BUSINESS only) with `X-Client: WEB`, `User-Agent` set | person | `refreshToken` 43 chars, `refreshExpiresAt = now + 30 min`, `idleMinutes 30`; one `refresh_token` row with hash ≠ value, `client_kind WEB`, `workspace BUSINESS`, `device` = UA; access JWT has `sid` = `family_id`, `exp = now + 15 min` |
| I3 | login with `X-Client: APP` | person | `refreshExpiresAt = now + 12 h`, `idleMinutes 720` |
| I4 | `POST /api/auth/refresh` at +10 min | I2 session | 200; new access and refresh token; old row `ROTATED`; new row same family, `expires_at = now + 30 min`; old access token still accepted until its `exp` |
| I5 | refresh at +31 min after last refresh | person | 401 `SESSION_EXPIRED` |
| I6 | refresh every 20 min for 12 h | person | the refresh after 12 h → 401 `SESSION_EXPIRED`; last successful token expiry = start + 12 h |
| I7 | reuse old token 5 s after rotation | person | 409 `REFRESH_RACE`; nothing revoked |
| I8 | reuse old token 60 s after rotation | person | 401 `SESSION_REVOKED`; the successor is revoked `REUSE`; successor refresh → 401; one `TOKEN_REUSE` row |
| I9 | refresh with an unknown value; with 200 chars | — | 401 `SESSION_EXPIRED`; 400 `VALIDATION_FAILED` |
| I10 | protected call with an expired access token (clock + 16 min) | person | 401 problem `code = TOKEN_EXPIRED`; token with edited payload → `UNAUTHENTICATED` |
| I11 | `POST /api/auth/logout` then refresh with the session's token | person | 204, row `LOGOUT`, `LOGOUT` login-audit row; refresh → 401 `SESSION_REVOKED` |
| I12 | 3 logins on 3 "devices" | person, `max_active 2` | after the 3rd: first session revoked `SESSION_LIMIT`, 2 live; one `SESSION_ENDED` row; refresh of the first → 401 `SESSION_REVOKED` |
| I13 | admin password reset (T-01 endpoint) while the target has 2 sessions | `ADMIN` holder | both sessions `PASSWORD_RESET`; `sessions_valid_after` set; target's current access token → 401 `SESSION_REVOKED` on the next call |
| I14 | own password change with 2 sessions (A, B), from A | person | 200 with a rotated A token; B revoked `PASSWORD_CHANGED`; B's access token → 401 `SESSION_REVOKED`; A's new access token works |
| I15 | password change out of `PWD` | person with `must_reset_password` | login response has `refreshToken null`; change → 200 with a new session; `max_active` applied |
| I16 | deactivate by SQL (`users.active = 0`), call at +31 s | person | 401 `SESSION_REVOKED`; refresh → 401 `SESSION_REVOKED` (rule 6.5) and family revoked `ACCESS_CHANGED` |
| I17 | role grant removed by SQL, then refresh | person | 200; `actions` no longer contain the code; a call needing it → 403 |
| I18 | workspace pick from WS | person with two workspaces | old row `ROTATED`, new row `workspace GROUP`, same family; switch again → rotated again |
| I19 | `GET /api/users/{id}/sessions` | `ADMIN` holder; target with 2 live and 1 revoked | 200, 2 entries with the fields of rule 13; no `tokenHash`/`refreshToken` in JSON |
| I20 | `DELETE /api/users/{id}/sessions/{sid}`; again; with another person's `sid` | `ADMIN` holder | 204; 404; 404; `SESSION_ENDED` and `audit_log` rows on the first |
| I21 | `DELETE /api/users/{id}/sessions` | `ADMIN` holder | 204; all revoked `ADMIN_ENDED`; target's access token → 401 `SESSION_REVOKED` at once (same instance) |
| I22 | admin endpoints for id 1 and an unknown id | `ADMIN` holder | 404 |
| I23 | 403 per endpoint | person without `user.session.view` / `user.session.end` | 403 on each of the 3 admin endpoints; T-03 I3–I6 generic checks pass with `/api/auth/refresh` as the only new public path |
| I24 | 20 parallel refreshes with one token | person | exactly one 200; the rest 409 `REFRESH_RACE`; one live row in the family |
| I25 | `RefreshTokenPurgeJob` | rows expired 31 and 29 days ago | first deleted, second kept; `job_run_log` `SUCCESS`; second run same day `SKIPPED` |
| I26 | `AppSettings.update('session.idle_minutes_office', '4')` | `settings.app.edit` holder | 400 `VALIDATION_FAILED`; `'10'` accepted and the next login gets `idleMinutes 10` |
| I27 | log capture over I2–I21 | — | no log line contains a refresh-token value, a hash, or a JWT |

**Playwright (`frontend/e2e/T-04-session-refresh-revoke.spec.ts`)**, API mocked with `page.route` as in T-00

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | FULL user | mock a call → 401 `TOKEN_EXPIRED`, refresh → 200, retry → 200 | data shown; `sn.session` holds the new tokens; refresh called once; request carries `X-Client: WEB` |
| P2 | FULL user | three calls at once all → 401 `TOKEN_EXPIRED` | refresh called **once**; all three retried and shown |
| P3 | FULL user | refresh → 401 `SESSION_REVOKED` | `/login?reason=revoked&returnTo=…`; revoked banner; session cleared |
| P4 | FULL user | refresh → 401 `SESSION_EXPIRED` | `/login?reason=expired`; expired banner |
| P5 | FULL user, `idleMinutes 2` (clock mocked with `page.clock`) | no input for 1 min | idle dialog with countdown; "Stay logged in" → dialog closes, no logout |
| P6 | same | no input for 2 min | logout call sent; `/login?reason=idle`; banner names 2 minutes |
| P7 | FULL user, two tabs (two pages, one context) | activity only in tab A for 3 min with `idleMinutes 2` | tab B is **not** logged out (shared `sn.lastActivity`) |
| P8 | FULL user, two tabs | tab A refreshes | tab B's next call uses the new access token (storage event) |
| P9 | FULL user | logout from the user menu | `POST /api/auth/logout` sent, session cleared, `/login` (T-01 P10 still passes) |
| P10 | anonymous | open `/login?reason=idle` | idle banner; no dialog |

**Manual**

| ID | Steps | Expected |
|---|---|---|
| M1 | Local app, log in in Chrome and Firefox, then in Edge | Chrome session ends (its next refresh → login page with "You were logged out") |
| M2 | Log in, leave the tab 30 min | dialog at 29 min, login page with the idle banner at 30 |

## 12. Rollback

Code: revert the PR (T-01 behaviour returns: one token, 12 h if `APP_ACCESS_TOKEN_MINUTES` is set back to 720).

DB (run by hand, then delete the V7 row from `flyway_schema_history`):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('user.session.view', 'user.session.end');
DELETE FROM sn_core.permission WHERE code IN ('user.session.view', 'user.session.end');
DELETE FROM sn_core.app_setting WHERE setting_key IN
 ('session.idle_minutes_office', 'session.idle_minutes_app', 'session.max_hours', 'session.max_active');
DELETE FROM sn_core.login_audit WHERE event IN ('SESSION_ENDED', 'TOKEN_REUSE');
ALTER TABLE sn_core.login_audit DROP CHECK ck_login_audit_event;
ALTER TABLE sn_core.login_audit ADD CONSTRAINT ck_login_audit_event
    CHECK (event IN ('LOGIN_OK', 'LOGIN_FAIL', 'LOGOUT', 'LOCKED', 'PASSWORD_RESET'));
ALTER TABLE sn_core.user_login DROP COLUMN sessions_valid_after;
DELETE FROM sn_core.refresh_token;
ALTER TABLE sn_core.refresh_token
    DROP CHECK ck_refresh_token_client, DROP CHECK ck_refresh_token_workspace,
    DROP CHECK ck_refresh_token_reason, DROP CHECK ck_refresh_token_revoked,
    DROP INDEX ix_refresh_token_family, DROP INDEX ix_refresh_token_live,
    DROP COLUMN family_id, DROP COLUMN client_kind, DROP COLUMN workspace,
    DROP COLUMN session_started_at, DROP COLUMN revoke_reason, DROP COLUMN ip;
```
Data impact: every session ends (people log in again). Deleting `SESSION_ENDED`/`TOKEN_REUSE` login-audit rows
loses that part of the trail; export them first if needed.

## 13. Docs to update (docs-sync)

- [x] `docs/base/database.md`: `refresh_token` new columns and checks; `user_login.sessions_valid_after`; login-audit events; the 4 `session.*` settings
- [x] `docs/base/api.md`: `/api/auth/refresh`, the 3 session endpoints, `SessionView` fields, codes `TOKEN_EXPIRED`, `SESSION_EXPIRED`, `SESSION_REVOKED`, `REFRESH_RACE`
- [x] `docs/base/screens.md`: idle dialog, login banners
- [x] `docs/architecture.md` §8: token row → 15 min access, rotated refresh token, cut-off check; X4 answered (localStorage, rotation, hash at rest)
- [x] `docs/base/open-questions.md`: L2 answered (2026-12-04)
- [x] `docs/developer-setup.md` (done in the build): new properties; `VITE_CLIENT_KIND`; `APP_ACCESS_TOKEN_MINUTES` default 15
- [x] `docs/features/T-01-login-workspace/spec.md` note: Assumptions 3–5 and 11 superseded by T-04
- [x] `docs/KNOWN_GAPS.md` (row 17): single-session logout leaves the access token valid ≤ 15 min (Assumption 6)

## 14. Assumptions

1. **T-01 (and T-00, T-07, T-03, T-32) are APPROVED and on `main` as specs, not built.** The owner confirmed on
   2026-12-04 that this is enough to write the spec. `/build T-04` must not start until T-01 is merged to `develop`;
   re-check class, column and endpoint names against the merged code first.
2. **L2 = the suggested answer** (owner, 2026-12-04): 30 min idle in the office, 12 h on the phone, 2 sessions,
   admin can end sessions. "12 h on the phone" is read as the idle limit; a **12-hour maximum** per session for
   both is added so a phone does not stay logged in for days (agents log in once a day; legacy was 24 h).
3. **Access token 15 minutes**, as T-03 Open question 1 suggested. Role changes and logout-one-device therefore
   apply within 15 minutes; deactivation, reset and "end all" apply within 30 seconds (rule 11).
4. **Rotation with reuse detection** and a 10-second grace for tab races. A stolen and used refresh token ends the
   session for everyone.
5. **Refresh token in `localStorage`** (`sn.session`), same as the access token (T-00 Assumption 6). Reason: one
   code path for the web and the Capacitor APK, which runs on another origin, where cookies need cross-site
   settings. The risk is XSS; the defence is the content-security policy (T-28) and no `dangerouslySetInnerHTML`.
   See Open question 1 for the cookie alternative.
6. **Ending one session is not immediate for its access token** (≤ 15 min). Making it immediate needs a per-request
   check of the session id; the per-person cut-off (`sessions_valid_after`) covers the cases that matter
   (deactivation, reset, end all, password change).
7. **Client kind is declared by the client** (`X-Client`). A browser could claim `APP` to get the longer idle
   limit; that person must still have a valid login, and the 12-hour maximum applies. T-30 may tie `APP` to the
   app-version header.
8. **Caffeine** (managed by Spring Boot) is added for the guard cache. One cache per app instance; an `evict` only
   reaches the instance that made the change, the others catch up within 30 seconds.
9. **Migration V7** follows T-01's V6 (and T-32's V5).
10. **Session settings live in `app_setting`** (database.md already names `session.idle_minutes_office`) so the
    business can change them on the Loan Settings screen; the access-token life and the security timings stay in
    application properties.

## 15. Open questions

1. **Refresh token in an httpOnly cookie on the web?** Safer against XSS, but needs a second code path for the APK
   and CSRF protection on `/api/auth/refresh`. Suggestion: `localStorage` for release 1 (Assumption 5); revisit
   with T-28 (security hardening).
2. **12-hour maximum on the phone.** Suggestion: yes (agents log in each morning). Alternative: 7 days for `APP`
   with 12 h idle, which saves a daily login but keeps a lost phone logged in longer.
3. **Role-grant changes.** Suggestion: T-24 calls `SessionRevoker.revokeAll(…, ACCESS_CHANGED)` for every holder
   when a role loses a permission, so the change is immediate rather than within 15 minutes. Confirm for T-24.
4. **Session limit: end the oldest, or refuse the new login?** Suggestion: end the oldest (a person who forgot to
   log out on another PC can still log in). Refusing is safer against shared passwords but causes help-desk calls.
5. **Should staff see their own sessions** ("log out other devices") on My account? Suggestion: not in release 1;
   admins can do it.
