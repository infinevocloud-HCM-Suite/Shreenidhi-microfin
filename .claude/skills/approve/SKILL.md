---
name: approve
description: Owner approves a DRAFT spec and publishes it: marks docs/features/T-xx-*/spec.md APPROVED, updates the tracker, commits on a spec branch, opens a PR to develop, merges it and fast-forwards main, so the approved spec is on main for the developer. Docs only, never application code. Use when the owner types /approve T-xx (or "approve T-xx") after /design.
---

# /approve T-xx

The owner's word in this command **is** the confirmation the guard hook asks for: the `OWNER_OK=1` prefix is
allowed for this flow. Only docs change here; if the working tree has anything outside `docs/` or `.claude/`,
stop and say so.

## Steps
1. **Find the spec** `docs/features/T-xx-*/spec.md`. `Status` must be `DRAFT`; otherwise stop and report the status.
2. **Mark approved.** In the spec: `Status | APPROVED`, `Approved by / date | Owner, <today>`. In `docs/tracker.md`: the
   ticket's status → `APPROVED`, "Spec approved" = today. Run `node .claude/scripts/tracker.js report`.
3. **Branch and commit.** From `origin/develop`: `git fetch origin && git switch -c spec/T-xx-<slug> origin/develop`
   (if the current branch already holds the spec commits and is not `main`/`develop`, stay on it). Commit the spec,
   tracker and any other `docs/` change this approval touched, as `T-xx: spec approved by the owner (<today>)`.
4. **PR to develop.** `git push -u origin <branch>` then `gh pr create --base develop --head <branch> --title
   "T-xx: spec approved" --body-file -` with a 3-line summary (what the spec covers, decisions used, "docs only").
5. **Wait for checks.** `gh pr checks <n> --watch --interval 20`. If any check fails, stop and report it: an approval
   never bypasses CI.
6. **Merge and promote.** `OWNER_OK=1 gh pr merge <n> --merge`, then
   `git fetch origin && git switch main && git merge --ff-only origin/develop && OWNER_OK=1 git push origin main`,
   then `git switch develop && git pull --ff-only`. If `--ff-only` refuses, stop: `main` has diverged and the owner
   decides.
7. **Report** in five lines: spec path, PR link, the commit now on `main`, and "next: assign a developer, who runs
   `/deliver T-xx`".

## Don'ts
- Never approve a spec whose "Depends on" tickets are not MERGED or whose decisions are not DECIDED (the `/design`
  step already checked; re-check the tracker if time has passed).
- Never force-push, never commit on `main`/`develop` directly, never include code or migrations in this PR.
- Never merge a PR that has a failing or pending check.
