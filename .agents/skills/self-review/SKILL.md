---
name: self-review
description: >-
  Independent verification of a feature/T-xx-<slug> branch against its approved
  spec and checklist. Must be run in a NEW conversation. Outputs BLOCKING and
  WARNINGS without editing files.
---

# Self-Review

**Run this skill in a NEW conversation** with no prior implementation context. Do **not** edit any files or fix issues in this conversation.

## Inputs (read only these)
1. `docs/features/T-xx-*/spec.md`
2. `docs/features/T-xx-*/checklist.md`
3. `git diff origin/develop...HEAD` (and commit history on `origin/develop..HEAD` for test-assertion checks)

## Checks
1. **Checklist completeness**: For every row in `checklist.md`, verify that both the implementation code and the test assertion exist in `git diff origin/develop...HEAD` and match the spec row **word for word** (HTTP status, body fields, DB columns/flags, audit rows incl. event/actor/IP, `"unchanged"` counters, check/lock order).
2. **Scope creep**: List any env vars, config properties, endpoints, or features in the diff that are **not** in the spec.
3. **Tests that cannot fail**: List any tautological tests (e.g., comparing a constant with itself, cross-package constant aliasing in parity tests, `expect()` placed inside Playwright `page.route()` handlers, or missing negative assertions).
4. **Removed assertions**: Inspect commits from the first test commit to `HEAD` (`git log -p origin/develop..HEAD -- '*test*' 'frontend/e2e/**'`) and list any test assertions that were weakened, skipped, or deleted.

## Output Format
Report strictly under two headings:

### BLOCKING
- Bullet list of spec mismatches, missing checklist items, unapproved scope/env vars, tests that cannot fail, or removed/weakened assertions. (Or `None`.)

### WARNINGS
- Bullet list of non-blocking observations (style, edge-case clarity, documentation). (Or `None`.)

Do not apply fixes in this conversation.
