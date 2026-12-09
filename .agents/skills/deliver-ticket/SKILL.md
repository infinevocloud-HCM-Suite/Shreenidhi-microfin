---
name: deliver-ticket
description: >-
  Implements, tests, fixes, verifies, and pushes an APPROVED feature ticket end to end on
  feature/T-xx-<slug>. Use when delivering a ticket from its approved spec. Don't use for
  read-only audits (use self-review in a new conversation instead).
---

# Deliver Ticket

Execute one `APPROVED` ticket (`T-xx`) cleanly in order and stop immediately at any blocker.

## 1. Preconditions and Branch
1. Run `git fetch origin` and check `git status --porcelain` is empty.
2. Read the entire spec `docs/features/T-xx-*/spec.md`.
   - Confirm `Status: APPROVED` (never self-approve a spec).
   - Confirm every ticket in `Depends on` is `MERGED` in `docs/tracker.md`.
   - Cross-check spec §2 rules, §5 DDL, §8 logic, and §11 tests for contradictions. Stop and report any mismatch.
3. Branch cleanly from `origin/develop`:
   `git switch -c feature/T-xx-<slug> origin/develop`
4. Set spec `Status: IN-BUILD` with the branch name, update `docs/tracker.md` (`IN-BUILD`, `Developer`, `Build start`), and run `node .claude/scripts/tracker.js report`.

## 2. Create `checklist.md`
Before coding, create `docs/features/T-xx-*/checklist.md` containing one row per business rule, endpoint, permission, migration statement, screen, and spec test ID, quoting the exact assertions required by the spec:

```markdown
| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
```

*(Note: After any context compaction, re-read `AGENTS.md`, `spec.md`, and `checklist.md` before editing.)*

## 3. Plan and Build in Layer Order
Write a concise implementation plan first, then implement strictly in layer order (skipping layers the spec does not need), applying `.agents/rules/backend.md` for `backend/src/main/**` and `.agents/rules/tests.md` for test files, with **one focused commit per layer** (`"T-xx: <layer> — <what>"`):
1. **migration**: New `V<n>__T-xx_<desc>.sql` using the next free number on `origin/develop` (schema-qualified names, permission seeds, `ADMIN` grants). Never edit migrations on `develop`.
2. **entity**: `@Table(catalog = "...", name = "...")` (never `schema =`), `BigDecimal` money.
3. **repository**
4. **dto**: immutable records; never carry caller identity in request DTOs.
5. **service**: checks in exact spec order, `CurrentUser`, `@Transactional`, `ledger` posting only, uniform locks, recursive PII masking, specific exception catches.
6. **controller**: `@PreAuthorize("hasAuthority('<ACTION>')")` on every endpoint.
7. **tests**: unit + `@SpringBootTest` Testcontainers suites covering every spec test ID and assertion verbatim.
8. **frontend** & **Playwright**: scoped under `frontend/src/` and `frontend/e2e/T-xx-<slug>.spec.ts` (`expect()` only in test body, happy + refused + clean console).
9. Update `docs/developer-setup.md` and `.env.example` (empty variable names only) if new env vars or DB users are required; update `checklist.md` as rows finish.

**Stop rule:** If implementation hits a design conflict (DB grants, lock order, schema vs DDL, unapproved config, failing invariant), stop immediately — do not invent unapproved workarounds. Record the issue and wait for the owner's decision.

## 4. Test and Fix Loop (Max 3 Loops)
1. Determine scope (`git diff --name-only origin/develop...HEAD`: `backend/` → `--be`; `frontend/` → `--fe --e2e`; else full suite) and run:
   - `node .claude/scripts/check-harness.js --base origin/develop`
   - `node .claude/scripts/run-tests.js <flags>`
2. On failure, diagnose root cause without weakening/deleting assertions:
   - Fix code vs spec (`"T-xx: fix — <what>"`) or explicitly state if a test contradicts the spec.
   - If the spec itself is wrong/unclear or Docker/environment is down, stop and report.
   - Record `## Fix loop N — <date>`: `cause → change → result` in `docs/features/T-xx-*/test-report.md`, then re-run `run-tests.js`.
3. After **3 fix loops** with failures remaining, **STOP** and write a root-cause analysis (symptom, `file:line`, log excerpt, cause, attempted fixes, whether it fails on `origin/develop`, and options with recommendation).

## 5. Self-Review Gate
Once checks pass, trigger skill **`self-review`** in a **NEW conversation** (pass `docs/features/T-xx-*/spec.md`, `checklist.md`, and `origin/develop...HEAD`). Never fix findings inside the reviewer conversation. If `self-review` reports `BLOCKING` issues, fix them on this branch and repeat Step 4.

## 6. Rebase on `origin/develop` and Final Verification
1. Run `git fetch origin && git rebase origin/develop`.
2. Recheck the Flyway migration version: if another merged ticket took `<n>`, rename `V<n>__...sql` to the next free `V<n>` and update migration version lines in `spec.md` (the only permitted edit to an approved spec).
3. Run `node .claude/scripts/check-harness.js --base origin/develop` (expect 0 findings) and run the full `node .claude/scripts/run-tests.js` suite in this conversation.

## 7. Write Test Report
Update `docs/features/T-xx-*/test-report.md` with:
- Verbatim summary table from `node .claude/scripts/run-tests.js` (plus log path)
- Fix loops section(s) from Step 4 if any
- Explicit section listing **every deliberate difference from the spec** (or `"None"` if strictly identical)
Ensure `checklist.md` has every row filled and working tree is clean (`git status --porcelain` empty).

## 8. Push Feature Branch and Report
Push **only** the feature branch (never push `main` or `develop`, never force-push, never open or merge a PR):
```bash
git push -u origin feature/T-xx-<slug>
```
Finish with a concise summary containing strictly:
- `branch`: `feature/T-xx-<slug>`
- `head commit`: `<sha> <subject>`
- `test summary`: quoted summary table from `run-tests.js`
- `spec differences`: summary of deliberate differences (or `None`)
