# T-40 — Forgot password by email link

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | G. Later — `docs/order-of-work.md` |
| Loan type | Both (authentication in `sn_core`) |
| Branch | `feature/T-40-forgot-password` (from `develop`) |
| PR | #123 (merged 2026-12-29) |
| Depends on | T-01 (MERGED, PR #30), T-04 (MERGED, PR #33), T-00 (MERGED, PR #21) |
| Approved by / date | Owner, 2026-12-28 |

## 1. Requirement

Staff who forget their password currently have to ask an administrator to reset it (`POST /api/users/{id}/password-reset`,
shipped in T-01). When an administrator is unavailable — especially for field staff or branch managers — the user is
stuck until someone with `user.password.reset` is reached.

This ticket adds a self-service **Forgot password by email link** flow:
1. On the Sign-in page, a **Forgot password?** link opens `/forgot-password`.
2. The user enters their registered email address (`POST /api/auth/forgot-password`). If an active login with that
   email exists, the server generates a single-use, short-lived reset token and emails a reset link via `Mailer`
   (`T-00`). The HTTP response is always the same generic confirmation so attackers cannot probe which emails exist.
3. Clicking the link opens `/reset-password?token=...`, where the user sets a new password meeting the T-01 password
   policy (`POST /api/auth/reset-password`).
4. Completing the reset unlocks any lockout (`failed_attempts = 0`, `locked_until = NULL`), clears
   `must_reset_password`, revokes all active sessions (`SessionRevoker.revokeAll`), and records `login_audit` +
   `audit_log`.

Users: all staff with a registered email on `sn_core.user_login`.

Not in this ticket: SMS/WhatsApp OTP reset; username-only reset without email; implementing a production SMTP/Brevo
`Mailer` provider if not yet configured (covered by `MAIL_PROVIDER` / `T-00` `Mailer` abstraction; see §15 Open
questions).

## 2. Business rules

1. **Public endpoints.** `POST /api/auth/forgot-password` and `POST /api/auth/reset-password` are unauthenticated
   and added to `PublicEndpoints.PATHS` (`SecurityConfig` permits `POST` on `PublicEndpoints.PATHS` and writes
   `Cache-Control: no-store` for `/api/auth/**`).
2. **Email lookup.** `POST /api/auth/forgot-password` accepts `{ email }`. `email` is trimmed and validated as a
   non-blank email address (`@NotBlank`, `@Email`, max 120 chars). Lookup matches `sn_core.user_login.email`
   case-insensitively (`utf8mb4_0900_ai_ci`).
3. **Eligible accounts only.** A reset token is issued only if:
   - `user_login` exists for that email,
   - `user_login.active = 1` and `user_login.id <> 1` (not the system user), and
   - the linked `users` row has `users.active = 1`.
4. **Anti-enumeration response.** Regardless of whether the email exists, is inactive, is locked, or is within the
   cooldown window (rule 5), `POST /api/auth/forgot-password` always returns `200 OK` with `{ "accepted": true }`
   and never reveals account existence or status.
5. **Cooldown & single active token.**
   - If an unused, unrevoked, unexpired `password_reset_token` was created for the same `login_id` within
     `app.auth.password-reset.cooldown-seconds` (default `60`), no new token is created and no email is sent; the
     endpoint still returns `200 OK`.
   - Otherwise, any prior unused, unrevoked tokens for that `login_id` are marked `revoked_at = now` before
     inserting the new token, so only the latest emailed link is valid.
6. **Token generation & storage.**
   - Raw token: 32 random bytes from `SecureRandom`, Base64URL-encoded without padding (43 characters).
   - Stored value: `SHA-256` hex digest (64 lowercase hex chars) in `sn_core.password_reset_token.token_hash`. The raw
     token is never stored in the database or written to logs.
   - Expiry: `expires_at = now + app.auth.password-reset.ttl-minutes` (default `15` minutes, IST via injected `Clock`).
7. **Email dispatch.**
   - Enqueues/sends via `Mailer.send(MailMessage)` (`T-00`) using template `password-reset`
     (`classpath:mail/password-reset.html`), subject `"Shreenidhi Finance — Reset your password"`, and model
     `{ displayName, resetUrl, ttlMinutes }`.
   - `resetUrl` = `<app.auth.password-reset.base-url>/reset-password?token=<rawToken>` (URL-encoded).
   - Email is sent after the transaction commits (via `TransactionSynchronizationManager.afterCommit` or a dedicated
     post-commit step) so a rolled-back transaction never sends a dead link. If `Mailer.send` throws, log a warning
     without the email address or token and still return `200 OK`.
8. **Token validation & reset (`POST /api/auth/reset-password`).**
   - Request: `{ token, newPassword }`.
   - Hash `token` with `SHA-256` and lock the matching `password_reset_token` row (`SELECT … FOR UPDATE`).
   - Refuse with `400 RESET_TOKEN_INVALID` if: row not found, `used_at IS NOT NULL`, `revoked_at IS NOT NULL`, or
     `expires_at <= now`.
   - Lock `user_login` (`findForUpdateById`) and load `users`. If `user_login.active = 0`, `users.active = 0`, or
     `user_login.id = 1`, mark nothing and throw `400 RESET_TOKEN_INVALID`.
9. **Password policy & account update.**
   - Validate `newPassword` with `PasswordPolicy.check(newPassword, login.getUsername(), login.getEmail(),
     login.getPasswordHash())` (T-01 rule 13: 10–64 chars, ≤ 72 UTF-8 bytes, letter + digit, not containing username,
     not equal to email, not equal to current password). On failure → `400 VALIDATION_FAILED` with field errors on
     `newPassword`.
   - Set `password_hash = passwordEncoder.encode(newPassword)` (BCrypt 12), `must_reset_password = false`,
     `failed_attempts = 0`, `locked_until = null`.
   - Mark `password_reset_token.used_at = now`, `used_ip = ip`.
   - Revoke all live sessions via `sessionRevoker.revokeAll(login.getId(), RevokeReason.PASSWORD_RESET)`.
10. **Audit trail.**
    - Write `login_audit` row (`login_id = login.getId()`, `username_tried = login.getUsername()`,
      `event = LoginEvent.PASSWORD_RESET`, `ip`, `at = now`).
    - Write `audit_log` row (`sn_core`, `user_login`, `login.getId()`, `AuditAction.UPDATE`, before/after
      `{mustResetPassword, lockedUntil}`, reason `"forgot password reset"`).
    - Because both endpoints are unauthenticated, `JobActor` is set to `SystemUser.ID` during forgot-password token
      creation and to `user.getId()` during reset-password completion, cleared in `finally` (same pattern as T-01
      `LoginService`, rule 19).
11. **Token purge job.** Nightly `PasswordResetPurgeJob` (02:45 IST, via `JobRunner.runOnce("password-reset-purge", …)`)
    deletes `password_reset_token` rows where `expires_at < now - 30 days`.
12. **No secrets logged.** Raw tokens, token hashes, emails, and passwords never appear in logs or audit JSON.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | No forgot-password flow exists in legacy (`docs/base/features.md` A6: "None found") | `—` | New feature |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | No self-service password reset | Email link with 15-minute single-use SHA-256 hashed token, policy check, and session revocation | `features.md` A6; `order-of-work.md` T-40 |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.password_reset_token` | New | `id` PK · `login_id` FK→`user_login` · `token_hash` CHAR(64) U · `expires_at` DATETIME(3) · `used_at` DATETIME(3) ∅ · `revoked_at` DATETIME(3) ∅ · `requested_ip` VARCHAR(45) ∅ · `used_ip` VARCHAR(45) ∅ · who-did-it columns (`created_at`, `created_by`, `updated_at`, `updated_by`) |

Also add `"password_reset_token"` to `AppGrantsFlywayCallback.MUTABLE_TABLES` for `"sn_core"` so `sn_app` receives
`SELECT, INSERT, UPDATE, DELETE` on it.

Flyway version is **V32**: develop now ends at `V30` (T-26 took V29, T-41 took V30 on 2026-12-29) and T-49, reviewed in the same session, takes `V31`.

```sql
-- backend/src/main/resources/db/migration/V32__T-40_password_reset_token.sql
-- T-40: single-use, hashed password reset tokens for self-service forgot-password by email.

CREATE TABLE sn_core.password_reset_token (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    login_id     BIGINT       NOT NULL,
    token_hash   CHAR(64)     NOT NULL,
    expires_at   DATETIME(3)  NOT NULL,
    used_at      DATETIME(3)  NULL,
    revoked_at   DATETIME(3)  NULL,
    requested_ip VARCHAR(45)  NULL,
    used_ip      VARCHAR(45)  NULL,
    created_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NOT NULL,
    updated_at   DATETIME(3)  NULL,
    updated_by   BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prt_token_hash (token_hash),
    KEY ix_prt_login_live (login_id, used_at, revoked_at, expires_at),
    CONSTRAINT fk_prt_login FOREIGN KEY (login_id) REFERENCES sn_core.user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

Action seeds (`sn_core.permission`, `role_permission`): **None** — both endpoints are public (`PublicEndpoints.PATHS`).

**Configuration** (add empty/default entries to `.env.example` and `docs/developer-setup.md` if new env vars are added):

| Env var | Property | Default | Notes |
|---|---|---|---|
| `APP_PUBLIC_BASE_URL` | `app.auth.password-reset.base-url` | `http://localhost:5173` | Frontend origin used to build the reset link in emails |
| — | `app.auth.password-reset.ttl-minutes` | `15` | Token validity in minutes |
| — | `app.auth.password-reset.cooldown-seconds` | `60` | Minimum seconds between reset emails for the same login |
| — | `app.auth.password-reset.purge-after-days` | `30` | Days after expiry before purge job deletes rows |

Data from legacy: N/A — new table, no legacy source.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `PasswordResetToken` | `core.identity.domain` | New | `AuditedEntity`; `id`, `loginId`, `tokenHash`, `expiresAt`, `usedAt`, `revokedAt`, `requestedIp`, `usedIp` |
| `PasswordResetTokenRepository` | `core.identity.domain` | New | `findForUpdateByTokenHash`, `existsLiveCreatedAfter`, `revokeUnusedByLoginId`, `deleteExpiredBefore` |
| `AuthProperties.PasswordReset` | `core.auth` | Changed | `baseUrl`, `ttlMinutes` (15), `cooldownSeconds` (60), `purgeAfterDays` (30) |
| `PublicEndpoints` | `common.security` | Changed | Add `"/api/auth/forgot-password"`, `"/api/auth/reset-password"` to `PATHS` |
| `ForgotPasswordRequest` | `core.auth.api` | New | `record(@NotBlank @Email @Size(max = 120) String email)` |
| `ForgotPasswordResponse` | `core.auth.api` | New | `record(boolean accepted)` |
| `ResetPasswordRequest` | `core.auth.api` | New | `record(@NotBlank @Size(max = 128) String token, @NotBlank @Size(max = 128) String newPassword)` |
| `ForgotPasswordService` | `core.auth` | New | `requestReset(String email, String ip)`, `completeReset(String token, String newPassword, String ip)` |
| `PasswordResetPurgeJob` | `core.auth` | New | `@Scheduled(cron = "0 45 2 * * *", zone = "Asia/Kolkata")` via `JobRunner.runOnce` |
| `AppGrantsFlywayCallback` | `common.persistence` | Changed | Add `"password_reset_token"` to `sn_core` `MUTABLE_TABLES` |
| `AuthController` | `core.auth.api` | Changed | Add `forgotPassword` and `resetPassword` endpoints |
| `password-reset.html` | `resources/mail/` | New | Thymeleaf HTML email template with `displayName`, `resetUrl`, `ttlMinutes` |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `POST` | `/api/auth/forgot-password` | Public (`PublicEndpoints.PATHS`) | `{ email }` | `200 { accepted: true }` (`Cache-Control: no-store`) | `400 VALIDATION_FAILED` (blank/invalid email format) |
| `POST` | `/api/auth/reset-password` | Public (`PublicEndpoints.PATHS`) | `{ token, newPassword }` | `204 No Content` (`Cache-Control: no-store`) | `400 VALIDATION_FAILED` (missing fields or password policy), `400 RESET_TOKEN_INVALID` (unknown, expired, used, revoked, or inactive account) |

Acting user is unauthenticated; `JobActor` is set explicitly per rule 10 and cleared in `finally`.

## 8. Service logic

### `requestReset(String email, String ip)` (`@Transactional`)
1. Normalize `email = email.trim()`.
2. Look up `userLoginRepository.findByEmail(email)`. If absent, `id == 1`, or `!login.isActive()` → return immediately.
3. Load `userRepository.findByLoginId(login.getId())`. If absent or `!user.isActive()` → return immediately.
4. Check cooldown: if `passwordResetTokenRepository.existsLiveCreatedAfter(login.getId(), now.minusSeconds(cooldownSeconds), now)` → return immediately. (Checked before `JobActor` is set; this path writes nothing.)
5. Set `JobActor` to `SystemUser.ID` (with `try { ... } finally { JobActor.clear(); }`).
6. Revoke prior unused tokens: `passwordResetTokenRepository.revokeUnusedByLoginId(login.getId(), now, SystemUser.ID)`.
7. Generate 32 random bytes (`SecureRandom`), Base64URL encode without padding → `rawToken`; compute `tokenHash = sha256Hex(rawToken)`.
8. Save `PasswordResetToken(loginId, tokenHash, expiresAt = now.plusMinutes(ttlMinutes), requestedIp = truncate(ip, 45))`.
9. Register `TransactionSynchronization.afterCommit()` to call `mailer.send(MailMessage)` with `to = List.of(login.getEmail())`, `templateCode = "password-reset"`, `resetUrl = baseUrl + "/reset-password?token=" + urlEncode(rawToken)`, `displayName`, `ttlMinutes`. Catch and warn-log any `Exception` from `mailer.send` without logging `email` or `rawToken`.

### `completeReset(String rawToken, String newPassword, String ip)` (`@Transactional`)
1. Compute `tokenHash = sha256Hex(rawToken.trim())`.
2. `PasswordResetToken token = passwordResetTokenRepository.findForUpdateByTokenHash(tokenHash)` → if empty, `usedAt != null`, `revokedAt != null`, or `!token.getExpiresAt().isAfter(now)` → throw `RuleViolationException("RESET_TOKEN_INVALID", "This password reset link is invalid or has expired")`.
3. Lock `UserLogin` via `userLoginRepository.findForUpdateById(token.getLoginId())` and load `User` via `userRepository.findByLoginId(token.getLoginId())`. If missing, `id == 1`, `!login.isActive()`, or `!user.isActive()` → throw `RuleViolationException("RESET_TOKEN_INVALID", ...)`.
4. Validate `newPassword` via `passwordPolicy.check(newPassword, login.getUsername(), login.getEmail(), login.getPasswordHash())`. If non-empty → throw `FieldValidationException(PasswordPolicy.toFieldErrors(violations))`.
5. Set `JobActor` to `user.getId()` (`try { ... } finally { JobActor.clear(); }`):
   - Snapshot `before = {mustResetPassword, lockedUntil}`.
   - Update `login`: `passwordHash = passwordEncoder.encode(newPassword)`, `mustResetPassword = false`, `failedAttempts = 0`, `lockedUntil = null`. Save `login`.
   - Update `token`: `usedAt = now`, `usedIp = truncate(ip, 45)`. Save `token`.
   - `sessionRevoker.revokeAll(login.getId(), RevokeReason.PASSWORD_RESET)`.
   - `loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.PASSWORD_RESET, ip)`.
   - `auditLogService.record(new AuditEvent("sn_core", "user_login", login.getId(), AuditAction.UPDATE, before, after, "forgot password reset"))`.

## 9. Screens

| Item | Detail |
|---|---|
| Screen 1 (change) | `frontend/src/features/core/auth/LoginPage.tsx` — add "Forgot password?" link to `/forgot-password` |
| Screen 2 (new) | `frontend/src/features/core/auth/ForgotPasswordPage.tsx` — route `/forgot-password` (public) |
| Screen 3 (new) | `frontend/src/features/core/auth/ResetPasswordPage.tsx` — route `/reset-password` (public, reads `?token=`) |
| Route + required action | `/forgot-password` and `/reset-password` in `frontend/src/app/routes.tsx`; public (no action required) |
| Menu entry | None (pre-login public pages) |
| Replaces legacy screens | None (new feature) |

i18n additions:
- `frontend/src/shared/i18n/en/auth.json`: `forgotPassword.*` and `resetPassword.*` keys.
- `frontend/src/shared/i18n/en/errors.json`: `RESET_TOKEN_INVALID`.

## 10. Edge cases

- **Unknown email / inactive user / system user (`id = 1`)**: returns `200 { accepted: true }`, sends no email, writes no token.
- **Locked account**: a locked user CAN use forgot-password; completing the reset clears `failed_attempts` and `locked_until` so they can sign in again.
- **Force-reset (`must_reset_password = 1`)**: completing forgot-password satisfies the reset and clears `must_reset_password`.
- **Two requests within 60 s**: second request does not invalidate the first token or send a second email; returns `200`.
- **Two requests after 60 s**: second request revokes the first token; clicking the first link returns `400 RESET_TOKEN_INVALID`.
- **Reuse of link**: second submission with the same token returns `400 RESET_TOKEN_INVALID` (row locked `FOR UPDATE`, `used_at` already set).
- **Missing or empty `?token=` on `/reset-password`**: UI shows an invalid-link message with a link to `/forgot-password` without calling the API.
- **Active sessions on reset**: all existing access/refresh tokens for the user are revoked immediately (`sessions_valid_after` + refresh tokens).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ForgotPasswordServiceTest` | Unknown email or inactive user → no token saved, `Mailer` not called, returns without error |
| U2 | `ForgotPasswordServiceTest` | Request within cooldown window → no new token, `Mailer` not called |
| U3 | `ForgotPasswordServiceTest` | Valid request after cooldown → revokes old unused tokens, saves SHA-256 hash, sends `password-reset` mail after commit |
| U4 | `ForgotPasswordServiceTest` | Expired / used / revoked token on `completeReset` → throws `RESET_TOKEN_INVALID` |

**Backend integration (Testcontainers)**
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `POST /api/auth/forgot-password` | Anonymous, known active email | `200 { accepted: true }`, `password_reset_token` row created with 64-char hex hash, `Mailer` invoked once |
| I2 | `POST /api/auth/forgot-password` | Anonymous, unknown email & invalid email | Unknown → `200 { accepted: true }` (no row); invalid format → `400 VALIDATION_FAILED` |
| I3 | `POST /api/auth/reset-password` | Anonymous, valid token + weak password | `400 VALIDATION_FAILED` on `newPassword`; token remains unused |
| I4 | `POST /api/auth/reset-password` | Anonymous, valid token + valid password on locked account | `204`, password updated, `locked_until = null`, `failed_attempts = 0`, `used_at` set, active refresh tokens revoked, `login_audit` + `audit_log` written, login with new password succeeds |
| I5 | `POST /api/auth/reset-password` | Anonymous, reuse same token | `400 RESET_TOKEN_INVALID` |
| I6 | `PasswordResetPurgeJob` | Expired token > 30 days old & recent token | Old row deleted, recent row kept |

Note: `EndpointSecurityTest` / `PublicEndpoints` coverage verifies `/api/auth/forgot-password` and `/api/auth/reset-password` are intentionally public without requiring `@PreAuthorize`.

**Playwright (`frontend/e2e/T-40-forgot-password.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | Anonymous | On `/login`, click "Forgot password?", submit email (mocked `200`) | Navigates to `/forgot-password`, shows neutral confirmation message |
| P2 | Anonymous | Open `/reset-password?token=abc`, enter mismatched passwords, then valid matching passwords (mocked `204`) | Mismatch shows validation error; valid submit shows success and link to `/login` |
| P3 | Anonymous | Open `/reset-password?token=expired` (mocked `400 RESET_TOKEN_INVALID`) | Shows expired/invalid link error and link to `/forgot-password` |
| P4 | Anonymous | Open `/reset-password` with no `?token=` | Invalid-link message and link to `/forgot-password`; no form, no call to `/api/auth/reset-password` |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Trigger forgot-password in an environment with a real `MAIL_PROVIDER` | Email arrives with working `/reset-password?token=...` link |

## 12. Rollback

Code: revert the PR.
DB:
```sql
DROP TABLE IF EXISTS sn_core.password_reset_token;
```
Data impact: none (only transient reset tokens are dropped; `user_login` passwords already reset remain valid).

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
1. `MAIL_PROVIDER=log` (`LoggingMailer`) remains the default for local/dev/test; wiring a production SMTP/Brevo
   `Mailer` implementation is handled separately or via environment configuration unless requested in §15.
2. Users without an email address on `sn_core.user_login` (`email IS NULL`) continue to use admin password reset
   (`T-01`).
3. Flyway version `V32` (renumbered at review on 2026-12-29: V29 T-26, V30 T-41, V31 T-49); if another ticket claims it first, T-40 takes the next free
   version.

## 15. Open questions
1. **Real `Mailer` implementation:** **Answered (Owner, 2026-12-28):** Keep T-40 focused on the forgot-password flow using the existing `Mailer` interface (`LoggingMailer` by default).
2. **Base URL behind Front Door:** Confirm `APP_PUBLIC_BASE_URL` is the right env var name for constructing the
   reset link in emails.
