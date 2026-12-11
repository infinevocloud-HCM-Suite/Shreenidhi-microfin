# Instructions for AI coding agents

Read [CLAUDE.md](CLAUDE.md) before any work and follow its rules 1–11.

## Constraints
- **Scope:** Build strictly the approved spec (`docs/features/T-xx-<slug>/spec.md`, `Status: APPROVED`). Add no extra config, env vars, endpoints, or features. A spec value with no env var is a fixed default. If the spec is wrong or cannot be met: stop and report, do not improvise. Never edit an approved spec except the Flyway migration number.
- **Git:** Work only on `feature/T-xx-<slug>` branched from `origin/develop`. Never push `main` or `develop`, never force-push, never run `git reset --hard`, never open or merge a PR, and never edit a Flyway migration already on `develop`.
- **Tests:** Never weaken, skip, or delete an assertion to get green. Never say tests pass without running `node .claude/scripts/run-tests.js` in this conversation and quoting its summary.
- **Secrets & Boundaries:** Never read or edit `.env` or `.env.*` (except `.env.example`). Never touch files outside this repo (`D:\shreenidhi-legacy-ref\*` and `D:\Shreenidhi-Finance\*` are read-only reference). Never copy secrets or real customer data anywhere; use synthetic test data only.
- **Workflow & Compaction Recovery:** For a ticket, use the skill `deliver-ticket`. After any context compaction, re-read `AGENTS.md`, the spec and `checklist.md` before editing.

Setup for people: [docs/developer-setup.md](docs/developer-setup.md).
