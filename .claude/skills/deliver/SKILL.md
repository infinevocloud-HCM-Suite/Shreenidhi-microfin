---
name: deliver
description: One command for developers — build an APPROVED spec end to end on its feature/T-xx-<slug> branch: /build, /test, /fix (max 3 loops), /ship. Stops only when the spec is not approved, a design change is needed, or tests still fail after 3 fix loops. Ends with the PR link and a message for the developer to send the owner. Use when a developer runs /deliver T-xx.
---

# /deliver T-xx

The developer's single keyword. It runs the four ticket skills in order and stops at the first real blocker.

## Steps
1. **Check** exactly as `/build` step 0: spec `Status: APPROVED`, dependencies MERGED, clean tree. If not, stop and
   say what is missing. The developer must not approve a spec themselves; only the owner does.
2. **Build**: follow `.claude/skills/build/SKILL.md` fully (branch from `origin/develop`, layer-order commits, run `node .claude/scripts/check-harness.js`).
   If the design must change—including DB grants, locking strategy, schema/DDL mismatches, or fail-open vs fail-closed behavior (build step 3)—stop and report to the owner immediately; do **not** proceed to `/ship` until the owner approves the spec change.
3. **Test**: follow `.claude/skills/test/SKILL.md`.
4. **Fix**: on failures follow `.claude/skills/fix/SKILL.md`, at most 3 loops. Still failing: stop with the
   root-cause analysis. Do not ship a red build.
5. **Ship**: follow `.claude/skills/ship/SKILL.md` (reviewer agent, final test run, push, PR to `develop`,
   docs-sync pending). Never merge; the owner reviews and merges from their own session.
6. **Report** in this shape, and nothing more, so the developer can paste it to the owner:
   ```
   T-xx <title> is ready for review.
   PR: <url>   branch: feature/T-xx-<slug>
   CI: <passing | running | failing: <check names>>
   Tests: <summary line from the test report>
   Reviewer warnings left: <n>
   Manual checks before merge: <from the spec, one line>
   ```

## Ticket kinds
The spec says what kind of ticket it is; build and test follow it. Skip layers that do not apply.

| Kind | Where the work lands | What "tests pass" means |
|---|---|---|
| Application code | `backend/`, `frontend/` in layer order | `./mvnw verify`, frontend lint/build, Playwright |
| Database only (Flyway) | one new `V<n>__T-xx_<desc>.sql`, entities if the spec names them | Flyway applies on an empty DB (Testcontainers) and `ddl-auto=validate` passes |
| Infrastructure (Bicep) | `infra/azure/*.bicep`, pipeline YAML | `az bicep build` and `what-if` against the spec's resource list; no deploy from a developer machine |
| Data migration scripts | `.claude/skills/migrate`, `scripts/migrate/*`, `sn_legacy` staging | trial run on a local legacy dump with the reconciliation report clean |

## Rules
- Read the whole spec before the first commit; the developer is expected to understand it, not only run it.
- Every rule of the four skills applies unchanged; this skill only chains them.
- Stop at a blocker; never work around one to reach the PR.
- Never run with an unapproved spec, never merge, never push to `main` or `develop`.
