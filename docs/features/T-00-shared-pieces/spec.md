# T-00 — Shared pieces (the rest of the harness)

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | A. Foundation (A1) — `docs/order-of-work.md` |
| Loan type | Core (used by both) |
| Branch | `feature/T-00-shared-pieces` (from `develop`) |
| PR | [#21](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/21), merged 2026-12-07 · Developers: Sayeed (backend), Sarthak (frontend) |
| Depends on | none (first ticket). Decisions used: D-12 (IST, English on an i18n base), 8 (three schemas, done), N2 (Capacitor later) |
| Approved by / date | Owner (S Banerjee), 2026-12-04 |

Already delivered under T-00 (not in this spec): repo skeleton, three schemas, Flyway set-up, `Money`, `SecurityConfig`
(deny-all until T-01), ArchUnit rules, Testcontainers, CI, hooks and skills. This spec covers the **remaining shared
pieces** that every feature ticket will import, so no feature ticket has to invent them:

| Side | Pieces |
|---|---|
| Backend `common` | `CurrentUser` · one error format · who-did-it columns (`AuditedEntity`) · injected IST clock · `FileStore` and `Mailer` interfaces with dev implementations · job lock and run log (`JobRunner` + `sn_core.job_run_log`) · request id · safe logging · masking |
| Frontend (new `frontend/`) | Vite + React 19 + TypeScript app shell: theme, layout (drawer on desktop, bottom bar on phone), routing with login state and per-route action guard, one API client that understands the error format, i18n (`en`, Hindi labels kept as data), one formatter (₹ Indian grouping, `dd-MM-yyyy`, IST) |

## 1. Requirement

Every later ticket needs the same plumbing: who is calling, how errors look, who changed a row and when, "today" in
India time, where files and mails go, that a nightly job runs once even when two copies of the app are up, and a
frontend that already has login state, routing, a layout, translations and number/date formatting. In the legacy
app each of these was done in several ways (ten styles of who-did-it, mixed `en-IN` and default locales, IST and
UTC side by side, jobs that can run twice). T-00 builds each of them **once**, with tests, so feature tickets copy
rules not plumbing. Users are developers; the only user-visible parts are the frontend shell and the error messages.

## 2. Business rules

Backend

1. **CurrentUser** is the only source of the acting user. It holds `userId` (Long), `username`, `displayName`,
   `loanType` (workspace: `BUSINESS` | `GROUP`, null before the workspace pick), `branchIds` (Set<Long>) and
   `actions` (Set<String>). It is read from the Spring security context; nothing is ever taken from the request
   body, a header or a query parameter. `CurrentUsers.require()` throws `UnauthenticatedException` (→ 401) when there
   is no authenticated user; `CurrentUsers.find()` returns `Optional`. T-01 fills the principal from the token;
   T-00 defines the class, the accessor and the test support.
2. **System user** id `1` (`SystemUser.ID`) is the actor for jobs and start-up code. T-07 seeds the row; T-00 only
   defines the constant and uses it as the auditor when no user is logged in **and** the caller is a job
   (`JobRunner` sets it); a request with no user never gets the system user as auditor (it is refused at 401 first).
3. **One error format**: every non-2xx body is RFC 9457 problem details (`application/problem+json`) with
   `type` (`about:blank`), `title`, `status`, `detail`, `instance` (request path), plus extensions `code` (stable
   upper-snake string), `requestId`, and for validation `errors: [{field, code, message}]`. Status by kind:

   | Kind | Java | HTTP | `code` |
   |---|---|---|---|
   | Invalid input (Bean Validation, bad enum, bad date, missing parameter, unreadable JSON) | `MethodArgumentNotValidException` and the Spring MVC family | 400 | `VALIDATION_FAILED` |
   | A business rule refused the request | `RuleViolationException(code, message)` | 400 | the exception's code, e.g. `RECEIPT_BACKDATED_TOO_FAR` (set by the feature ticket) |
   | No or bad token | `UnauthenticatedException`, Spring `AuthenticationException` | 401 | `UNAUTHENTICATED` |
   | Logged in but lacks the action or the data scope | `AccessDeniedException` (from `@PreAuthorize`), `ForbiddenException` | 403 | `FORBIDDEN` |
   | Row not found or outside the caller's scope | `NotFoundException(entity, id)` | 404 | `NOT_FOUND` |
   | Unique key or FK clash, optimistic lock, duplicate request id | `ConflictException`, `DataIntegrityViolationException`, `ObjectOptimisticLockingFailureException` | 409 | `CONFLICT` |
   | Anything else | `Exception` | 500 | `INTERNAL_ERROR` |

   `detail` of a 500 is the fixed text "Something went wrong. Quote the request id to support." The exception and
   stack go to the log with the request id. SQL text, class names and stack traces never reach the client.
   Errors raised inside the security filters (401, 403) use the **same** format through an
   `AuthenticationEntryPoint` and `AccessDeniedHandler` registered in `SecurityConfig`.
4. **Request id**: `RequestIdFilter` reads `X-Request-Id` (max 64 chars, `[A-Za-z0-9-]`) or generates a UUID, puts
   it in MDC `requestId`, echoes it in the `X-Request-Id` response header and in every error body.
5. **Who-did-it**: every entity extends `AuditedEntity` (`@MappedSuperclass`): `createdAt LocalDateTime` (IST,
   not updatable), `createdBy Long`, `updatedAt LocalDateTime`, `updatedBy Long`, filled by Spring Data JPA
   auditing. `AuditorAware<Long>` returns `CurrentUser.userId`, else the job actor set by `JobRunner`, else fails
   the write (`IllegalStateException`, no silent nulls). `DateTimeProvider` uses the injected `Clock`. Columns:
   `created_at DATETIME(3) NOT NULL`, `created_by BIGINT NOT NULL`, `updated_at DATETIME(3) NULL`, `updated_by BIGINT NULL`
   (`docs/base/database.md` conventions).
6. **Time**: one `Clock` bean, `Clock.system(AppTime.IST)` where `AppTime.IST = ZoneId.of("Asia/Kolkata")`.
   Business code never calls `LocalDate.now()` / `LocalDateTime.now()` / `Instant.now()` without the clock; an
   ArchUnit rule fails the build on the no-arg forms. JVM default zone is set to IST at start-up
   (`MicrofinApplication`), Jackson `time-zone: Asia/Kolkata`, JDBC already `serverTimezone=Asia/Kolkata` and
   `hibernate.jdbc.time_zone: Asia/Kolkata`. Dates on the API are ISO (`yyyy-MM-dd`, `yyyy-MM-ddTHH:mm:ss`); the
   frontend formats them for display.
7. **Money on the API** is a JSON number with exactly two decimals (`BigDecimal` scale 2, `WRITE_BIGDECIMAL_AS_PLAIN`);
   requests parse numbers into `BigDecimal` (`USE_BIG_DECIMAL_FOR_FLOATS`). The frontend never calculates money.
8. **FileStore** interface (`common.files`): `StoredFile put(FileCategory category, String originalName,
   String contentType, InputStream in, long size)`, `InputStream get(String key)`, `boolean exists(String key)`,
   `void delete(String key)`, `URI viewLink(String key, Duration ttl)`. `StoredFile(key, size, contentType, sha256)`.
   Keys are server-made: `<category>/<yyyy>/<MM>/<uuid>.<ext>`; the original name is kept only as metadata by the
   caller's table (T-33 / T-41), never in the key. `FileCategory` enum: `CUSTOMER_DOCUMENT`, `MEMBER_DOCUMENT`,
   `LOAN_DOCUMENT`, `REPORT_EXPORT`, `OTHER`. T-00 ships `LocalFileStore` (folder `FILE_STORE_DIR`, default
   `./data/files`, profile `dev` and tests). Its `viewLink` returns `/api/files/view?key=…&exp=<epoch>&sig=<hmac>`
   signed with `FILE_STORE_SIGNING_KEY`; the endpoint that serves it is **T-25** (document preview); Azure Blob with
   SAS links is **T-29**. Allowed types and sizes are not enforced here (T-25, question D2).
9. **Mailer** interface (`common.mail`): `void send(MailMessage msg)` where `MailMessage(List<String> to, String
   subject, String templateCode, Map<String,Object> model, List<MailAttachment> attachments)`;
   `MailAttachment(fileName, contentType, byte[] content)`. `MailTemplates.render(templateCode, model)` renders
   `resources/mail/<templateCode>.html` with Thymeleaf. T-00 ships `LoggingMailer` (profiles `dev`, `test`, and
   whenever `MAIL_PROVIDER=log`): logs template code, subject and **number** of recipients, never the addresses or
   the body. A real provider (`MAIL_PROVIDER=brevo` as legacy, or SMTP) is a later ticket (first consumer: T-26
   report mails or T-40 forgot password). The outbox table `notification_outbox` is T-07; until then `Mailer` sends
   directly.
10. **Job lock and run log**: `JobRunner.runOnce(String jobName, LocalDate runDate, JobBody body)` where
    `JobBody` returns `int rowsAffected`:
    1. In its own transaction (`REQUIRES_NEW`) insert `sn_core.job_run_log(job_name, run_date, status=RUNNING,
       started_at=now)`. Unique key `(job_name, run_date)` is the lock. On duplicate key:
       - existing row `SUCCESS` or `RUNNING` younger than `JOB_STALE_AFTER` (default 6 h): return `JobResult.SKIPPED`
         with that reason, log at INFO, do nothing.
       - existing row `FAILED`, or `RUNNING` older than 6 h: take it over with one atomic
         `UPDATE … SET status='RUNNING', started_at=now, finished_at=NULL, attempts=attempts+1 WHERE id=? AND status=<seen>`;
         if 0 rows updated, another copy won: `SKIPPED`.
    2. Set the job actor to `SystemUser.ID` for the thread (so `AuditedEntity` gets `created_by = 1`), run the body
       in a new transaction.
    3. On success: `UPDATE` to `SUCCESS`, `finished_at`, `rows_affected`. Return `JobResult.RAN(rows)`.
    4. On exception: `UPDATE` to `FAILED`, `message = exception class + message, truncated to 1000 chars, PII-masked
       with rule 12`; rethrow.
    Status updates are `REQUIRES_NEW` so they survive the body's rollback. `@EnableScheduling` is turned on; every
    `@Scheduled` method in later tickets must call `JobRunner.runOnce`, and an ArchUnit rule checks that classes
    with `@Scheduled` methods depend on `JobRunner`. Cron zone is always `Asia/Kolkata`.
11. **Masking** (`common.text.Mask`): `aadhaar("123456789012") → "•••• •••• 9012"`, `pan("ABCDE1234F") → "••••••234F"`,
    `phone("9876543210") → "••••••3210"`, generic `last4(value)` (null / blank / ≤ 4 chars → null) exactly as legacy
    `MaskUtil`. DTOs return masked values by default; the "view full" action is defined by the first ticket that
    shows a full number (T-33 customers), not here.
12. **Safe logging**: logback pattern `%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%X{requestId:-}] %logger{36} - %msg%n`
    through `PiiMaskingConverter`, which replaces in every message: 12-digit runs (Aadhaar) → `••••••••` + last 4,
    PAN pattern `[A-Z]{5}[0-9]{4}[A-Z]` → `••••••` + last 4, 10-digit runs starting 6–9 (Indian mobile) → `••••••`
    + last 4, and `password=…`, `token=…`, `Bearer …` → `***`. This is a safety net; the rule stays "never log
    entities or request bodies". No `System.out`; an ArchUnit rule forbids `java.io.PrintStream` use in `main`.
13. **Configuration** only from environment / `.env`: `FILE_STORE_DIR`, `FILE_STORE_SIGNING_KEY`, `MAIL_PROVIDER`
    (`log` default), `MAIL_FROM_ADDRESS`, `MAIL_FROM_NAME`, `JOB_STALE_AFTER` (ISO duration, default `PT6H`).
    `.env.example` lists them with placeholder values. The app refuses to start outside profile `dev`/`test` if
    `FILE_STORE_SIGNING_KEY` is missing or shorter than 32 chars.

Frontend

14. **API base URL** comes from `VITE_API_BASE_URL` at build time; the build fails (Vite plugin check) if it is
    unset. In `npm run dev` it defaults to `http://localhost:8080/api`.
15. **API client** (one axios instance, `src/shared/api/client.ts`): adds `Authorization: Bearer <accessToken>` when
    logged in, `X-Request-Id` (UUID per call), `Accept-Language` (current language). A non-2xx response is turned
    into `ApiError {status, code, title, detail, errors, requestId}` from the problem-details body (rule 3); a
    network failure becomes `{status: 0, code: 'NETWORK'}`. A `401` clears the session and goes to `/login`
    (keeping `returnTo`). A `403` shows the forbidden message, no redirect. Error text shown to the user comes from
    i18n by `code` (`errors.<CODE>`), falling back to `detail`.
16. **Login state** (`authSlice`): `{status: 'anonymous'|'authenticated', accessToken, user: {id, username,
    displayName, workspaces: ('BUSINESS'|'GROUP')[], branchIds: number[]}, workspace: 'BUSINESS'|'GROUP'|null,
    actions: string[]}`. Persisted to `localStorage` key `sn.session` (as legacy persisted token and actions).
    Actions and the workspace list are what the server returns at login / workspace pick (T-01 defines the
    endpoints; this ticket fixes the **client-side** shape and documents it in §6 so T-01 either returns it or
    changes this slice in its own spec). The login page posts `{username, password}` to `POST /api/auth/login` and
    expects the session shape; the workspace pick posts `{loanType}` to `POST /api/auth/workspace`. Until T-01 these
    calls fail with the real backend; the Playwright tests mock them.
17. **Routing** (`react-router` data router): `/login`, `/select-workspace`, `/unauthorized`, `/not-found`, and
    `/app/*` behind `RequireAuth` (no session → `/login?returnTo=…`; session without workspace and more than one
    workspace → `/select-workspace`; exactly one workspace → picked automatically). Each app route declares
    `requiredAction`; `RequireAction` renders the page only if `actions` contains it, else `/unauthorized`. The same
    `actions` list hides menu items and buttons (`<Can action="…">`, `useCan()`): OR semantics when several are
    given, as legacy. `/app` lands on the first allowed menu entry (as legacy `getFirstAllowedPath`); with none →
    `/unauthorized`. Hiding is convenience only; the server checks every call.
18. **Layout**: MUI theme with legacy brand colours (primary `#2c387e`, secondary `#ff5722`, background `#f5f7fa`,
    Roboto). Desktop (≥ `md`): top bar + permanent 240 px drawer with grouped menu. Phone (< `md`): top bar with
    title and a bottom navigation bar of up to 5 entries plus "More". The top bar shows display name, workspace chip
    (switch when the user has both), language menu, logout. Menu items come from a typed static registry
    `src/app/menu.tsx` _(corrected 2026-12-07: `.tsx` for the JSX icons, verified in frontend/src/app/menu.tsx:1)_ (`{key, labelKey, path, icon, requiredAction, group}`), filtered by `actions`; **T-06
    replaces `app/menu.tsx` with the server-sent tree (`sn_core.menu_item`, `GET /api/me/menu`) and sets the phone bottom bar to up to 4 per-role shortcuts plus "More"** _(T-06, pending merge)_. T-00 ships one real entry
    (`home`, path `/app/home`, action `home.view`) and the placeholder Home page; it is a placeholder action for the
    shell only, listed here so T-03's catalogue includes it.
19. **i18n**: `i18next` + `react-i18next`, resources `src/shared/i18n/<lang>/*.json` split by area (`common`,
    `shell`, `errors`, `validation`). Default and only language in T-00: `en`. Labels the legacy business form shows
    bilingually (for example "पूरा नाम / Full Name") stay bilingual **as the English resource string** when T-34
    adds them, so Hindi is data not code. Language is chosen from `localStorage` key `sn.lang` (default `en`),
    exposed in the top bar; a second language (Kannada, T-49) means adding a folder. No hard-coded user-visible
    strings in components: eslint `i18next/no-literal-string` on JSX text (warn in T-00, error from T-01).
20. **One formatter** (`src/shared/format/`), the only place that formats money, numbers, dates and times:
    - `formatMoney(value: string|number|null, opts?: {paise?: 'auto'|'always'|'never', symbol?: boolean})` →
      `₹1,00,000` when paise are zero and `paise` is `auto` (default), `₹1,00,000.50` otherwise; `always` gives
      `₹1,00,000.00`; negative as `-₹500`; null → `—`. Indian grouping via `Intl.NumberFormat('en-IN')`.
      Inputs are strings/numbers already rounded by the server; the formatter never rounds except to display.
    - `formatNumber(value, maxFractionDigits = 0)` Indian grouping, `formatPercent(rate)` → `12.5%`.
    - `formatDate(iso: string|null)` → `dd-MM-yyyy`; `formatDateTime(iso)` → `dd-MM-yyyy hh:mm a` (12-hour, IST);
      `formatTime(iso)` → `hh:mm a`; `toApiDate(Date|Dayjs)` → `yyyy-MM-dd`. All in `Asia/Kolkata` (dayjs with
      `utc` + `timezone` plugins, default zone set once). MUI date pickers use the dayjs adapter and `dd-MM-yyyy`.
    - Legacy mixed `en-IN` and default locales and `yyyy-MM-dd` on screen; the new app shows `dd-MM-yyyy` everywhere
      and sends ISO.
21. **No customer data in the browser console**: eslint `no-console: error` (allowed only in `src/shared/log.ts`,
    which logs only in dev). No request/response bodies are logged.
22. **Every FE change ships a Playwright test**; T-00 adds the Playwright set-up (`frontend/e2e/`, Chromium, API
    mocked with `page.route`) and Vitest for the formatter and reducers, and wires lint, unit and e2e into CI.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Principal is a `CurrentUser(userId, username, email)` built in the JWT filter and stored in the security context | `be-main/src/main/java/sreenidhi/microfinanceSystem/security/JwtAuthenticationFilter.java:55-66`, `security/CurrentUser.java:3-17` | Yes (richer: loan type, branches, actions; Long id) |
| 2 | Authorities are role names `ROLE_<NAME>` from the DB on each request | `security/RoleAuthorityMapper.java:39-55` | No → actions (CLAUDE.md rule 5); T-01/T-03 |
| 3 | Errors are plain strings `"Error: …"`; 400 for IllegalArgument/IllegalState and plain `RuntimeException`, 403 AccessDenied, 404 NoSuchElement, 409 for data-integrity clashes without SQL text, 500 generic text with details in the log | `exception/GlobalExceptionHandler.java:36-73` | Status mapping kept; body becomes problem details with `code` |
| 4 | Aadhaar/PAN masked on the server, keep last 4, `•` fill, Aadhaar grouped `•••• •••• 9012`; null for ≤ 4 chars | `util/MaskUtil.java:13-30` | Yes, same output |
| 5 | Penalty job runs at 23:30 IST with an injected `Clock` test seam and a per-month run log that stops double runs | `service/impl/PenaltyScheduler.java:24-60` | Pattern kept and generalised: `Clock` bean, `JobRunner` for every job |
| 6 | Other jobs have no lock; nightly cron with `zone = "Asia/Kolkata"` or none | `Scheduler/TemporaryAllocationReversionScheduler.java:28`, `Scheduler/LoanEmiScheduler/EmiDueAndPenaltyScheduler.java:37` | No → every job through `JobRunner` |
| 7 | Mixed zones: IST → UTC conversion for schedule times | `model/EmailScheduleConfig.java:35-79` | No → IST everywhere (D-12, O1) |
| 8 | Who-did-it: `created_at/updated_at` via Hibernate timestamps, `created_by/updated_by VARCHAR(50)` set by hand | `model/Customer.java:66-78` | Columns kept; `BIGINT` user id, filled automatically |
| 9 | Personal data logged (customer name, phone) | `serviceimpl/collection/PaymentCollectionServiceImpl.java:1622` | No → rule 12 |
| 10 | Mail through Brevo REST API with key from properties, `@Async` | `service/impl/EmailSenderServiceImpl.java:23-80` | Interface only; provider later |
| 11 | Files to Cloudinary, one method per loan type | `service/CloudinaryService.java:9-16` | No → one `FileStore`, private storage (N3) |
| 12 | FE base URL: `VITE_API_BASE_URL` else localhost; bearer from the store; 401 → logout and purge | `fe-main/src/api/axiosInstance.js:11-47` | Yes (build fails if unset; 401 keeps `returnTo`) |
| 13 | Route guard: token → loan type → role pick → action (case-insensitive) else `/unauthorized`; landing goes to first allowed path | `fe-main/src/components/Auth/SecureRoute.jsx:16-54`, `utils/Navigation.js` | Yes (workspace instead of role pick; exact-case codes) |
| 14 | Permission check is OR over the user's actions | `fe-main/src/utils/permissionUtils.js:34-41`, `hooks/usePermission.js:19-21` | Yes |
| 15 | Token, loan type, roles and actions persisted in `localStorage` via redux-persist | `fe-main/src/redux/store.js:17-27` | Yes (one key `sn.session`, no redux-persist) |
| 16 | Menu built from loan type **and role name** in the layout | `fe-main/src/components/Layout/MainLayout.jsx:225-322` | No → by action; server tree in T-06 |
| 17 | Drawer 240 px on web, bottom navigation on the Capacitor app | `fe-main/src/components/Layout/MainLayout.jsx:5-60` | Yes, by screen width instead of platform |
| 18 | Theme: primary `#2c387e`, secondary `#ff5722`, background `#f5f7fa`, Roboto | `fe-main/src/App.jsx:107-115` | Yes |
| 19 | Money formatted ad hoc per screen with `en-IN`, sometimes 0 decimals | `fe-main/src/components/collections/ActiveApplicants.jsx:27`, `components/common/KpiCard.jsx:5`, `pages/AgentCollection.jsx:699-702` | No → one formatter |
| 20 | Dates shown as `yyyy-MM-dd` or `toLocaleDateString("en-IN")`; three date libraries | `pages/AgentCollection.jsx:194-201`, `components/collections/ActiveApplicants.jsx:132`, `fe-main/package.json` (date-fns, dayjs, moment) | No → `dd-MM-yyyy`, dayjs only |
| 21 | Bilingual Hindi/English labels hard-coded on the business form | `fe-main/src/LoanApplication/PersonalInformation.jsx:755,861,1017` | Kept as i18n data (T-34 adds the strings) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| 1 | `"Error: …"` string bodies | RFC 9457 problem details with stable `code` and `requestId` | architecture §4 "Errors"; FE maps codes to messages |
| 2 | `ROLE_*` authorities, roles in code | Action codes only; `CurrentUser.actions` | CLAUDE.md rule 5 |
| 3 | `created_by VARCHAR(50)` by hand, ten styles | `AuditedEntity`, `BIGINT` user id, automatic | features L6; database conventions |
| 4 | IST and UTC mixed | IST everywhere, injected `Clock` | D-12, O1 |
| 5 | Jobs without a lock | `JobRunner` + `job_run_log` unique (job, date) | K5; architecture §4 "Job lock and log" |
| 6 | Cloudinary public URLs; Brevo hard-wired | `FileStore` / `Mailer` interfaces; dev implementations | N3; architecture §3 |
| 7 | Menu by role name | Menu by action, registry now, server tree in T-06 | architecture §8 |
| 8 | Mixed formats, three date libraries, no i18n | One formatter, dayjs, i18next | L8, D4, D5 |
| 9 | Public marketing pages (Home, About, Contact, Services) inside the app | Not built | Out of scope for a loan system; see open question 2 |
| 10 | JavaScript | TypeScript | Playwright specs are `.ts` in CLAUDE.md; typed session and API shapes stop guessing |
| 11 | Capacitor shell in the FE repo from the start | Web shell only in T-00; Capacitor wrap in T-30 (N2) | order-of-work: N2 blocks T-06, T-20, T-30 |
| 12 | — | Home placeholder has a "check connection" button calling `GET /api/test/ping` (no backend); Playwright P7/P8 use it to trigger 401/403 _(added 2026-12-07, owner review)_ | Test hook for the shell; T-22 replaces the Home page |
| 13 | `MaskUtil.last4` re-masks an already-masked value | `Mask.*` returns null for a value containing `•` _(added 2026-12-07, owner review)_ | Nothing safe to reveal; avoids double masking |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.job_run_log` | New | lock and run log for every job; unique `(job_name, run_date)` |

```sql
-- backend/src/main/resources/db/migration/V1__T-00_job_run_log.sql
CREATE TABLE sn_core.job_run_log (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    job_name      VARCHAR(80)   NOT NULL,
    run_date      DATE          NOT NULL,
    status        VARCHAR(30)   NOT NULL,                 -- RUNNING, SUCCESS, FAILED
    started_at    DATETIME(3)   NOT NULL,
    finished_at   DATETIME(3)   NULL,
    rows_affected INT           NULL,
    attempts      INT           NOT NULL DEFAULT 1,
    message       VARCHAR(1000) NULL,
    created_at    DATETIME(3)   NOT NULL,
    created_by    BIGINT        NOT NULL,                 -- system user 1; row seeded by T-07
    updated_at    DATETIME(3)   NULL,
    updated_by    BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_run_log_job_date (job_name, run_date),
    KEY ix_job_run_log_status (status, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

`attempts` is added to the `database.md` draft of this table (take-over counter). No FK to `user_login`: that
table does not exist until T-07; user references in `sn_core` log tables stay unenforced by design (audit rows
must outlive users).

Action seeds: **N/A** — `sn_core.actions` and `role_action_mapping` are created in T-07 / T-03. The one action
this ticket introduces, `home.view` (open the Home placeholder page), must be included in T-03's catalogue seed.

Data from legacy: **N/A** — nothing is migrated into `job_run_log`.

## 6. Domain / DTOs

Backend, package `com.shreenidhi.microfin.common`

| Class | Package | New/Changed | Fields / members |
|---|---|---|---|
| `CurrentUser` | `common.security` | New | `record(Long userId, String username, String displayName, LoanType loanType, Set<Long> branchIds, Set<String> actions)`; `hasAction(String)` |
| `LoanType` | `common` | New | enum `BUSINESS, GROUP` |
| `CurrentUsers` | `common.security` | New | static `require()`, `find()`; reads `SecurityContextHolder` principal of type `CurrentUser` |
| `UnauthenticatedException`, `ForbiddenException`, `NotFoundException`, `ConflictException`, `RuleViolationException` | `common.error` | New | all extend `ApiException(HttpStatus status, String code, String detail)` |
| `ApiExceptionHandler` | `common.error` | New | `@RestControllerAdvice extends ResponseEntityExceptionHandler`; builds `ProblemDetail` per rule 3 |
| `ProblemAuthEntryPoint`, `ProblemAccessDeniedHandler` | `common.security` | New | same body for filter-level 401 / 403 |
| `RequestIdFilter` | `common.web` | New | `OncePerRequestFilter`; header `X-Request-Id`, MDC key `requestId` |
| `JacksonConfig` | `common.web` | New | `BigDecimal` plain, `USE_BIG_DECIMAL_FOR_FLOATS`, ISO dates, IST |
| `AppTime` | `common.time` | New | `IST`, `today(Clock)`, `now(Clock)` |
| `ClockConfig` | `common.time` | New | `@Bean Clock` IST system clock |
| `AuditedEntity` | `common.persistence` | New | `@MappedSuperclass @EntityListeners(AuditingEntityListener)`: `createdAt, createdBy, updatedAt, updatedBy` |
| `JpaAuditingConfig`, `CurrentUserAuditorAware`, `ClockDateTimeProvider` | `common.persistence` | New | `@EnableJpaAuditing(auditorAwareRef, dateTimeProviderRef)` |
| `SystemUser`, `JobActor` | `common.security` | New | `ID = 1L`; thread-local set/cleared by `JobRunner` |
| `FileStore`, `StoredFile`, `FileCategory`, `LocalFileStore`, `FileStoreProperties` | `common.files` | New | rule 8; `@ConfigurationProperties("app.files")` |
| `Mailer`, `MailMessage`, `MailAttachment`, `MailTemplates`, `LoggingMailer`, `MailProperties` | `common.mail` | New | rule 9; `@ConfigurationProperties("app.mail")` |
| `JobRunner`, `JobBody`, `JobResult`, `JobRunLog` (entity), `JobRunLogRepository`, `JobProperties` | `common.jobs` | New | rule 10; `JobRunLog extends AuditedEntity`, `@Table(catalog = "sn_core", name = "job_run_log")` (**catalog, not schema**: Hibernate's MySQL dialect drops `schema`, so the entity would silently resolve against the connection default) |
| `Mask` | `common.text` | New | rule 11 |
| `PiiMaskingConverter` | `common.logging` | New | logback `ClassicConverter` for rule 12 |
| `ArchitectureTest` | test `architecture` | Changed | add: no `*.now()` without clock in `main`; `@Scheduled` classes depend on `JobRunner`; no `PrintStream` |
| `WithCurrentUser` + factory | test `common.security` | New | `@WithCurrentUser(id=…, loanType=…, actions={…}, branches={…})` for MockMvc tests |

Frontend, `frontend/src`

| Item | Path | Fields |
|---|---|---|
| `Session` | `shared/api/types.ts` | `{accessToken: string; user: {id: number; username: string; displayName: string; workspaces: LoanType[]; branchIds: number[]}; workspace: LoanType \| null; actions: string[]}` |
| `ApiError` | `shared/api/types.ts` | `{status: number; code: string; title: string; detail: string; errors?: {field: string; code: string; message: string}[]; requestId?: string}` |
| `authSlice` | `features/core/auth/authSlice.ts` | state per rule 16; actions `sessionStarted(Session)`, `workspacePicked(LoanType, actions)`, `loggedOut()`; persistence middleware to `sn.session` |
| `MenuItem` | `app/menu.tsx` | `{key: string; labelKey: string; path: string; icon: ReactNode; requiredAction: string; group?: string}` |
| `client` | `shared/api/client.ts` | axios instance, interceptors (rule 15) |
| `format` | `shared/format/money.ts`, `date.ts`, `number.ts` | rule 20 |
| `i18n` | `shared/i18n/index.ts`, `en/{common,shell,errors,validation}.json` | rule 19 |

Login contract expected by the frontend (for T-01 to confirm or change in its spec):
`POST /api/auth/login {username, password}` → `200 Session` (workspace null when the user has both loan types);
`POST /api/auth/workspace {loanType}` → `200 Session` with `workspace` and `actions` set; `POST /api/auth/logout` →
`204`.

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| — | **N/A** — T-00 adds no business endpoint; `SecurityConfig` keeps `denyAll` except actuator health/info | | | | |

Test-scope only (under `src/test`, never shipped): `TestEchoController` with `GET /api/test/me`
(`hasAuthority('test.me')`), `POST /api/test/validate` (`hasAuthority('test.validate')`, a `@Valid` body),
`GET /api/test/boom/{kind}` (`hasAuthority('test.boom')`) raising each exception kind, used to prove rules 1, 3, 4.
Acting user comes from the security context, never from the payload.

## 8. Service logic

**JobRunner.runOnce** (rule 10), transactions:

```
runOnce(jobName, runDate, body):
  tx1 (REQUIRES_NEW): insert RUNNING row
      duplicate → read existing
         SUCCESS, or RUNNING and started_at > now - staleAfter → return SKIPPED(reason)
         FAILED, or stale RUNNING → UPDATE … WHERE id=? AND status=? (0 rows → SKIPPED)
  JobActor.set(SystemUser.ID)
  try   tx2 (REQUIRES_NEW): rows = body.run()
        tx3 (REQUIRES_NEW): UPDATE SUCCESS, finished_at, rows_affected
        return RAN(rows)
  catch e:
        tx3' (REQUIRES_NEW): UPDATE FAILED, finished_at, message = masked(e)
        throw e
  finally JobActor.clear()
```

**Error handling**: `ApiExceptionHandler` builds `ProblemDetail`, sets `code`, `requestId` (from MDC), `errors`
(field errors from `BindingResult`, `code` = constraint name upper-snake, `message` = resolved message), logs 5xx at
ERROR with stack, 4xx at DEBUG without stack. `ResponseEntityExceptionHandler` overrides map Spring MVC errors to
`VALIDATION_FAILED` 400 (unreadable body, type mismatch, missing parameter) and keep 405 / 406 / 415 with code
`METHOD_NOT_ALLOWED` / `NOT_ACCEPTABLE` / `UNSUPPORTED_MEDIA_TYPE`; unknown path → 404 `NOT_FOUND`.

**Auditing**: `CurrentUserAuditorAware.getCurrentAuditor()` = `CurrentUsers.find().map(userId)` or
`JobActor.get()`; both empty → `IllegalStateException("no auditor: write outside a request or a job")`.

**Frontend bootstrap**: `main.tsx` → load session from `localStorage` → `i18n.init` → `<Provider><ThemeProvider>
<LocalizationProvider dateAdapter={AdapterDayjs}><RouterProvider>`; `RequireAuth` and `RequireAction` as rule 17.

No stage or loan status values are touched in this ticket.

## 9. Screens

| Item | Detail |
|---|---|
| Screens | `frontend/src/features/core/auth/LoginPage.tsx` (username, password, error banner, loading), `SelectWorkspacePage.tsx` (two cards: Business, Group), `app/layout/AppLayout.tsx` (top bar, drawer / bottom bar, content outlet), `features/core/home/HomePage.tsx` (placeholder: greeting, workspace, formatted sample date and amount for the smoke test), `shared/pages/UnauthorizedPage.tsx`, `NotFoundPage.tsx` |
| Route + required action | `/login`, `/select-workspace`, `/unauthorized`, `/not-found`: none. `/app/home`: `home.view` |
| Menu entry | `home` (group "Home"); every later ticket adds its entries to `app/menu.tsx` until T-06 moves them to the server |
| Replaces legacy screens | `WebLogin.jsx` / `NativeLogin.jsx` / `LoginForm.jsx` (login, same fields), `SelectRole*.jsx` (becomes workspace pick), `MainLayout.jsx` + `MobileAppBar.jsx` (layout), `Unauthorized.jsx`. Public pages `Home/About/Contact/Services/GroupLoan/BusinessLoan.jsx` not replaced (open question 2) |

Phone: content width 100 %, bottom bar 56 px, no drawer; forms stack. Desktop: 240 px drawer, content max 1400 px.

## 10. Edge cases

- Two app copies start the same job in the same second: one insert wins the unique key; the other reads the row
  as RUNNING and skips.
- A job crashes mid-way (no FAILED update written): the row stays RUNNING; after `JOB_STALE_AFTER` the next run
  takes it over and `attempts` becomes 2.
- The body of a job rolls back: `job_run_log` still shows FAILED (status updates are `REQUIRES_NEW`).
- A request arrives with an `X-Request-Id` longer than 64 chars or with other characters: it is ignored and a UUID
  is generated.
- Validation error with a nested field (`guarantors[1].phone`): `field` keeps the full path.
- `Mask.aadhaar` on an already masked or short value: returns null (nothing safe to reveal). _(corrected 2026-12-07: legacy `MaskUtil.last4` returns null only for null, blank or ≤ 4 chars; an already-masked value is re-masked. The new null for masked input is a deliberate difference, Differs row 13; verified in `be-main/src/main/java/sreenidhi/microfinanceSystem/util/MaskUtil.java:13-30`)_
- `PiiMaskingConverter` must not mask amounts such as `100000000000.00` (12 digits followed by `.`): only runs
  bounded by non-digits and not followed by `.` + digit are treated as Aadhaar.
- `formatMoney("1000.5")` → `₹1,000.50` (two decimals once paise are non-zero); `formatMoney("0")` → `₹0`;
  `formatMoney("-250.00")` → `-₹250`; `formatMoney(undefined)` → `—`.
- `formatDate("2026-12-31")` stays `31-12-2026` in any browser zone (date-only values are not shifted);
  `formatDateTime("2026-12-31T23:30:00")` is shown as IST `31-12-2026 11:30 pm`.
- Session in `localStorage` with an unknown shape (older build): discarded, user sent to `/login`.
- User with one workspace: `/select-workspace` is skipped. User with none: `/unauthorized`.
- `401` while on `/login` itself: no redirect loop (interceptor ignores auth endpoints).
- `FILE_STORE_SIGNING_KEY` missing in `prod`: start-up fails with a clear message; in `dev`/`test` a fixed dev key is
  used and a WARN is logged.
- `LocalFileStore.put` with a key collision (UUID clash) → `ConflictException`; `get` of a missing key → `NotFoundException`.
- Path traversal in a key (`../`): `LocalFileStore` rejects keys that do not match `^[a-z_]+/\d{4}/\d{2}/[0-9a-f-]{36}(\.[a-z0-9]{1,8})?$`.

## 11. Tests

**Backend unit**

| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `MaskTest` | the four legacy examples from `MaskUtil` plus null / blank / 4-char → null; spaces and hyphens stripped |
| U2 | `PiiMaskingConverterTest` | a message with Aadhaar, PAN, mobile, `password=x`, `Bearer abc` → all masked; an amount `100000000000.00` and a 12-digit run inside a longer number untouched |
| U3 | `AppTimeTest` | fixed clock at `2026-12-31T23:30+05:30` → `today()` = 2026-12-31 (not the UTC date) |
| U4 | `ApiExceptionHandlerTest` (standalone MockMvc with `TestEchoController`) | each kind in rule 3 → status, `code`, `requestId`, `application/problem+json`; 500 detail is the fixed text and the body has no class name |
| U5 | `JobRunnerTest` (mocked repository) | SKIPPED on SUCCESS row; SKIPPED on fresh RUNNING; take-over on FAILED and stale RUNNING; FAILED written and exception rethrown; `JobActor` cleared in `finally` |
| U6 | `MailTemplatesTest` | sample template `test-mail` with model → HTML contains the values; missing template → `IllegalArgumentException` |
| U7 | `LoggingMailerTest` | `send` logs template code and recipient **count**; the log line contains no address |
| U8 | `LocalFileStoreTest` (temp dir) | put → key pattern, size, sha256; get round-trips; delete; bad key rejected; `viewLink` has `exp` and `sig` and verifies with the key |
| U9 | `ArchitectureTest` additions | `LocalDate.now()` without args in `main` fails; class with `@Scheduled` not using `JobRunner` fails; `System.out` fails (negative fixtures under `src/test` prove the rules fire) |

**Backend integration (Testcontainers)**: including a 403 per endpoint for a user without the action

| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Flyway on empty MySQL | — | `V1` applies; `sn_core.job_run_log` exists with the unique key; `ddl-auto: validate` passes for `JobRunLog` **with the test datasource URL pointing at `sn_business`**, which proves `catalog` is honoured (an entity mapped with `schema` would fail validation here) |
| I2 | `JobRunner.runOnce("test.job", today, body)` twice in parallel (2 threads) | system | exactly one RAN, one SKIPPED; one row, SUCCESS, `rows_affected` from the body |
| I3 | `runOnce` with a body that throws | system | row FAILED with masked message; second call takes over (`attempts` 2) and succeeds |
| I4 | Save a `JobRunLog` inside `runOnce` | system | `created_by = 1`, `created_at` = clock time (fixed clock in test), `updated_*` null; after update `updated_by = 1` |
| I5 | Save an `AuditedEntity` with no user and no job actor | — | `IllegalStateException`, nothing written |
| I6 | `GET /api/test/me` | `@WithCurrentUser(id=7, loanType=BUSINESS, actions={"test.me"}, branches={3})` | 200 body `{userId:7, loanType:"BUSINESS", branchIds:[3]}` |
| I7 | `GET /api/test/me` | user without `test.me` | 403 problem body `code=FORBIDDEN`, `requestId` present, header `X-Request-Id` echoed |
| I8 | `GET /api/test/me` | no user | 401 problem body `code=UNAUTHENTICATED` (entry point path) |
| I9 | `POST /api/test/validate` with `{"amount": "abc"}` and with missing field | user with action | 400 `VALIDATION_FAILED`, `errors[].field` set |
| I10 | `POST /api/test/validate` with `X-Request-Id: abc-123` | user with action | response header and body `requestId` = `abc-123`; with a 100-char id → a UUID instead |
| I11 | `GET /api/test/boom/{kind}` for each kind | user with action | statuses per rule 3; 500 body has fixed detail; log captured contains the stack and the request id |
| I12 | `GET /actuator/health` | none | 200 (unchanged) |

**Playwright (`frontend/e2e/T-00-shared-pieces.spec.ts`)**, API mocked with `page.route`

| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | anonymous | open `/app/home` | redirected to `/login?returnTo=/app/home` |
| P2 | anonymous | login with mocked 401 problem body `code=BAD_CREDENTIALS` | error banner shows the i18n text for that code; stays on `/login` |
| P3 | user with both workspaces | login (mock returns `workspace: null`, `workspaces: [BUSINESS, GROUP]`) | lands on `/select-workspace`; pick Business (mock returns actions `[home.view]`) → `/app/home`; chip shows "Business" |
| P4 | user with one workspace | login | goes straight to `/app/home`, no workspace page |
| P5 | user without `home.view` | login | `/unauthorized`; menu shows no Home entry |
| P6 | user with `home.view` | open `/app/home` | Home page shows `₹1,00,000.50` and `31-12-2026` for the fixed sample values; menu has Home |
| P7 | user | mock `GET /api/test/ping` → 401 | session cleared, redirected to `/login?returnTo=…` |
| P8 | user | mock returns 403 problem | snackbar with forbidden text; still on the page |
| P9 | user | reload the page | session restored from `localStorage`; stays logged in |
| P10 | user, viewport 390×844 | open `/app/home` | bottom bar visible, drawer hidden; at 1280×800 drawer visible, bottom bar hidden |
| P11 | user | logout from the top bar | `localStorage` key `sn.session` removed; `/login` |
| P12 | user | switch language menu (only `en` available) | menu lists `English`; `document.documentElement.lang === 'en'` |

**Frontend unit (Vitest, `frontend/src/**/*.test.ts`)**: `formatMoney` cases from §10, `formatDate` / `formatDateTime`
with a non-IST `TZ`, `authSlice` reducers and persistence, `client` error mapping (problem body, network error,
non-JSON body).

**Manual** (only what can't be automated)

| ID | Steps | Expected |
|---|---|---|
| M1 | Start backend with `prod` profile and no `FILE_STORE_SIGNING_KEY` | start-up fails with a message naming the variable, no stack of secrets |

CI: `pr-checks.yml` frontend job adds `npm run test` (Vitest) and `npx playwright install --with-deps chromium &&
npm run test:e2e` after `npm run build`; `.claude/scripts/run-tests.js --fe --e2e` runs the same locally.

## 12. Rollback

Code: revert the PR. DB: `DROP TABLE sn_core.job_run_log;` and `DELETE FROM sn_core.flyway_schema_history WHERE
version = '1';` (Flyway has no automatic undo). Data impact: none; the table holds only job history.

## 13. Docs to update (docs-sync)

- [ ] `docs/base/database.md` — `job_run_log` gets `attempts`; note it is created in T-00, not T-07
- [ ] `docs/base/api.md` — create with the error format and the login contract the frontend expects
- [ ] `docs/base/screens.md` — create with Login, Select workspace, Layout, Home, Unauthorized
- [ ] `docs/architecture.md` — §4 "Shared building blocks": mark delivered; §9 add TypeScript, dayjs, i18next
- [ ] `docs/order-of-work.md` / `tracker.md` — T-07 row: "audit log, outbox" (job log moved to T-00); T-03: include `home.view`
- [ ] `docs/developer-setup.md` — frontend section (exists now), new env vars, Playwright
- [ ] `docs/KNOWN_GAPS.md` — Spring Boot version wording (see assumption 1)

## 14. Assumptions

1. **Spring Boot 4.2** as in `backend/pom.xml` and `architecture.md`, not the "3.5" in CLAUDE.md; code wins. Logged
   in `docs/KNOWN_GAPS.md` for the owner to fix the one line.
2. **`job_run_log` moves from T-07 to T-00**: a job lock is nothing without its table, and T-07 depends on T-00.
   T-07 keeps `audit_log` and `notification_outbox`.
3. **Frontend in TypeScript**, Vite 7, React 19, MUI 7, Redux Toolkit 2, React Router 7 (data router), axios,
   dayjs (with `utc` / `timezone`), i18next + react-i18next, Vitest, Playwright, ESLint 9 flat config with
   `typescript-eslint`, `react-hooks`, `i18next`. No redux-persist (a 40-line persistence middleware is enough and
   keeps one storage key).
4. **Paise shown only where non-zero** (open-questions D5 suggestion), 12-hour time, `dd-MM-yyyy`.
5. **English only in T-00**; the i18n framework is in place, Kannada is T-49 (decision D-12 "English as today").
6. **Access token in `localStorage`** as legacy; T-04 (refresh token, idle timeout) may move it. Not a T-00 decision
   to change.
7. **Login and workspace endpoints are owned by T-01**; T-00 fixes only the client-side `Session` shape and the two
   paths it calls. T-01's spec must either return this shape or change `authSlice` as part of T-01.
8. **The `home.view` action and the Home placeholder** exist so the shell can be tested end to end; T-22 (dashboard)
   replaces the page and may rename the action in its spec.
9. **Mail templates with Thymeleaf** (adds `spring-boot-starter-thymeleaf`); no real mail provider in T-00.
10. **`LocalFileStore.viewLink` is signed but unserved** until T-25 adds the preview endpoint; T-29 swaps in Azure
    Blob SAS links behind the same method.
11. **`JOB_STALE_AFTER` = 6 hours**; nightly jobs are expected to finish in minutes.
12. **Who-did-it columns without FK** to `user_login` on log tables; feature tables may add the FK in their own
    migrations once `user_login` exists (T-07).

## 15. Open questions

1. **Business-rule errors: 400 or 422?** This spec keeps legacy's 400 with a distinguishing `code`. Say if 422 is
   preferred; it is a one-line change before build.
2. **Public website pages** (Home, About, Contact, Services, Business loan, Group loan) that live inside the legacy
   frontend: drop from the new app (assumed), or keep as a separate static site? Not building them here either way.
3. **`FileStore` in production before T-29**: is a local-disk store on the Container App acceptable for the first
   months, or must T-29 land before any customer file is uploaded (T-33)? Affects T-29's place in the order only.
4. **Request id format** from the frontend: a UUID per call (assumed) is enough for support; say if a user-visible
   short code (8 chars) is wanted on error pop-ups instead.
