---
name: deliver-ticket
description: >-
  End-to-end developer workflow to implement, test, self-review, rebase, and
  push an APPROVED ticket spec on a feature/T-xx-<slug> branch. Use when
  assigned a ticket T-xx to deliver.
---

# Deliver Ticket (`T-xx`)

Follow every step in order. Do not skip steps, do not open a PR, and do not push `main` or `develop`.

## 1. Preconditions & Branch
1. Ensure working tree is clean (`git status --porcelain` is empty).
2. Run `git fetch origin`.
3. Confirm `docs/features/T-xx-*/spec.md` has `Status: APPROVED` and all tickets in `Depends on` are `MERGED` in `docs/tracker.md`. If not, **stop and report**.
4. Check internal consistency across spec §2 rules, §5 DDL, §8 logic, and §11 test counts/assertions. If anything contradicts or cannot be met, **stop and report** before coding.
5. Create the feature branch from `origin/develop`:
   ```bash
   git switch -c feature/T-xx-<slug> origin/develop
   ```
6. Update spec `Status: IN-BUILD` with the branch name, and set `docs/tracker.md` status to `IN-BUILD`.

## 2. Spec Checklist
Create `docs/features/T-xx-*/checklist.md` with one row per rule, endpoint, permission, migration statement, screen, and test ID, including the exact assertions listed in the spec:

```markdown
| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
```

## 3. Plan & Build in Layer Order
Plan the implementation, then build in strict layer order with **one small commit per layer** (`T-xx: <layer> — <what>`). Skip layers the spec does not need:
1. **Migration** (`backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql`): check `origin/develop` for the next free `<n>`; schema-qualified names; action seeds; never edit an existing migration on `origin/develop`.
2. **Entity** (`<module>/domain/`): `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")` (never `schema =`), `BigDecimal` (scale 2, `HALF_UP`) for money.
3. **Repository** (`<module>/repository/` or `<module>/domain/`).
4. **Service** (`<module>/service/`): `CurrentUser` for acting user, `@Transactional` on writes, money changes only via ledger posting, exact spec §8 check and lock order, narrow exception catches (rethrow unexpected errors), 360-day interest, no extra `${ENV_VAR}` overrides for fixed spec values.
5. **Controller & DTOs** (`<module>/api/`): request DTOs never carry acting user; every endpoint has `@PreAuthorize("hasAuthority('<ACTION>')")`.
6. **Backend Tests** (`backend/src/test/`): unit + `@SpringBootTest` with `TestcontainersConfiguration`; real DB role splits (no hardcoded password literals); full reverse-FK cleanup in `@BeforeEach`; assert every clause in spec §11.
7. **Frontend** (`frontend/src/`): shared axios client in `api/`; screen under `features/<area>/` with route/menu guarded by action.
8. **Playwright** (`frontend/e2e/T-xx-<slug>.spec.ts`): happy path, refused user, no console errors or 5xx; `expect()` in test body only (never inside `page.route()`).

If the design must change at any point, **stop immediately**—do not invent unapproved workarounds. Report the blocker and wait for the owner's decision.

## 4. Test & Fix (Max 3 Loops)
1. Run `node .claude/scripts/run-tests.js` (scoped `--be` / `--fe --e2e` as needed, or full).
2. If any test fails, increment the fix loop counter (`## Fix loop N — <date>` in `docs/features/T-xx-*/test-report.md`, **max 3 loops**):
   - Find the root cause before editing.
   - Fix code if wrong vs spec (`T-xx: fix — <what>`), or fix test if test is wrong vs spec (note explicitly). If the spec is wrong/unclear or the environment is broken, **stop and report**.
   - Never weaken, skip, or delete an assertion to get green.
   - Re-run `node .claude/scripts/run-tests.js` and record cause → change → result.
3. If failures remain after loop 3: **stop** and output a root-cause analysis (symptom, evidence, likely cause, what was tried, whether it fails on `origin/develop`, and options).

## 5. Self-Review
Start a **new conversation** and run the `self-review` skill against this branch. Address any `BLOCKING` findings before proceeding.

## 6. Rebase & Final Verification
1. Run `git fetch origin` and `git rebase origin/develop`.
2. Recheck the Flyway migration number `<n>` against `origin/develop`: if taken, rename the migration file to the next free `<n>` and update the spec version lines to match.
3. Run `node .claude/scripts/check-harness.js --base origin/develop` (must pass with 0 findings).
4. Run the full test suite: `node .claude/scripts/run-tests.js` and quote its summary.

## 7. Write Test Report
Write `docs/features/T-xx-*/test-report.md` containing:
- The test results table from `run-tests.js`.
- Every deliberate difference from the spec (or `None`).

## 8. Push & Hand Over
1. Push **only** the feature branch:
   ```bash
   git push -u origin feature/T-xx-<slug>
   ```
   Never push `main` or `develop`, and never open a PR.
2. Report to the user:
   - Branch name
   - Head commit (`git rev-parse --short HEAD`)
   - Test summary (quoted from `run-tests.js`)
   - Deliberate spec differences (if any)
