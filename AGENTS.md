# Instructions for AI coding agents

This file is for AI tools other than Claude Code (Antigravity, Cursor, Copilot, Codex, Gemini, …).

**Read [CLAUDE.md](CLAUDE.md) and follow it.** It holds the project rules for every agent and is the single
source; this file adds only what other tools need because they do not run the `.claude/` hooks, permissions or
skills.

## What the Claude Code hooks enforce, that you must enforce yourself
- Never edit anything outside this repo, in particular the legacy folders (`D:\shreenidhi-legacy-ref\*`,
  `D:\Shreenidhi-Finance\*`). They are read-only reference.
- Never read or edit `.env` or `.env.*` (except `.env.example`). Never put secrets in code, logs, tests, docs,
  commits or PRs.
- Never edit a Flyway migration that already exists on `develop`; add a new `V<n>__T-xx_<desc>.sql` (CI fails
  the PR otherwise).
- Never push to `main` or `develop`, force-push, `git reset --hard`, or merge a PR. Work on
  `feature/T-xx-<slug>` and open the PR to `develop`. Only the repo owner merges (directly, or through Claude
  Code after confirming in that session).
- Never copy real customer data (names, phones, Aadhaar/PAN, bank details, addresses) anywhere.

## Workflow without the skills
Do by hand what `/deliver` does, i.e. `/build`, `/test`, `/fix`, `/ship` in turn (see `.claude/skills/*/SKILL.md` for the steps):
1. No code before an approved spec in `docs/features/T-xx-<slug>/spec.md` (template: `docs/_TEMPLATE.md`). Check spec §2 rules vs §5 DDL vs §11 test assertions for mismatches before coding.
2. **Stop before shipping if the design must change**: never improvise unapproved workarounds (e.g. changing DB grant mechanism, adding `WITH GRANT OPTION`, or altering lock order) to force tests green — report the blocker and wait for the owner's spec decision.
3. Build in layer order: migration → entity (`@Table(catalog = ...)`) → repository → service → controller → tests → frontend → Playwright.
   - Never hardcode password literals in `.sql` or tests (`CLAUDE.md` rule 8); add only empty variable names to `.env.example` and document new required env vars / DB users in `docs/developer-setup.md` (with no silent fallbacks).
   - Keep grants fail-closed (explicit allowlists, config-driven grantee, exclude `flyway_schema_history`, log/fail on missing users) and PII JSON redactors recursive over arrays as well as objects.
   - Write standalone tests (full reverse-FK cleanup in `@BeforeEach`, real DB role split in Testcontainers, positive + negative assertions, loop all restricted tables, check seed codes and order).
4. Run `node .claude/scripts/check-harness.js`, `cd backend && ./mvnw -q verify` (needs Docker) and, when the frontend exists, `npm run lint`, `npm run build`, `npx playwright test`. All must pass before a PR.
5. Fill in `.github/pull_request_template.md`. A human reviews and merges.

Setup for people: [docs/developer-setup.md](docs/developer-setup.md).
