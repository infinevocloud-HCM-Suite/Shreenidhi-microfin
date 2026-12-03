# Shreenidhi Microfinance — new platform (greenfield)

One repo, built straight to the target design. The legacy app is **reference only**:

| What | Where | Use |
|---|---|---|
| This repo | `D:\shreenidhi-microfin` → `infinevocloud-HCM-Suite/Shreenidhi-microfin` (private) | all new work |
| Legacy, business rules | `D:\shreenidhi-legacy-ref\be-main`, `fe-main` (legacy `main`, pinned) | business-loan rules as in production |
| Legacy, group rules | `D:\shreenidhi-legacy-ref\be-gl`, `fe-gl` (GL branch, pinned) | group-loan rules (R-16..R-21, **untested**) |
| Legacy docs | `D:\Shreenidhi-Finance\docs` (base/, features/R-xx, KNOWN_GAPS) | background; code beats docs |

Pinned commits and how to recreate the folders: `docs/legacy-reference.md`. Cite rules as `be-main/<path>:<line>`.
The folders are read-only worktrees; never edit them or the original clones in `D:\Shreenidhi-Finance`.

Branches: `main` (production) ← `develop` (integration) ← `feature/T-xx-<slug>` (all work). PRs target `develop`.
Merging a PR, and moving `develop` to `main`, happens **only after the owner confirms in the session** (decided
2026-12-03). Ask first, every time; then run the command prefixed with `OWNER_OK=1` (the guard hook blocks it
otherwise). Never force-push, never commit on `main`/`develop`. Commit as `InvoiceLLM` (repo-local git config).
`gh` account: `gh auth switch -u InvoiceLLM` before push.

## Layout
| Folder | Stack |
|---|---|
| `backend/` | Spring Boot 3.5, Java 21, Maven wrapper, Flyway, MySQL 8.4, JPA. Package `com.shreenidhi.microfin` |
| `frontend/` | React 19, Vite, MUI, Redux Toolkit, React Router, axios. Playwright tests in `frontend/e2e/` |
| `docs/` | `architecture.md`, `order-of-work.md`, `decisions.md`, `legacy-reference.md`, `features/T-xx-*/spec.md` |
| `infra/` | `docker-compose.yml` (local MySQL), schema init |
| `.claude/` | skills (design/deliver/review + build/test/fix/ship/docs-sync), agents (reviewer, test-runner), hooks (guards), scripts |
| `.github/` | `workflows/pr-checks.yml` (backend verify, frontend lint/build, gitleaks), PR template |

First-time setup: copy `.claude/settings.local.example.json` → `.claude/settings.local.json` (legacy read access)
and `.env.example` → `.env`. Start Claude Code in this folder so the hooks and skills load.

Backend packages (one app, split by area; ArchUnit test enforces the boundaries):
`core/` (login, users, roles, actions, branches, settings, audit) · `ledger/` (5 money tables + posting service,
shared by both loan types) · `business/` · `group/` · `reports/` · `common/`.
`business` and `group` must never import each other; both may use `core`, `ledger`, `common`.

## Database: one MySQL server, three schemas
`sn_core` (identity, RBAC, branches, settings, audit/job logs) · `sn_business` · `sn_group`.
Each loan schema has the same five money tables: `loan_account`, `loan_installment`, `loan_charge`,
`loan_receipt`, `loan_allocation`. Entities set `@Table(schema = "...")`. Flyway manages all three schemas
(history table in `sn_core`).

## Commands (from repo root)
| What | Command |
|---|---|
| Local DB up / down | `docker compose -f infra/docker-compose.yml up -d` · `... down` |
| BE compile | `cd backend && ./mvnw -q -DskipTests compile` |
| BE tests (unit + ArchUnit + Testcontainers) | `cd backend && ./mvnw -q verify` |
| BE run (dev) | `cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` (port 8080) |
| FE install / dev / build / lint | `cd frontend && npm ci` · `npm run dev` · `npm run build` · `npm run lint` |
| FE browser tests | `cd frontend && npx playwright test` |
| All tests, filtered | `node .claude/scripts/run-tests.js [--be] [--fe] [--e2e]` |
| Legacy DB, read-only | from `D:\Shreenidhi-Finance`: `node .claude/scripts/db-ro.js <uat\|live> "<SELECT…>"` |

## Rules (non-negotiable)
1. **Legacy is reference.** Before specifying any business behaviour, read how the legacy code does it and cite
   `file:line` in the spec. Copy the rule, not the code. Deliberate differences go in the spec's "Differs from
   legacy" table. Never edit the legacy folders.
2. Money = `BigDecimal` (scale 2, `RoundingMode.HALF_UP`), DB `DECIMAL(15,2)`. Never `double`/`float`.
3. Interest = 360-day basis (30 days/month). No `365` in interest/EMI math.
4. Acting user comes from the security context (`CurrentUser`), never from request body/params.
5. Every endpoint is guarded by an **action** (`@PreAuthorize("hasAuthority('ACTION_CODE')")`); no role names in
   code. Actions and role→action seeds come from Flyway.
6. DB changes only via new Flyway files `backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql`.
   Never edit a migration that is on `develop`. `ddl-auto` stays `validate`.
7. Every money change goes through the ledger posting service (one write path). No other code updates balances.
8. No secrets in code, logs, docs, tests or PRs. Config comes from env vars / `.env` (gitignored). Don't read `.env*`.
9. Only change what the spec requires. Unrelated problems → `docs/KNOWN_GAPS.md`.
10. All tests live in the repo: JUnit + Testcontainers in `backend/src/test`, Playwright in `frontend/e2e`.
    Every FE change gets a Playwright test. Test data is synthetic: never copy real customer data (names, phones,
    Aadhaar/PAN, bank details, addresses) into code, tests, docs, commits, PRs or memory.
11. Legacy remote DB (UAT/live) is read-only, only via the old harness's `db-ro.js`; every `live` query needs
    human approval; prefer schema queries and counts.

## Workflow (skills in `.claude/skills/`)
`/design T-xx` → `docs/features/T-xx-<slug>/spec.md` → **owner approves** → developer runs `/deliver T-xx`
(= `/build` → `/test` → `/fix` max 3 loops → `/ship`: reviewer agent, push, PR to `develop`, CI) → developer
tells the owner → owner runs `/review <PR#>` (SMALL issues fixed in the session, LARGE sent back as an issue
list) → owner confirms, merge to `develop` and `main` → `/docs-sync T-xx`.
Ticket ids T-01..T-31 come from the System Review page; new ones continue from T-32. Order: `docs/order-of-work.md`.
