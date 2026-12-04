---
name: docs-sync
description: Keep docs/architecture.md, docs/base/* (database, API, screens), docs/tracker.md, KNOWN_GAPS and CHANGELOG in sync with what a ticket actually built. Runs in "pending" mode from /ship and "merged" mode when the user runs /docs-sync T-xx after merging. Also for one-off corrections when code and docs disagree.
model: sonnet
---

# /docs-sync T-xx [pending|merged]

Source of truth = the code on the feature branch (pending) or on `develop` (merged), not the spec.

## pending (called by /ship)
Update in place, in the existing style, only what the ticket changed:
- `docs/base/database.md`: tables/columns per schema (name, type, null, FK), enum values.
- `docs/base/api.md`: one row per endpoint: method/path → controller → service → action code → FE caller.
- `docs/base/screens.md`: screen, route, required action, what it does.
- `docs/architecture.md`: only if modules, schemas or cross-cutting rules changed.
Tag each changed block `<!-- T-xx pending merge -->` and a visible ` _(T-xx, PR #n, pending merge)_`.

## merged (after the PR is merged, by the user or by Claude with the owner's confirmation)
1. Check the merge: `git fetch origin && git branch -r --contains <last feature commit>` includes `origin/develop`.
2. Replace the pending markers for T-xx with a short ` _(T-xx)_`.
3. Spec `Status: MERGED`; `docs/tracker.md` → `MERGED` with date and PR.
4. `docs/CHANGELOG.md`: date · T-xx · title · PR · tables · endpoints.
5. `docs/KNOWN_GAPS.md`: move fixed gaps to "Resolved"; add new ones found during the work.
6. PR closed without merging → revert the pending blocks; spec and tracker `ABANDONED`.

## Corrections (no ticket)
Code contradicts a doc → fix the doc and add `_(corrected YYYY-MM-DD: verified in <file:line>)_`. Never change code
to match a doc. Keep edits surgical.
