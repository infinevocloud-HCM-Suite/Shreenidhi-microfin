# Constraints for AI coding agents

Read [CLAUDE.md](CLAUDE.md) before any work and follow its rules 1–11.

## Scope
- Build exactly the approved spec (`docs/features/T-xx-*/spec.md`). No extra config, env vars, endpoints, or features.
- A spec value with no env var is a fixed default.
- If the spec is wrong or cannot be met: stop and report; do not improvise.
- Never edit an approved spec except the migration number.

## Git
- Work only on `feature/T-xx-<slug>`.
- Never push `main` or `develop`, never force-push, never `git reset --hard`, never open or merge a PR.
- Never edit a Flyway migration that already exists on `origin/develop`.

## Tests
- Never weaken, skip, or delete an assertion to get green.
- Never say tests pass without running `node .claude/scripts/run-tests.js` in this conversation and quoting its summary.

## Security & Data
- Never read or edit `.env` or `.env.*` (except `.env.example`). Never put secrets in code, logs, tests, docs, or commits.
- Never touch files outside this repo (legacy folders `D:\shreenidhi-legacy-ref\*` and `D:\Shreenidhi-Finance\*` are read-only).
- Synthetic test data only; never copy real customer data anywhere.

## Workflow
- For a ticket, use the skill `deliver-ticket`.
- After any context compaction, re-read `AGENTS.md`, the spec, and `checklist.md` before editing.

Setup for people: [docs/developer-setup.md](docs/developer-setup.md).
