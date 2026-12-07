---
name: ship
description: Review, verify and publish a tested ticket — run the reviewer agent, final test run, push feature/T-xx branch, open a PR to develop with spec summary, test evidence and a manual checklist. Use when tests pass and the user runs /ship T-xx. Merges only after the owner confirms in the session.
---

# /ship T-xx

## 1. Preconditions
- Latest run in `docs/features/T-xx-*/test-report.md` has no FAIL.
- On `feature/T-xx-<slug>`, working tree clean.

## 2. Review
```bash
node .claude/scripts/check-harness.js
mkdir -p .claude/results
git diff origin/develop...HEAD > .claude/results/T-xx.diff
git diff --stat origin/develop...HEAD
```
`check-harness.js` must exit 0 before calling the reviewer. Delegate to the **reviewer** agent with: spec path, diff path, changed files.
- **BLOCKING** → fix (commit `T-xx: review — <what>`), re-run `/test`, review again. Max 2 rounds, then report.
- **WARNINGS** → fix the cheap ones; list the rest in the PR body.

## 3. Final check
`node .claude/scripts/run-tests.js <flags>` must pass.

## 4. Push and open the PR
```bash
gh auth switch -u InvoiceLLM
git push -u origin feature/T-xx-<slug>
gh pr create --base develop --head feature/T-xx-<slug> --title "T-xx: <title>" --body-file .claude/results/T-xx-pr.md
```
PR body (write the file first):
```
## T-xx: <title>
**Spec:** docs/features/T-xx-<slug>/spec.md — <5-line summary>
### Changes
- DB: <migration + what it does>   - API: <endpoints + actions>   - UI: <screens/routes>
### Differs from legacy
<rows from the spec>
### Test evidence
<summary table>  + test classes / e2e files added
### Deploy notes
- [ ] contains migration V<n> (backup first)   - [ ] new actions seeded: <list>
### Manual checks before merge
<from the spec>
### Reviewer warnings not addressed
- …
🤖 Generated with [Claude Code](https://claude.com/claude-code)
```
No secrets, hosts, credentials or customer data in PR text.

## 5. After opening
- Spec `Status: PR-OPEN` + PR URL; tracker → `PR-OPEN`.
- Run **docs-sync** in `pending` mode.
- Tell the user: PR link and how to try it locally. When run by a developer (via `/deliver`), end with the
  "ready for review" report for the owner and stop. When run by the owner, ask whether to merge; merge only
  after the owner says so in the session, with `OWNER_OK=1 gh pr merge <n> --merge`; then `/docs-sync T-xx merged`.

**Never** merge without the owner's confirmation in the session, and never force-push.
