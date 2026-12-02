# Legacy reference

The legacy app is the reference for **business rules only**. Nothing from it is copied into this repo: its code
has secrets in properties files and source, and it lives in another GitHub org (`infinevocloud-hrms`). Rules are
read from the pinned folders below and written into each spec with a citation.

## Pinned baseline (decided 2026-12-02)

| Folder | Legacy repo | Ref | Commit | Date | Use for |
|---|---|---|---|---|---|
| `D:\shreenidhi-legacy-ref\be-main` | shreenidhi-microfin-Bend | `main` | `14c1804` | 2026-11-11 | business-loan rules (production) |
| `D:\shreenidhi-legacy-ref\fe-main` | shreenidhi-microfin-fend | `main` | `388b410` | 2026-11-26 | business-loan screens |
| `D:\shreenidhi-legacy-ref\be-gl` | shreenidhi-microfin-Bend | `feature/GL-R-01-group-loan-settings` | `34e6045` | 2026-12-02 | group-loan rules (R-16..R-21, **not yet tested**) |
| `D:\shreenidhi-legacy-ref\fe-gl` | shreenidhi-microfin-fend | `feature/GL-R-01-group-loan-settings` | `8176ffd` | 2026-12-02 | group-loan screens |

Rules taken from `be-gl` / `fe-gl` are marked "untested in legacy" in the spec. The GL branch is still being
worked on by another developer; moving the pin is a deliberate change to this table, never automatic.

Cite as `be-main/src/main/java/sreenidhi/microfinanceSystem/<path>:<line>`.

## Recreate the folders (needs access to `infinevocloud-hrms`)
```bash
cd D:/Shreenidhi-Finance
git -C shreenidhi-microfin-Bend fetch origin && git -C shreenidhi-microfin-fend fetch origin
git -C shreenidhi-microfin-Bend worktree add --detach D:/shreenidhi-legacy-ref/be-main 14c1804
git -C shreenidhi-microfin-Bend worktree add --detach D:/shreenidhi-legacy-ref/be-gl   34e6045
git -C shreenidhi-microfin-fend worktree add --detach D:/shreenidhi-legacy-ref/fe-main 388b410
git -C shreenidhi-microfin-fend worktree add --detach D:/shreenidhi-legacy-ref/fe-gl   8176ffd
```
Then copy `.claude/settings.local.example.json` to `.claude/settings.local.json` so Claude can read them.
To move a pin: `git -C D:/shreenidhi-legacy-ref/<folder> checkout --detach <commit>` and update the table.

## Never use from legacy
Properties files, `deploy/` SQL, Android config, hard-coded keys, the legacy DB credentials. The legacy remote
DB is reached only read-only through the old harness (`D:\Shreenidhi-Finance\.claude\scripts\db-ro.js`).

## Where the rules live
_Filled in with the base docs: one row per business area → legacy files (backend + frontend)._
