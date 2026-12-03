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
1. No code before an approved spec in `docs/features/T-xx-<slug>/spec.md` (template: `docs/_TEMPLATE.md`).
2. Build in layer order: migration → entity → repository → service → controller → tests → frontend → Playwright.
3. Run `cd backend && ./mvnw -q verify` (needs Docker) and, when the frontend exists, `npm run lint`,
   `npm run build`, `npx playwright test`. All must pass before a PR.
4. Fill in `.github/pull_request_template.md`. A human reviews and merges.

Setup for people: [docs/developer-setup.md](docs/developer-setup.md).
