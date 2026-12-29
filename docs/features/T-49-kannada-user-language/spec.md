# T-49 — Kannada and Per-User Language

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | G. Later (`docs/order-of-work.md`) |
| Loan type | Both |
| Branch | `feature/T-49-kannada-user-language` (from `develop`) |
| PR | #118 (merged 2026-12-29) |
| Depends on | T-00 (MERGED) |
| Approved by / date | Owner, 2026-12-28 |

## 1. Requirement
Staff members in Karnataka branches need to use the application in **Kannada (`kn`)** as well as **English (`en`)**, and each user must be able to choose and save their preferred UI language so it follows them across devices and sessions (both web and Android APK). Today `T-00` already provides the `i18next` framework, `sn.lang` local storage, and the topbar language menu, but only `'en'` is supported. This ticket adds complete Kannada translations for every UI namespace, adds a persisted per-user `preferred_language` preference in `sn_core.users`, syncs it on login/refresh/account update, and exposes a language selector on both the topbar and the My Account page.

## 2. Business rules
1. **Supported languages:** Exactly two UI languages are supported: `en` (English, default) and `kn` (Kannada). Any unknown or null value defaults to `'en'` on the frontend and is rejected with `400 VALIDATION_FAILED` by the backend API.
2. **Per-user persistence:** `sn_core.users.preferred_language` stores `'en'` or `'kn'` (`VARCHAR(10) NOT NULL DEFAULT 'en'`). Changing language while logged in persists via `PUT /api/auth/language` (`account.language.change`, implicitly granted to every logged-in user) and is recorded in `sn_core.audit_log` (`sn_core.users`, `UPDATE`).
3. **Sync on login & refresh:** `SessionUser` (in `SessionView`) and `ProfileView` (from `GET /api/auth/me` and `PUT /api/auth/default-workspace` / `PUT /api/auth/language`) include `preferredLanguage` (`"en"` or `"kn"`). When a session is established or refreshed, the frontend applies `user.preferredLanguage` to `i18next` and `localStorage` (`sn.lang`).
4. **Pre-login / logged-out behaviour:** Before login (or on the login / public landing screen), the UI uses the last locally stored `sn.lang` (defaulting to `'en'`). On logout, `sn.lang` remains in `localStorage` so the login screen stays in the user's last language until another user logs in and overrides it with their own `preferredLanguage`.
5. **Topbar & My Account controls:**
   - Topbar `LanguageIcon` menu lists `English` (`en`) and `ಕನ್ನಡ` (`kn`) with native labels (or `common:languages.en` / `common:languages.kn`). Selecting an option immediately calls `i18n.changeLanguage(lang)` and, if authenticated, calls `PUT /api/auth/language` (optimistic UI update; reverts with an error toast if the API call fails).
   - My Account (`/account`) displays a **Language** selector alongside **Start in** (`defaultWorkspace`), saving via `PUT /api/auth/language` and showing a confirmation snackbar.
6. **Complete namespace coverage & fallback:** Every JSON namespace under `frontend/src/shared/i18n/en/*.json` has a matching `frontend/src/shared/i18n/kn/*.json` file with identical keys (verified by a Vitest parity test). `i18next` `fallbackLng` remains `'en'` so any missing key never renders a raw key string. Also add the missing `'collection'` namespace to `initI18n()`'s `ns` array.
7. **Formats unchanged:** Indian number grouping (`₹1,00,000`), `dd-MM-yyyy` dates, and IST 12-hour time in `frontend/src/shared/format/` remain unchanged (Western/Arabic numerals `0-9` are kept for financial clarity across both languages).
8. **Backend-seeded labels:** Server-driven menu labels (`sn_core.menu_items`), role/permission labels, and lookup values remain English in the database unless mapped by i18n keys on the frontend (e.g., `shell:menu.<code_key>` already used in `AppLayout.tsx`); no backend translation tables are added in T-49.

## 3. Legacy behaviour (reference)
| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | English-only UI with hard-coded bilingual (English/Hindi) labels on the business application form; no Kannada, no i18n framework, no per-user language preference | `docs/base/features.md` (L8), `docs/base/open-questions.md` (D4) | No — replaced by `i18next` (`en` + `kn`) and per-user `preferred_language` |

## 4. Differs from legacy
| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | English-only + hard-coded Hindi labels; no language switcher | Full English (`en`) and Kannada (`kn`) UI via `i18next` | Open question D4 / `docs/architecture.md` (2026-12-03) |
| 2 | No per-user language preference | `sn_core.users.preferred_language` synced across devices via `SessionView` / `ProfileView` / `PUT /api/auth/language` | T-49 requirement ("Kannada and per-user language") |
| 3 | — | `SupportedLanguage` lives in `com.shreenidhi.microfin.common`, not `core.auth.api` as first drafted | `core.identity.domain.User` maps the column to the enum and `common` must not import `core` (review, 2026-12-29) |

## 5. Database
| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.users` | Changed | Add `preferred_language VARCHAR(10) NOT NULL DEFAULT 'en'` + `CHECK (preferred_language IN ('en', 'kn'))` |
| `sn_core.permission` | Changed (seed) | Add `account.language.change` (`API`, parent `account.view`, `BOTH`, sort `807`, `scope_applies = 0`) |
| `sn_core.role_permission` | Changed (seed) | Grant `account.language.change` to `ADMIN` |

```sql
-- backend/src/main/resources/db/migration/V31__T-49_user_language.sql
-- (V27 was taken by T-52 on develop; renumbered to V31 at review, 2026-12-29: V29 went to T-26 and V30 to T-41.)

ALTER TABLE sn_core.users
    ADD COLUMN preferred_language VARCHAR(10) NOT NULL DEFAULT 'en' AFTER default_workspace,
    ADD CONSTRAINT chk_users_preferred_language CHECK (preferred_language IN ('en', 'kn'));

SET @now = CURRENT_TIMESTAMP(3);
SET @account = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
VALUES ('account.language.change', 'API', @account, 'Change own preferred language', 'BOTH', 807, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
FROM sn_core.roles r
JOIN sn_core.permission p
WHERE r.code = 'ADMIN'
  AND p.code = 'account.language.change'
  AND NOT EXISTS (
      SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id
  );
```
Action seeds (`sn_core.permission`, `sn_core.role_permission`): `account.language.change` is added to `AccountPermissions.IMPLICIT` and `ImplicitGrants` so every authenticated user receives it automatically (matching `account.password.change` and `account.workspace.pick`).

Data from legacy (for migration tickets): N/A — new preference column defaults to `'en'` for all migrated users.

## 6. Domain / DTOs
| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `SupportedLanguage` | `com.shreenidhi.microfin.common` (see Differs #3) | New | Enum: `en`, `kn` (lowercase to match BCP-47 / `i18next` codes, or `@JsonValue` `"en"` / `"kn"`) |
| `LanguagePreferenceRequest` | `com.shreenidhi.microfin.core.auth.api` | New | `record LanguagePreferenceRequest(@NotNull SupportedLanguage language)` |
| `User` | `com.shreenidhi.microfin.core.identity.domain` | Changed | Add `@Enumerated(EnumType.STRING) @Column(name = "preferred_language", nullable = false, length = 10) private SupportedLanguage preferredLanguage = SupportedLanguage.en;` |
| `ProfileView` | `com.shreenidhi.microfin.core.auth.api` | Changed | Add `String preferredLanguage` (or `SupportedLanguage preferredLanguage`) |
| `SessionView.SessionUser` | `com.shreenidhi.microfin.core.auth.api` | Changed | Add `String preferredLanguage` (or `SupportedLanguage preferredLanguage`) |
| `AccountPermissions` / `ImplicitGrants` | `core.auth` / `common.security.token` | Changed | Add `ACCOUNT_LANGUAGE_CHANGE = "account.language.change"` to `IMPLICIT` |

## 7. Endpoints
| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| `PUT` | `/api/auth/language` | `account.language.change` | `{ "language": "kn" }` (`LanguagePreferenceRequest`) | `200 OK` `ProfileView` (`Cache-Control: no-store`) | `400 VALIDATION_FAILED` (invalid/null language), `401 UNAUTHENTICATED`, `403 FORBIDDEN` (inactive user or missing authority) |
| `GET` | `/api/auth/me` | `account.view` (existing) | — | `ProfileView` (now includes `preferredLanguage`) | Existing |
| `POST` | `/api/auth/login` / `/refresh` / `/workspace` / `/password` | Existing | Existing | `SessionView` (`user.preferredLanguage` included) | Existing |

Acting user comes from `CurrentUsers.require()`, never from the payload.

## 8. Service logic
1. `LanguagePreferenceService.set(CurrentUser currentUser, SupportedLanguage language)` (`@Transactional`):
   - Lock `sn_core.users` row via `userRepository.lockById(currentUser.userId())`; throw `NotFoundException` if missing.
   - If `!user.isActive()`, throw `ForbiddenException("NO_ACCESS", "Account is inactive")`.
   - If `Objects.equals(user.getPreferredLanguage(), language)`, return `profileService.me(currentUser)` without writing an audit row.
   - Update `user.setPreferredLanguage(language)` and `userRepository.save(user)`.
   - Record `AuditEvent("sn_core", "users", user.getId(), AuditAction.UPDATE, {"preferredLanguage": prev}, {"preferredLanguage": language}, "own preferred language")`.
   - Return `profileService.me(currentUser)`.
2. `ProfileService.me(CurrentUser)` and `SessionService` (all `SessionUser` builders in `login`, `refresh`, `pick`, `changeOwn`): populate `preferredLanguage` from `user.getPreferredLanguage().name()`.

## 9. Screens
| Item | Detail |
|---|---|
| Screen | `frontend/src/app/layout/AppLayout.tsx` (topbar language menu) & `frontend/src/features/core/account/AccountPage.tsx` (Language dropdown) |
| Route + required action | Topbar on all authenticated routes; `/account` (`account.view`, `account.language.change` implicit) |
| Menu entry | Existing topbar `LanguageIcon` menu + `AccountPage` Profile card |
| Replaces legacy screens | N/A — new capability |
| Translation files | `frontend/src/shared/i18n/kn/*.json` (all 19 namespaces matching `en/*.json`) + `frontend/src/shared/i18n/index.ts` (`SUPPORTED_LANGUAGES = ['en', 'kn']`) |

## 10. Edge cases
- Invalid `sn.lang` value in `localStorage` (e.g. `"fr"` or tampered) → `readStoredLanguage()` falls back to `'en'`.
- User switches language in topbar while offline or `PUT /api/auth/language` fails → revert `i18n.changeLanguage(previousLang)` and show error notification.
- Two sessions for the same user on different devices: next `refresh` / `login` / `/me` syncs the latest `preferredLanguage`.
- Login screen before authentication: `sn.lang` controls login form language; upon successful login, `user.preferredLanguage` takes precedence.
- Kannada text overflow on mobile bottom bar / buttons / table headers: Playwright E4 runs at the mobile viewport (`375px`) and asserts no horizontal overflow (`scrollWidth <= clientWidth`); E1–E3 run at the desktop default.

## 11. Tests
**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `LanguagePreferenceServiceTest` | Active user sets `kn` → saves `kn`, writes `UPDATE` audit event, returns `ProfileView` with `preferredLanguage = "kn"` |
| U2 | `LanguagePreferenceServiceTest` | Setting same language (`en` → `en`) → no DB save, no audit event |
| U3 | `LanguagePreferenceServiceTest` | Inactive user → throws `ForbiddenException("NO_ACCESS")` |
| U4 | `ImplicitGrantsTest` | `AccountPermissions.IMPLICIT` matches `ImplicitGrants` (includes `account.language.change`) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `PUT /api/auth/language` (`{"language":"kn"}`) | Authenticated user | `200`, `ProfileView.preferredLanguage == "kn"`, persisted in `sn_core.users`, audit row created |
| I2 | `POST /api/auth/login`, `POST /api/auth/refresh`, `GET /api/auth/me` | After `PUT /api/auth/language` (`kn`) | `SessionView.user.preferredLanguage == "kn"` and `ProfileView.preferredLanguage == "kn"` |
| I3 | `PUT /api/auth/language` (`{"language":"fr"}` or `null`) | Authenticated user | `400 VALIDATION_FAILED` |
| I4 | `PUT /api/auth/language` | Unauthenticated / user without `account.language.change` | `401` (no token) / `403` (missing authority) |

**Frontend unit (Vitest)**
| ID | File | Given / When / Then |
|---|---|---|
| FE-U1 | `frontend/src/shared/i18n/i18n.test.ts` | Every key in `en/*.json` exists in `kn/*.json` (and vice versa), no empty string values in `kn/*.json` |
| FE-U2 | `frontend/src/shared/i18n/i18n.test.ts` | `readStoredLanguage()` accepts `'en'` and `'kn'`, falls back to `'en'` for unknown values |

**Playwright (`frontend/e2e/T-49-kannada-user-language.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| E1 | Staff user | Log in, switch language to `ಕನ್ನಡ` from topbar menu | UI text switches to Kannada, `document.documentElement.lang === 'kn'`, `PUT /api/auth/language` returns `200` |
| E2 | Same staff user | Reload page, then log out and log back in | App loads in Kannada (`kn`) from persisted `preferredLanguage` |
| E3 | Same staff user | Go to `/account`, change Language back to `English` | Snackbar shown, UI returns to English, persisted across reload |
| E4 | Staff user, 375px viewport | Switch to `ಕನ್ನಡ` from topbar while `PUT /api/auth/language` returns `500` | UI reverts to `en`, error snackbar shown, no horizontal overflow in Kannada or English |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Native Kannada speaker reviews `frontend/src/shared/i18n/kn/*.json` across core, business, and ledger screens | Banking/microfinance terms (EMI, principal, interest, guarantor, disbursement, overdue, NPA) are natural and accurate |

## 12. Rollback
Code: revert the PR.
DB:
```sql
ALTER TABLE sn_core.users
    DROP CHECK chk_users_preferred_language,
    DROP COLUMN preferred_language;
DELETE FROM sn_core.role_permission WHERE permission_id = (SELECT id FROM sn_core.permission WHERE code = 'account.language.change');
DELETE FROM sn_core.permission WHERE code = 'account.language.change';
```
Data impact: Drops per-user `preferred_language` values; users revert to English (`en`) default.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`  - [ ] `docs/base/api.md`  - [ ] `docs/base/screens.md`
- [ ] `docs/architecture.md` (only if structure changed)  - [ ] `docs/KNOWN_GAPS.md`

## 14. Assumptions
1. **Only `en` and `kn`:** Hindi (`hi`) is not added as a full UI language in T-49 (only English and Kannada, per `T-49` title and `docs/base/open-questions.md` D4).
2. **Self-service only:** `preferred_language` is set by each user for themselves (like `default_workspace`), not by an admin on the Users management screen.
3. **Font rendering:** System/Noto Sans Kannada fallback fonts on Windows/Android/Chrome render Kannada script cleanly without bundling a custom webfont.
4. **Numbers & dates:** Financial amounts (`₹1,00,000`) and dates (`dd-MM-yyyy`) continue using Western numerals (`0-9`) for readability.

## 15. Open questions
1. Should admins also be able to set a user's initial `preferred_language` in the **Users** screen (`UserCreateRequest` / `UserUpdateRequest`), or is self-service via topbar & My Account sufficient? (Suggestion: self-service only, defaulting new users to `'en'`, matching `default_workspace`.)
2. Are PDF exports / receipts (`T-21`, `T-26`) out of scope for Kannada in T-49 (since Noto Sans Kannada font embedding in OpenPDF/PDFBox is separate)? (Suggestion: yes, keep T-49 UI-only; log PDF Kannada fonts as a separate follow-up if needed.)
