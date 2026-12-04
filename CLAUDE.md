# Shreenidhi Microfinance — new platform (greenfield)

Repo `D:\shreenidhi-microfin` (`infinevocloud-HCM-Suite/Shreenidhi-microfin`). Legacy app is **reference only**,
read-only worktrees: `D:\shreenidhi-legacy-ref\be-main`, `fe-main` (business-loan rules, production) and `be-gl`,
`fe-gl` (group-loan rules R-16..R-21, **untested**); legacy docs `D:\Shreenidhi-Finance\docs` (code beats docs).
Pins and setup: `docs/legacy-reference.md`. Cite rules as `be-main/<path>:<line>`. Never edit legacy folders.

Layout, backend packages, schemas and commands: `docs/developer-setup.md`. Design: `docs/architecture.md`.
Backend: Spring Boot 3.5 / Java 21 / Flyway / MySQL 8.4. Frontend: React 19 / Vite / MUI / Redux Toolkit.
Three schemas `sn_core`, `sn_business`, `sn_group`; `business` and `group` packages never import each other.

## Git
`main` (production) ← `develop` (integration) ← `feature/T-xx-<slug>`. PRs target `develop`.
Merge a PR, or move `develop` to `main`, **only after the owner confirms in the session** (decided 2026-12-03):
ask every time, then prefix the command with `OWNER_OK=1` (guard hook). Never force-push, never commit on
`main`/`develop`. Commit as `InvoiceLLM`; `gh auth switch -u InvoiceLLM` before push.

## Rules (non-negotiable)
1. **Legacy is reference.** Read how legacy does it, cite `file:line` in the spec, copy the rule not the code.
   Deliberate differences go in the spec's "Differs from legacy" table.
2. Money = `BigDecimal` (scale 2, `HALF_UP`), DB `DECIMAL(15,2)`. Never `double`/`float`.
3. Interest = 360-day basis (30 days/month). No `365` in interest/EMI math.
4. Acting user comes from the security context (`CurrentUser`), never from request body/params.
5. Every endpoint guarded by an **action** (`@PreAuthorize("hasAuthority('ACTION_CODE')")`); no role names in
   code. Actions and role→action seeds come from Flyway.
6. DB changes only via new Flyway files `db/migration/V<n>__T-xx_<desc>.sql`. Never edit a migration that is on
   `develop`. `ddl-auto` stays `validate`.
7. Every money change goes through the ledger posting service (one write path).
8. No secrets in code, logs, docs, tests or PRs. Config from env vars / `.env` (gitignored). Don't read `.env*`.
9. Only change what the spec requires. Unrelated problems → `docs/KNOWN_GAPS.md`.
10. Tests live in the repo: JUnit + Testcontainers in `backend/src/test`, Playwright in `frontend/e2e`; every FE
    change gets a Playwright test. Test data is synthetic: never copy real customer data anywhere.
11. Legacy remote DB is read-only via `db-ro.js` only; every `live` query needs human approval.

## Workflow (skills in `.claude/skills/`)
`/design T-xx` → spec → **owner runs `/approve T-xx`** (spec to `main`, docs-only PR) → `/deliver T-xx` (build → test → fix ×3 → ship: reviewer agent,
PR to `develop`) → owner runs `/review T-xx` → owner confirms merge → `/docs-sync T-xx`.
Ticket ids T-01..T-31 from the System Review page; new ones from T-32. Order: `docs/order-of-work.md`.
