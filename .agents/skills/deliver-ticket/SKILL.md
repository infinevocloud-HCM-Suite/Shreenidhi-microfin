---
name: deliver-ticket
description: >-
  Implements, tests, fixes, verifies, and pushes an APPROVED feature ticket end to end on
  feature/T-xx-<slug>. Use when delivering a ticket from its approved spec. Don't use for
  read-only audits (use self-review in a new conversation instead).
---

# Deliver Ticket

Execute one `APPROVED` ticket (`T-xx`) cleanly in order and stop immediately at any blocker.

## 1. Fetch, Check Spec, and Branch
1. Run `git fetch origin` and confirm `git status --porcelain` is clean.
2. Read the full spec `docs/features/T-xx-*/spec.md`:
   - Confirm `Status: APPROVED` (never self-approve a spec).
   - Confirm every dependency in `Depends on` is `MERGED` in `docs/tracker.md`.
   - Cross-check spec §2 rules, §5 DDL, §8 logic, and §11 tests for contradictions; stop and report any mismatch.
3. Branch cleanly from `origin/develop`:
   ```bash
   git switch -c feature/T-xx-<slug> origin/develop
   ```
4. Update spec status to `IN-BUILD` with the branch name and update `docs/tracker.md`.

## 2. Write `checklist.md`
Before coding, create `docs/features/T-xx-*/checklist.md` with one row per business rule, endpoint, permission, migration statement, screen, and spec test ID, quoting the exact assertions required by the spec:

```markdown
| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
```

After any context compaction, re-read `AGENTS.md`, `spec.md`, and `checklist.md` before editing.

## 3. Plan and Build in Layer Order
Write a concise implementation plan first, then build strictly in layer order (skipping layers not required by the spec), following `.agents/rules/backend.md` for `backend/src/main/**` and `.agents/rules/tests.md` for test files, with **one commit per layer** formatted `"T-xx: <layer> — <what>"`:
1. `migration`: new `backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql` using the next free version on `origin/develop` (schema-qualified names, permission seeds, `ADMIN` grants). Never edit a migration already on `develop`.
2. `entity`: `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")` (never `schema =`), `BigDecimal` money.
3. `repository`
4. `dto`: immutable records; never carry acting user/agent IDs in request DTOs.
5. `service`: spec check order verbatim, caller from `CurrentUser`, `360`-day interest, `@Transactional`, uniform lock order, `ledger` posting only, recursive PII masking, specific exception catches.
6. `controller`: `@PreAuthorize("hasAuthority('<ACTION>')")` on every endpoint.
7. `tests`: standalone unit + Testcontainers suites (`sn_migrate` vs `sn_app`, full reverse-FK `@BeforeEach` cleanup) asserting every spec test ID row word for word.
8. `frontend` & `Playwright`: under `frontend/src/` and `frontend/e2e/T-xx-<slug>.spec.ts` (`expect()` only in test body, happy + refused paths, zero console errors/5xx).
9. Update `docs/developer-setup.md` / `.env.example` (empty variable names only) only if specced; keep `checklist.md` updated as rows finish.

**Stop rule:** If implementation hits a design conflict (DB grants, lock order, DDL/spec mismatch, unapproved env var), stop immediately and report instead of inventing workarounds.

## 4. Test and Fix Loop (Max 3 Loops)
1. Determine changed-area scope (`git diff --name-only origin/develop...HEAD`: `backend/` → `--be`; `frontend/` → `--fe --e2e`; else full suite) and run:
   - `node .claude/scripts/check-harness.js --base origin/develop`
   - `node .claude/scripts/run-tests.js <flags>`
2. On failure, diagnose root cause without weakening, skipping, or deleting any assertion:
   - Commit fixes as `"T-xx: fix — <what>"`, record `## Fix loop N — <date>`: `cause → change → result` in `docs/features/T-xx-*/test-report.md`, and re-run `run-tests.js`.
   - Stop immediately if the spec is ambiguous/wrong or Docker/environment is down.
3. After **3 fix loops** with failures still remaining, **STOP** and write a root-cause note (symptom, `file:line`, log excerpt, cause, attempted fixes, `origin/develop` baseline status, and options).

## 5. Self-Review Gate
Once checks pass, run skill `self-review` in a **NEW conversation** (passing `docs/features/T-xx-*/spec.md`, `checklist.md`, and `origin/develop...HEAD`). Do not fix findings inside the `self-review` conversation. If `BLOCKING` findings are returned, fix them on this branch and repeat Step 4.

## 6. Rebase and Final Verification
1. Run `git fetch origin && git rebase origin/develop`.
2. Recheck the Flyway migration version on `origin/develop`: if `<n>` was taken by another merged ticket, rename `V<n>__...sql` to the next free `V<n>` and update the migration version lines in `spec.md` (the only allowed edit to an approved spec).
3. Run `node .claude/scripts/check-harness.js --base origin/develop` (0 findings) and run the full `node .claude/scripts/run-tests.js` suite in this conversation.

## 7. Write `test-report.md`
Update `docs/features/T-xx-*/test-report.md` with:
- The verbatim summary table from `node .claude/scripts/run-tests.js` (and log path)
- Any fix loop entries from Step 4
- An explicit **Deliberate differences from spec** section listing every difference (or `None`)
Confirm every `checklist.md` row is complete and `git status --porcelain` is empty.

## 8. Push Feature Branch and Report
Push **only** the feature branch (never push `main` or `develop`, never force-push, never open or merge a PR):
```bash
git push -u origin feature/T-xx-<slug>
```
Finish with a concise summary containing:
- `branch`: `feature/T-xx-<slug>`
- `head commit`: `<sha> <subject>`
- `test summary`: quoted summary table from `run-tests.js`
- `spec differences`: every deliberate difference (or `None`)
