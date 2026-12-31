# Developer setup

How to get from a fresh machine to a running backend and a working Claude Code session. About an hour.
Read [CLAUDE.md](../CLAUDE.md) first: it has the rules every change must follow.

## 1. Access you need

| Access | Needed for | Ask for |
|---|---|---|
| `infinevocloud-HCM-Suite/Shreenidhi-microfin` (write) | all work in this repo | required |
| `infinevocloud-hrms/shreenidhi-microfin-Bend` and `-fend` (read) | reading legacy business rules for specs | only if you write specs (`/design`) |
| Legacy UAT/live DB (read-only) | checking real data shapes | rarely; every `live` query needs human approval |

The legacy code is **not** in this repo. Specs quote it as `be-main/<path>:<line>`; without legacy access you can
still build from an approved spec, but you cannot open those citations.

## 2. Install

| Tool | Version | Check |
|---|---|---|
| Git | any recent | `git --version` |
| JDK | 21 (Temurin, same as CI) | `java -version` |
| Docker Desktop | running; needed for local MySQL **and** backend tests (Testcontainers) | `docker info` |
| Node.js | 24 (same as CI) | `node -v` |
| GitHub CLI | any recent, logged in | `gh auth status` |
| Claude Code | latest (CLI or VS Code extension) | `claude --version` |

Maven is not needed: the backend uses the wrapper (`./mvnw`). On Windows, use Git Bash for the commands below.

## 3. Clone and configure

```bash
git clone https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin.git D:/shreenidhi-microfin
cd D:/shreenidhi-microfin
git switch develop
cp .env.example .env            # then set your own local passwords in .env
```

`.env` is gitignored and holds only **local** values (`MYSQL_ROOT_PASSWORD`, `DB_USER`, `DB_PASSWORD`,
`FLYWAY_USER`, `FLYWAY_PASSWORD`, optional `DB_HOST`/`DB_PORT`). Never put UAT or production credentials in it, and
never commit it.

The database uses two users (`infra/mysql-init/01-schemas.sql` and `02-users.sh`, run on an empty volume):
- `sn_migrate` (`FLYWAY_USER` / `FLYWAY_PASSWORD`): schema/DDL owner used by Flyway; **required at startup** (without
  `FLYWAY_USER` / `FLYWAY_PASSWORD` the backend refuses to start — there is no fallback to `DB_USER`).
- `sn_app` (`DB_USER` / `DB_PASSWORD`): least-privilege runtime user used by the app; has `SELECT` on `flyway_schema_history`,
  append-only `SELECT, INSERT` on `sn_core.audit_log` and both schemas' `loan_charge`, `loan_receipt`, `loan_allocation`,
  and `SELECT, INSERT, UPDATE, DELETE` on allowlisted mutable tables (applied after migrations via
  `AppGrantsFlywayCallback`). If upgrading an older local `sn-mysql-data` volume created before `T-07`, recreate the
  volume (`docker compose -f infra/docker-compose.yml down -v`) so `02-users.sh` initializes `sn_migrate` and `sn_app`.
  The grants target `'<DB_USER>'@'<host>'`; the host defaults to `%` and can be changed with the property
  `app.db.grantee-host` (env `APP_DB_GRANTEE_HOST`) when the runtime user was created for a specific host.
  If `DB_USER` equals `FLYWAY_USER` the backend refuses to start (the money tables would not be immutable);
  `app.db.allow-same-user=true` (env `APP_DB_ALLOW_SAME_USER`) overrides that for a throwaway local database only.

## 4. Start the database and backend

```bash
docker compose -f infra/docker-compose.yml --env-file .env up -d   # MySQL 8.4: sn_core, sn_business, sn_group
cd backend
./mvnw -q -DskipTests compile
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev              # port 8080
```

Check: `http://localhost:8080/actuator/health` returns `UP`. Flyway creates and migrates all three schemas on start.

**Profiles and migrations in production (T-30).** Locally the app migrates at start, as above. In production
`application-prod.yml` sets `spring.flyway.enabled: false`: only the Container Apps job `caj-flyway-prod`
(`SPRING_PROFILES_ACTIVE=prod,migrate`, `application-migrate.yml`) applies migrations, as `sn_migrate`, before a new
revision is released. Never start that job until the release pipeline does it. Related env vars (all optional locally):
`APP_MIN_VERSION_CODE` (0 disables the Android minimum-version check), `APP_DOWNLOAD_URL` (required in `prod`, https),
`APP_GRANTS_USER` (migrate profile only; the serving user the post-migrate grants target, default `sn_app`).

**Migrations must keep the previous release working** (expand now, contract later — T-30 rule 16): a script may add
tables, nullable columns, defaults, indexes and data; it may not drop or rename anything the previous version reads, or
add `NOT NULL` without a default, until no running code uses it. The reviewer checks this at `/review`.

**Android app build (T-30).** `npm run build:web` builds the website (plus `version.json` and the SWA config);
`npm run build:app` builds `dist-app/` and syncs the Capacitor project in `frontend/android/`. Building the APK needs
the Android SDK and JDK: `cd frontend/android && ./gradlew assembleRelease -PsnVersionCode=1001 -PsnVersionName=1.0-dev`
(the build fails without both properties; the pipeline signs the APK — no keystores on developer machines or in the repo).

Run the tests once to confirm Docker and Testcontainers work:

```bash
./mvnw -q verify               # unit + ArchUnit + Testcontainers MySQL
```

Stop the DB with `docker compose -f infra/docker-compose.yml down` (data stays in the `sn-mysql-data` volume).

### Local migration rehearsal (T-45 Part A)

Migration scripts live in `tools/migration/` and never connect as `sn_app`. They require `FLYWAY_USER` and
`FLYWAY_PASSWORD` (the migration DB owner, e.g. `sn_migrate`) plus `MYSQL_ROOT_PASSWORD` for creating/recreating
the local `sn_legacy` staging schema (unless `FLYWAY_USER` already has `ALL PRIVILEGES ON sn_legacy.*`).
No dump files, exports, or customer/staff data may be committed or pasted into logs/PRs.

```bash
cd tools/migration
npm ci
node migrate.js --step 01-restore --mode full --dump /path/to/local-dump.sql
node migrate.js --step 02-preflight --mode full
node migrate.js --step 03-masters --mode full
node migrate.js --step 03b-group-masters --mode full   # T-14: GL-STD settings, centres, agents, members, nominees, memberships, size requests
node migrate.js --step 04-loans-replay --mode full
node migrate.js --step 04b-group-loans-replay --mode full
node migrate.js --step 05-compare --mode full
node migrate.js --step 06-files --mode full          # T-29 Part B: HTTPS legacy files -> FileStore (use --mode trial for 50/type + HEAD check)
npm test    # M1-M7, N1-N6, T-29 file tests; database tests are SKIPPED unless FLYWAY_USER/FLYWAY_PASSWORD are set (CI fails if they are)
```

`--loan-type business|group|all` (default `all`) selects which steps `--step all` runs: `group` skips `03-masters` /
`03-trial-masters` and `04-loans-replay`; `business` skips `03b-group-masters` and `04b-group-loans-replay`.
The Spring Boot `migration` profile selects which Java runner executes via `app.migration.scope` /
`APP_MIGRATION_SCOPE` (`business` default for `04-loans-replay`, `group` for `04b-group-loans-replay`, and `files` from T-29).

`06-files` (T-29 Part B) runs after `04-loans-replay` / `04b-group-loans-replay` and before `05-compare` in
`--step all`, for the chosen `--loan-type`: it
starts the backend once under the `migration` profile (`app.migration.scope=files`, packaged jar if
`backend/target` has one, else `mvnw spring-boot:run`), downloads every legacy file over plain HTTPS and stores it
through the `FileStore` into the T-33 / T-34 / T-54 file tables with `migrated_from`. `--mode trial` copies
`--file-sample-limit` files per loan type (default 50) and HEAD-checks the remaining links; `--mode full` copies
all. Files of a local rehearsal go to `tools/migration/work/files` (git-ignored) unless `FILE_STORE_DIR` is set, and
`01-restore` clears that folder with the database. The Java side reads `app.migration.files.*` (`mode`, `loan-type`,
`sample-limit`, `threads` 4, `max-retries` 2, `connect-timeout-seconds`, `request-timeout-seconds`,
`max-run-minutes`); legacy links and file names never appear in logs, `migration_run` or `migration_diff` (only
coded keys such as `LF-812`, `SVF-3`, `DF-9`, `M-14`, `N-2`, `LD-7`). `05-compare` then reconciles counts per
legacy table and type (`FILE_COUNT`, `FILE_TYPE_COUNT`), skipped files by reason and total bytes.

Non-local `DB_HOST` values are refused unless `--target prod --mode full --confirm-backup <backup-id>` is passed
(go-live `T-31a` only). `01-restore` is local only and needs `MYSQL_ROOT_PASSWORD` (and `MYSQL_ROOT_USER` if not
`root`) when the migration user may not create `sn_legacy`. `02-preflight` stops unless the database is at the latest
Flyway file of the checkout; `--loan-type group` automatically stops if any T-54 group table is missing, and
`--require-part-b` enforces the same check for `business` / `all`.

## 4a. Frontend _(T-00)_

```bash
cd frontend
npm ci
npx playwright install chromium   # once, for the browser tests
npm run dev                       # http://localhost:5173, API defaults to http://localhost:8080/api
npm run lint && npm run test      # ESLint + Vitest (formatter, session, API client, menu)
npm run test:e2e                  # Playwright, API mocked with page.route
```

`npm run build` needs `VITE_API_BASE_URL` (the build refuses to run without it); `run-tests.js` and CI set
`http://localhost:8080/api`. Login works end to end only once T-01 adds `/api/auth/*`; until then the Playwright tests
mock it.

Backend settings added in T-00 (all optional locally, listed in `.env.example`): `FILE_STORE_KIND` (`local` default,
or `blob` in production — when `blob`, set `FILE_STORE_BLOB_ENDPOINT` and `FILE_STORE_BLOB_CONTAINER`, default
`loan-docs`), `FILE_STORE_DIR` (default `./data/files`, gitignored), `FILE_STORE_SIGNING_KEY` (required, ≥ 32 chars,
outside `dev`/`test`), `MAIL_PROVIDER` (`log`; `smtp` outside `dev`/`test`), `MAIL_FROM_ADDRESS`, `MAIL_FROM_NAME`,
`MAIL_HOST`, `MAIL_PORT` (`587`), `MAIL_USERNAME`, `MAIL_PASSWORD`, `SMS_PROVIDER` and `WHATSAPP_PROVIDER` (`log`; the only
provider until a gateway adapter exists, startup fails on any other value _(T-48)_), `REPORT_DB_HOST` (required in `prod` unless
`migrate`), `REPORT_DB_USER` (`sn_report`), `REPORT_DB_PASSWORD`, `JOB_STALE_AFTER` (`PT6H`), `APP_PUBLIC_BASE_URL` (default
`http://localhost:5173`; the frontend origin used to build the password-reset link in T-40 emails). File preview and upload settings
(`T-25`, optional; the defaults shown apply unless you set them in your `.env`): `FILE_VIEW_TTL` (`PT5M`), `FILE_MAX_IMAGE_INPUT_BYTES` (`15728640`, 15 MB),
`FILE_MAX_IMAGE_STORED_BYTES` (`1048576`, 1 MB), `FILE_MAX_PDF_BYTES` (`10485760`, 10 MB), `FILE_MAX_CONCURRENT_IMAGE_COMPRESSIONS` (`2`, images decoded at once). Backend tests run with
`-Duser.timezone=Asia/Kolkata` (surefire), the same zone the app sets at start-up.

Authentication settings added in T-01 (listed in `.env.example`):
- `APP_JWT_SECRET` (**required** at startup): base64-encoded HS256 signing key, at least 32 decoded bytes (`openssl rand -base64 48`).
- `APP_ACCESS_TOKEN_MINUTES` (default `15`, allowed `5`–`60`): access token lifetime in minutes.
- Session & refresh settings (`T-04`, defaults in `application.yml`): `app.auth.refresh.reuse-grace-seconds` (`10`), `app.auth.session-check-seconds` (`30`), `app.auth.refresh.purge-after-days` (`30`); idle/cap limits (`session.idle_minutes_office`, `session.idle_minutes_app`, `session.max_hours`, `session.max_active`) are configured in `sn_core.app_setting` via Loan Settings. Frontend `VITE_CLIENT_KIND` defaults to `WEB` (`APP` in the mobile build).
- First-admin bootstrap (when no active `system_role = 1` admin exists yet): `APP_BOOTSTRAP_ADMIN_USERNAME`, `APP_BOOTSTRAP_ADMIN_PASSWORD` (10–64 chars, letter + digit, not containing username or equal to email), optional `APP_BOOTSTRAP_ADMIN_EMAIL` and `APP_BOOTSTRAP_ADMIN_NAME` (default `Administrator`). Once the first admin logs in and changes the password, remove `APP_BOOTSTRAP_ADMIN_*` from `.env`. If the bootstrap admin is later deactivated and no other active admin remains, bootstrap again using a new `APP_BOOTSTRAP_ADMIN_USERNAME` (existing usernames are never overwritten).

## 5. Legacy reference folders (only if you have legacy access)

Clone the two legacy repos once, then create the pinned read-only worktrees exactly as
[legacy-reference.md](legacy-reference.md#recreate-the-folders-needs-access-to-infinevocloud-hrms) shows. Then:

```bash
cp .claude/settings.local.example.json .claude/settings.local.json
```

If your folders are not at `D:/shreenidhi-legacy-ref/...` and `D:/Shreenidhi-Finance/docs`, edit the paths in
`settings.local.json` (it is gitignored). Never edit the legacy folders; a hook blocks it.

The legacy code contains secrets in properties files and source. Do not copy any of it, or any real customer
data, into this repo, tests, commits, PRs or chat.

## 6. Claude Code

Start Claude Code **in the repo root** so the project settings, hooks and skills load:

- `.claude/settings.json`: allowed/denied commands (no force push, no reading `.env`). Merging and pushing to
  `main`/`develop` are blocked by the hook unless the repo owner has confirmed in the session.
- Hooks: block edits to legacy folders, `.env` files and migrations already on `develop`; warn on rule breaks.
- Skills: `/deliver T-xx` is the one you use (it runs `/build`, `/test`, `/fix`, `/ship` in turn). `/design` and
  `/review` are the owner's; `/docs-sync` runs after a merge.

### Using another AI tool (Antigravity, Cursor, Copilot, Codex, …)

Allowed, but the `.claude/` setup does **not** carry over: other tools do not read `CLAUDE.md`, run these hooks,
honour `settings.json` deny rules, or have the `/design` … `/ship` skills. So with another tool:

- Make sure it reads [AGENTS.md](../AGENTS.md) (many tools do automatically; otherwise point its rules file at
  it). AGENTS.md sends it to [CLAUDE.md](../CLAUDE.md) and lists what the hooks would have enforced.
- You are the guard the hooks would have been: no edits to legacy folders, `.env` or merged migrations; no push
  to `main`/`develop`; no merging.
- Follow the same ticket flow by hand: approved spec first, tests in the repo, PR to `develop` using the PR
  template.
- What still protects everyone, whatever tool you use: CI (`verify` incl. ArchUnit, lint/build, gitleaks),
  branch protection, and human review of every PR.

## 7. How a ticket flows

```
owner: /design T-xx  →  spec approved  →  ticket assigned to you
you:   /deliver T-xx →  branch, code, tests, fixes, PR to develop, CI  →  paste the "ready for review" message to the owner
owner: /review <PR#> →  small issues fixed in the session · large issues come back to you as a PR comment
owner confirms, merge to develop and main  →  /docs-sync T-xx
```

- Read and understand the approved spec first. A ticket can be application code, a Flyway migration only, Azure
  Bicep, or migration scripts; the spec says which, and `/deliver` builds and tests it accordingly.
- You type one thing: `/deliver T-xx`. It creates `feature/T-xx-<slug>` from `develop`, builds in small commits,
  runs the tests, fixes failures (max 3 loops), opens the PR and ends with a short report. Paste that report to the
  owner. If it stops early (spec not approved, design change needed, tests still red), tell the owner that instead.
- If the owner sends an issue list back, fix the items on the same branch (`/fix T-xx` or by hand), run `/test`,
  push, and report again.
- Developers never merge. Only the owner merges, after review.
- Pick tickets in the order in [order-of-work.md](order-of-work.md); status lives in [tracker.md](tracker.md).
- PR checks (must pass): backend `./mvnw verify`, frontend lint + build, no edits to migrations already on
  `develop`, gitleaks secret scan.

## 8. Rules you will hit on day one

- Money is `BigDecimal` (scale 2, HALF_UP), DB `DECIMAL(15,2)`. Interest uses 360 days.
- Every endpoint has `@PreAuthorize("hasAuthority('ACTION_CODE')")`; the acting user comes from `CurrentUser`.
- Adding a permission (T-03): add a `@PermissionDef` constant to your module's `*Permissions` class, insert the same
  row in your Flyway file, grant it to `ADMIN` in that file (pattern in the T-03 spec §5), and use the constant in
  `@PreAuthorize`. `PermissionCatalogueConsistencyTest` and `EndpointSecurityTest` fail the build if any piece is missing.
- Adding a screen _(T-06)_: seed its `SCREEN`/`MENU` permission row, insert a `sn_core.menu_item` row in Flyway (`MenuSeedIntegrationTest` enforces key/path/group invariants), and register the route in `frontend/src/app/appRoutes.ts` (`APP_ROUTES`) + `routes.tsx` (`APP_ROUTE_ELEMENTS`).
- DB changes only through a new Flyway file `V<n>__T-xx_<desc>.sql`; never edit one already on `develop`.
- All balance changes go through the ledger posting service.
- `business` and `group` packages never import each other (ArchUnit test fails the build).
- Test data is synthetic. Out-of-scope problems go to `docs/KNOWN_GAPS.md`.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `set in .env` error from compose | run compose with `--env-file .env` from the repo root, and fill `.env` |
| Backend can't connect to MySQL | `docker ps` shows `sn-mysql` healthy? Port 3306 free, or set `DB_PORT` in `.env` |
| `verify` fails with Testcontainers / Docker errors | Docker Desktop must be running |
| `./mvnw: Permission denied` | `chmod +x backend/mvnw` (Git Bash) |
| Claude can't read legacy files | `.claude/settings.local.json` missing or paths wrong; restart Claude Code after fixing |

## Repo layout and everyday commands

| Folder | Stack |
|---|---|
| `backend/` | Spring Boot 3.5, Java 21, Maven wrapper, Flyway, MySQL 8.4, JPA. Package `com.shreenidhi.microfin` |
| `frontend/` | React 19, Vite, MUI, Redux Toolkit, React Router, axios. Playwright tests in `frontend/e2e/` |
| `docs/` | `architecture.md`, `order-of-work.md`, `decisions.md`, `legacy-reference.md`, `features/T-xx-*/spec.md` |
| `infra/` | `docker-compose.yml` (local MySQL), schema init |
| `.claude/` | skills (design/deliver/review + build/test/fix/ship/docs-sync), agents (reviewer, test-runner), hooks (guards), scripts |
| `.github/` | `workflows/pr-checks.yml` (a `changes` job skips the heavy jobs when only `docs/**` or `*.md` changed; backend verify, frontend lint/Vitest/build/Playwright, frozen migrations, gitleaks; known non-secrets in `.gitleaksignore`), PR template |

Backend packages (one app, split by area; an ArchUnit test enforces the boundaries):
`core/` (login, users, roles, actions, branches, settings, audit) · `ledger/` (5 money tables + posting service,
shared by both loan types) · `business/` · `group/` · `reports/` · `common/`.
`business` and `group` must never import each other; both may use `core`, `ledger`, `common`.

Database: one MySQL server, three schemas. `sn_core` (identity, RBAC, branches, settings, audit/job logs) ·
`sn_business` · `sn_group`. Each loan schema has the same five money tables: `loan_account`, `loan_installment`,
`loan_charge`, `loan_receipt`, `loan_allocation`. Entities set `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")`: **`catalog`, never `schema`**; Hibernate's MySQL dialect ignores `schema` and the entity would quietly use the connection's default database. Flyway manages all three
schemas (history table in `sn_core`).

| What | Command (from repo root) |
|---|---|
| Local DB up / down | `docker compose -f infra/docker-compose.yml up -d` · `... down` |
| BE compile | `cd backend && ./mvnw -q -DskipTests compile` |
| BE tests (unit + ArchUnit + Testcontainers) | `cd backend && ./mvnw -q verify` |
| BE run (dev) | `cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` (port 8080) |
| FE install / dev / build / lint | `cd frontend && npm ci` · `npm run dev` · `npm run build` · `npm run lint` |
| FE unit tests | `cd frontend && npm run test` (Vitest) |
| FE browser tests | `cd frontend && npm run test:e2e` |
| All tests, filtered | `node .claude/scripts/run-tests.js [--be] [--fe] [--e2e]` |
| Legacy DB, read-only | from `D:\Shreenidhi-Finance`: `node .claude/scripts/db-ro.js <uat\|live> "<SELECT…>"` |
