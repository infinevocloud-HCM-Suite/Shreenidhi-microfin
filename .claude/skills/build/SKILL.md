---
name: build
description: Implement an APPROVED spec on a feature/T-xx-<slug> branch in layer order with small commits (migration → entity → repository → service → controller → tests → frontend → Playwright). Use after the user approves a spec or runs /build T-xx. Refuses to start without an approved spec.
---

# /build T-xx

## 0. Preconditions (stop and report if any fail)
- `docs/features/T-xx-*/spec.md` has `Status: APPROVED`.
- Check internal consistency across spec §2 rules, §5 DDL, §8 logic, and §11 test counts/expectations; stop and flag any contradiction to the owner before coding.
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
1. Migration `src/main/resources/db/migration/V<n>__T-xx_<desc>.sql`: list `backend/src/main/resources/db/migration/` on `origin/develop` first to avoid `<n>` clashes; schema-qualified names (`sn_core.users`), action seeds, never edit an existing file.
2. Entities in `<module>/domain/` with `@Table(catalog = "...", name = "...")` (never `schema =`); BigDecimal for money.
3. Repositories in `<module>/repository/` or `<module>/domain/`.
4. DTOs (records) in `<module>/api/dto/`. Request DTOs never carry the acting user.
5. Services in `<module>/service/`. Acting user via `CurrentUser`. `@Transactional` on writes. Money only through
   `ledger` posting. JSON/PII redactors must mask scalars, nested objects, and array elements; lock acquisition order
   and `if/else` check order must match spec §8 (including combined edge states). Narrow `DataIntegrityViolationException`
   catches to duplicate-key only and rethrow all other errors. Keep fixed spec §5 settings free of `${ENV_VAR}` overrides.
6. Controllers in `<module>/api/`, each method `@PreAuthorize("hasAuthority('<ACTION>')")`.
7. Tests in `src/test/java/...`: unit (Mockito) for rules (including array PII cases; never alias constants across packages in parity tests), `@SpringBootTest` + `TestcontainersConfiguration` (exercising real DB user/role splits, never hardcoded password literals, full reverse-FK `@BeforeEach` cleanup for standalone runs, positive + negative assertions, all restricted tables looped, exact seed codes/order checks, every `login_audit`/`audit_log` event, and direct DB column assertions for every §11 clause).
8. Docs/config sync: document new DB users and required env vars in `docs/developer-setup.md`; add only variable names (empty values) to `.env.example`, with no silent credential fallbacks in `application*.yml`.

**Frontend** (`frontend/src/`)
8. API calls in `api/` via the shared axios client (no hosts in code).
9. Screen under `features/<area>/`; route guarded by the required action; menu entry from actions.
10. Playwright test `frontend/e2e/T-xx-<slug>.spec.ts`: happy path for an allowed user, refused user, no console
    errors or 5xx; never place `expect()` inside `page.route()` handlers (capture payload and assert outside).

## 3. If the design must change
Stop coding immediately—do **not** invent unapproved workarounds (e.g. moving grants out of `01-schemas.sql`, changing locking strategy, or adding `WITH GRANT OPTION`) to force tests green. Update the spec draft notes (`> CHANGED during build: …`) and ask the owner; continue only if the change is trivial formatting, otherwise wait for explicit owner approval.

## 4. Finish
Run `node .claude/scripts/check-harness.js` cleanly (0 findings), then hand off to `/test T-xx`. Report `git log --oneline origin/develop..HEAD`. Never push in /build.
