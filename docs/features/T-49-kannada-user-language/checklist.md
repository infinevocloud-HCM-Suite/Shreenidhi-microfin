# T-49 Spec Checklist

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Migration & Permissions** | | | | |
| `V31__T-49_user_language.sql`: `sn_core.users.preferred_language VARCHAR(10) NOT NULL DEFAULT 'en'` + `CHECK (preferred_language IN ('en', 'kn'))` | spec §5 | `V31__T-49_user_language.sql:4` | `LanguagePreferenceIntegrationTest.java:182` | [x] |
| `V31__T-49_user_language.sql`: seed `account.language.change` (`API`, parent `account.view`, `BOTH`, sort `807`, `scope_applies = 0`) + grant to `ADMIN` | spec §5 | `V31__T-49_user_language.sql:11` | `AccountPermissionsTest.java:11` | [x] |
| `AccountPermissions.ACCOUNT_LANGUAGE_CHANGE = "account.language.change"` added to `AccountPermissions.IMPLICIT` and `ImplicitGrants` | spec §6 | `AccountPermissions.java:84` / `ImplicitGrants.java:21` | `ImplicitGrantsTest.java:21` | [x] |
| **Domain, DTOs & Services** | | | | |
| Rule 1: `SupportedLanguage` (`en`, `kn`); unknown/null rejected with `400 VALIDATION_FAILED` by backend, defaults to `'en'` on frontend | spec §2.1, §6 | `SupportedLanguage.java:6` / `index.ts:46` | `LanguagePreferenceIntegrationTest.java:247` / `i18n.test.ts:49` | [x] |
| `User` entity: `preferredLanguage` (`@Enumerated(EnumType.STRING)`, `preferred_language`, `nullable = false`, default `en`) | spec §6 | `User.java:46` | `LanguagePreferenceServiceTest.java:49` | [x] |
| `LanguagePreferenceRequest(@NotNull SupportedLanguage language)` | spec §6 | `LanguagePreferenceRequest.java:7` | `LanguagePreferenceIntegrationTest.java:260` | [x] |
| Rule 2: `LanguagePreferenceService.set` locks `sn_core.users` row, rejects missing (`NotFoundException`) & inactive (`403 NO_ACCESS`), no-op if unchanged, saves & audits `UPDATE` on `sn_core.users`, returns `ProfileView` | spec §2.2, §8.1 | `LanguagePreferenceService.java:30` | `LanguagePreferenceServiceTest.java:48` | [x] |
| Rule 3: `SessionView.SessionUser` & `ProfileView` include `preferredLanguage` populated in `SessionService` (all builders) and `ProfileService.me` | spec §2.3, §6, §8.2 | `ProfileService.java:75` / `SessionService.java:64` | `LanguagePreferenceIntegrationTest.java:182` | [x] |
| **Endpoints** | | | | |
| `PUT /api/auth/language` (`@PreAuthorize("hasAuthority('account.language.change')")`, `Cache-Control: no-store`, returns `ProfileView`) | spec §7 | `AuthController.java:125` | `LanguagePreferenceIntegrationTest.java:182` | [x] |
| **Frontend & i18n** | | | | |
| Rule 4: Pre-login / logged-out uses `sn.lang` from `localStorage` (default `'en'`); login/refresh applies `user.preferredLanguage` to `i18next` and `sn.lang`; logout keeps `sn.lang` | spec §2.4 | `index.ts:58` / `authSlice.ts:173` | `T-49-kannada-user-language.spec.ts:136` | [x] |
| Rule 5a: Topbar `LanguageIcon` menu (`AppLayout.tsx`) lists `English` (`en`) and `ಕನ್ನಡ` (`kn`), calls `i18n.changeLanguage(lang)`, calls `PUT /api/auth/language` when authenticated (reverts + error toast on failure) | spec §2.5, §9 | `AppLayout.tsx:164` | `T-49-kannada-user-language.spec.ts:88` | [x] |
| Rule 5b: `AccountPage.tsx` (`/account`) shows **Language** selector alongside **Start in**, saves via `PUT /api/auth/language`, shows confirmation snackbar | spec §2.5, §9 | `AccountPage.tsx:107` | `T-49-kannada-user-language.spec.ts:191` | [x] |
| Rule 6: `frontend/src/shared/i18n/kn/*.json` created for all 19 namespaces, `SUPPORTED_LANGUAGES = ['en', 'kn']`, and `'collection'` added to `initI18n()` `ns` array | spec §2.6, §9 | `index.ts:43` | `i18n.test.ts:25` | [x] |
| Rule 7: `frontend/src/shared/format/` unchanged (Indian grouping, `dd-MM-yyyy`, IST, Western numerals) | spec §2.7 | `frontend/src/shared/format/` | `money.test.ts` / `date.test.ts` | [x] |
| **Backend Unit Tests** | | | | |
| U1: `LanguagePreferenceServiceTest` — active user sets `kn` → saves `kn`, writes `UPDATE` audit event, returns `ProfileView` with `preferredLanguage = "kn"` | spec §11 U1 | `LanguagePreferenceService.java:30` | `LanguagePreferenceServiceTest.java:48` | [x] |
| U2: `LanguagePreferenceServiceTest` — same language (`en` → `en`) → no DB save, no audit event | spec §11 U2 | `LanguagePreferenceService.java:39` | `LanguagePreferenceServiceTest.java:75` | [x] |
| U3: `LanguagePreferenceServiceTest` — inactive user → throws `ForbiddenException("NO_ACCESS")` | spec §11 U3 | `LanguagePreferenceService.java:35` | `LanguagePreferenceServiceTest.java:90` | [x] |
| U4: `ImplicitGrantsTest` — `AccountPermissions.IMPLICIT` matches `ImplicitGrants` (includes `account.language.change`) | spec §11 U4 | `ImplicitGrants.java:21` | `ImplicitGrantsTest.java:21` / `AccountPermissionsTest.java:11` | [x] |
| **Backend Integration Tests (Testcontainers)** | | | | |
| I1: `PUT /api/auth/language` (`{"language":"kn"}`) → `200`, `ProfileView.preferredLanguage == "kn"`, persisted in `sn_core.users`, audit row created | spec §11 I1 | `AuthController.java:125` | `LanguagePreferenceIntegrationTest.java:182` | [x] |
| I2: `POST /api/auth/login`, `POST /api/auth/refresh`, `GET /api/auth/me` after `PUT /api/auth/language` (`kn`) → `preferredLanguage == "kn"` | spec §11 I2 | `ProfileService.java:75` / `SessionService.java:64` | `LanguagePreferenceIntegrationTest.java:220` | [x] |
| I3: `PUT /api/auth/language` (`{"language":"fr"}` or `null`) → `400 VALIDATION_FAILED` | spec §11 I3 | `LanguagePreferenceRequest.java:7` | `LanguagePreferenceIntegrationTest.java:247` | [x] |
| I4: `PUT /api/auth/language` without token → `401`; without `account.language.change` → `403` | spec §11 I4 | `AuthController.java:123` | `LanguagePreferenceIntegrationTest.java:281` | [x] |
| **Frontend Unit Tests (Vitest)** | | | | |
| FE-U1: `i18n.test.ts` — every key in `en/*.json` exists in `kn/*.json` (and vice versa), no empty string values in `kn/*.json` | spec §11 FE-U1 | `frontend/src/shared/i18n/kn/*.json` | `i18n.test.ts:25` | [x] |
| FE-U2: `i18n.test.ts` — `readStoredLanguage()` accepts `'en'` and `'kn'`, falls back to `'en'` for unknown values | spec §11 FE-U2 | `index.ts:50` | `i18n.test.ts:49` | [x] |
| **Playwright E2E (`frontend/e2e/T-49-kannada-user-language.spec.ts`)** | | | | |
| E1: Staff user switches to `ಕನ್ನಡ` from topbar → UI switches to Kannada, `document.documentElement.lang === 'kn'`, `PUT /api/auth/language` `200`, no console errors/5xx | spec §11 E1 | `AppLayout.tsx:164` | `T-49-kannada-user-language.spec.ts:88` | [x] |
| E2: Reload page, then log out and log back in → app loads in Kannada (`kn`) from persisted `preferredLanguage` | spec §11 E2 | `index.ts:58` / `authSlice.ts:173` | `T-49-kannada-user-language.spec.ts:136` | [x] |
| E3: Go to `/account`, change Language back to `English` → snackbar shown, UI returns to English, persisted across reload | spec §11 E3 | `AccountPage.tsx:107` | `T-49-kannada-user-language.spec.ts:191` | [x] |
| E4: 375px viewport, `PUT /api/auth/language` returns 500 → UI reverts to `en`, error snackbar, no horizontal overflow in `en`/`kn` | spec §11 E4 | `AppLayout.tsx:164` | `T-49-kannada-user-language.spec.ts:222` | [x] |
