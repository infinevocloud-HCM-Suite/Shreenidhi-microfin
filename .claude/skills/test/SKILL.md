---
name: test
description: Run the relevant test suites for a ticket via the test-runner agent and return only a pass/fail summary plus failures. Use after /build or /fix, or when the user runs /test [T-xx].
model: sonnet
---

# /test [T-xx]

1. Work out the scope from the changed files (`git diff --name-only origin/develop...HEAD`):
   `backend/` → `--be`; `frontend/` → `--fe --e2e`. No ticket → all suites.
2. Delegate to the **test-runner** agent (don't run the suites yourself):
   > Run `node .claude/scripts/run-tests.js <flags>` from the repo root and return the summary table plus failures only.
3. Relay the summary table, the failures (test name + assertion, ≤ 10 lines each) and any SKIP reasons (e.g.
   Docker not running → Testcontainers can't start; frontend dev server not up → e2e skipped).
4. Append the summary with a date heading to `docs/features/T-xx-*/test-report.md` (keep earlier runs).
5. Any FAIL → suggest `/fix T-xx`. All pass → suggest `/ship T-xx`.
