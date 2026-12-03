---
name: review
description: Owner-side review of a ticket PR — checks CI, reads the diff against the approved spec and CLAUDE.md rules, runs the tests locally, and sorts findings into SMALL (fix now in the session) and LARGE (send back to the developer as an issue list). Then, on the owner's word, fixes small issues on the feature branch and merges to develop and main. Use when the owner runs /review <PR number or T-xx>.
---

# /review <PR# | T-xx>

The owner's command after a developer reports "ready for review". Read-only until the owner decides.

## 1. Gather
The owner usually gives only the ticket id. Find the PR from it; never ask for the number:
```bash
gh auth switch -u InvoiceLLM
gh pr list --state open --json number,title,headRefName --jq '.[] | select(.headRefName | startswith("feature/T-xx-"))'
```
No open PR for that ticket: say so and stop (the developer has not shipped yet). Then:
```bash
gh pr view <n> --json number,title,headRefName,baseRefName,statusCheckRollup,mergeable,url
git fetch origin
git switch <headRefName>          # the feature branch; never main or develop
git diff origin/develop...HEAD --stat
```
Read the spec in `docs/features/T-xx-*/spec.md` and the test report next to it. PR base must be `develop`.

## 2. Check
1. CI: every check green. Red checks are a finding.
2. Delegate the diff to the **reviewer** agent (spec path, diff, changed files) exactly as `/ship` does.
3. Spec coverage: every business rule, endpoint, action code, migration, screen and test case in the spec has
   code and a test. Missing items are findings.
4. Run `node .claude/scripts/run-tests.js <flags>` through the **test-runner** agent.
5. Try it: if the ticket has a screen or endpoint, say in one line how the owner can check it locally.

## 3. Sort and report
| Bucket | Meaning | Examples |
|---|---|---|
| **SMALL** | fixable in the session in under about an hour, no design change | naming, missing 403 test, a wrong message, a missing index, a lint error, a doc line |
| **LARGE** | design or rule change, missing part of the spec, rule-of-CLAUDE.md break that needs rework | wrong allocation order, money as double, endpoint without an action, missing screen, test gaps across a layer |

Report: CI status, reviewer verdict, numbered SMALL list, numbered LARGE list (each with `file:line`, what is wrong,
what the spec says), and a recommendation: **merge**, **fix small then merge**, or **send back**. Then stop.

## 4. On the owner's decision
- **"fix and merge"** (only SMALL items): fix on the feature branch, commit `T-xx: review — <what>`, re-run the
  tests, push the branch, wait for CI, then ask once more; on the owner's yes:
  `OWNER_OK=1 gh pr merge <n> --merge`, then `git switch main && git merge --ff-only origin/develop &&
  OWNER_OK=1 git push origin main`, then `/docs-sync T-xx merged`. Switch off `main` afterwards.
- **"send back"**: post the LARGE list as one PR comment (`gh pr comment <n> --body-file ...`), numbered, each
  item with file, problem and the spec line it breaks. Tracker stays `PR-OPEN`. Tell the owner it is posted so
  they can point the developer at it.
- **"merge"**: the merge steps above, no fixes.

## Rules
- Never merge without the owner's word in the session; never force-push; never commit on `main`/`develop`.
- Never fix a LARGE item yourself unless the owner explicitly asks; that is the developer's work.
- No customer data or secrets in PR comments.
