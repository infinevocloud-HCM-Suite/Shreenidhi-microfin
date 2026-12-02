---
name: build
description: Implement an APPROVED spec on a feature/T-xx-<slug> branch in layer order with small commits (migration → entity → repository → service → controller → tests → frontend → Playwright). Use after the user approves a spec or runs /build T-xx. Refuses to start without an approved spec.
---

# /build T-xx

## 0. Preconditions (stop and report if any fail)
- `docs/features/T-xx-*/spec.md` has `Status: APPROVED`.
- Every ticket in "Depends on" is MERGED (`docs/tracker.md`).
- Clean tree and up-to-date develop:
  ```bash
  git status --porcelain          # must be empty (else ask the user)
  git fetch origin
  ```

## 1. Branch
```bash
git switch -c feature/T-xx-<slug> origin/develop
```
Spec `Status: IN-BUILD`, branch name filled in; tracker → `IN-BUILD`.

## 2. Implement in layer order: one small commit per layer
Commit message: `T-xx: <layer> — <what>`. Skip layers the spec doesn't need.

**Backend** (`backend/`, package `com.shreenidhi.microfin.<module>`)
1. Migration `src/main/resources/db/migration/V<n>__T-xx_<desc>.sql`: schema-qualified names
   (`sn_core.users`), action seeds, never edit an existing file.
2. Entities in `<module>/domain/` with `@Table(schema = "...", name = "...")`; BigDecimal for money.
3. Repositories in `<module>/repository/`.
4. DTOs (records) in `<module>/api/dto/`. Request DTOs never carry the acting user.
5. Services in `<module>/service/`. Acting user via `CurrentUser`. `@Transactional` on writes. Money only through
   `ledger` posting.
6. Controllers in `<module>/api/`, each method `@PreAuthorize("hasAuthority('<ACTION>')")`.
7. Tests in `src/test/java/...`: unit (Mockito) for rules, `@SpringBootTest` + `TestcontainersConfiguration` for
   repositories/migrations/endpoints including a 403 per refused action.

**Frontend** (`frontend/src/`)
8. API calls in `api/` via the shared axios client (no hosts in code).
9. Screen under `features/<area>/`; route guarded by the required action; menu entry from actions.
10. Playwright test `frontend/e2e/T-xx-<slug>.spec.ts`: happy path for an allowed user, refused user, no console
    errors or 5xx.

## 3. If the design must change
Stop coding. Update the spec (`> CHANGED during build: …`) and tell the user what changed and why. Continue only
if the change is trivial; otherwise wait for approval.

## 4. Finish
Hand off to `/test T-xx`. Report `git log --oneline origin/develop..HEAD`. Never push in /build.
