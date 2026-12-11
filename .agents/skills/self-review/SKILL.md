---
name: self-review
description: >-
  Read-only audit of a feature ticket against its approved spec and CLAUDE.md rules in a NEW
  conversation before final push. Don't use while building or to apply fixes in the same
  conversation (use deliver-ticket for building and fixing).
---

# Self-Review

Perform a read-only audit of `feature/T-xx-<slug>` before final push. Run this skill in a **NEW conversation** with no prior build context. **Never edit any file or apply fixes in this conversation.**

## 1. Inputs to Read Only
Identify `T-xx` from `git branch --show-current` (`feature/T-xx-<slug>`), then read only:
- `docs/features/T-xx-*/spec.md`
- `docs/features/T-xx-*/checklist.md` (if present)
- `git diff origin/develop...HEAD`
- `git log -p origin/develop..HEAD -- backend/src/test frontend/e2e frontend/src`

Never read `.env` or `.env.*` (except `.env.example`).

## 2. Audit Checks
Check every line against `CLAUDE.md` rules 1–11 and `spec.md`:

1. **Checklist & Spec Exactness:**
   - For **every** row in `checklist.md` (rules, endpoints, permissions, migration statements, screens, and spec test IDs), verify that BOTH implementation code and matching test assertions exist in the diff.
   - Verify test assertions match the spec row **word for word**: HTTP status, response JSON fields, DB columns/flags, audit rows (event, actor, IP), `"unchanged"` counters, and refused (`403` / validation) paths.
2. **Spec Drift (Out-of-Spec Additions):**
   - List every env var, config property, fallback default, dependency, endpoint/route, or DDL change in `git diff origin/develop...HEAD` that does **not** appear in `spec.md`.
   - Flag any unapproved workaround (changed lock order, modified grants/privileges, relaxed startup validation, or edits to migrations already on `develop`).
3. **Tests That Cannot Fail:**
   - List any test that compares a constant/literal to itself, asserts only row counts instead of required codes/sort order, mocks out the rule under test, places Playwright `expect()` inside `page.route(...)`, or omits standalone `@BeforeEach` reverse-FK cleanup / real `sn_migrate` vs `sn_app` role splits.
4. **Removed or Weakened Assertions:**
   - Compare the first commit touching each test file with `HEAD` (`git log -p origin/develop..HEAD`) and list every assertion weakened, relaxed, `@Disabled`/skipped, or deleted.
5. **Domain & Security Invariants:**
   - Verify `BigDecimal` scale 2 `HALF_UP` (no `double`/`float`), `360`-day interest (no `365`), `CurrentUser` (never caller ID in DTOs), `@PreAuthorize` on every endpoint, specific exception catches, `@Table(catalog = ...)`, `business`/`group` isolation, recursive PII masking across arrays, and zero hardcoded passwords or real customer PII.

## 3. Output Format (Read-Only)
Output findings in this exact format and stop without modifying files:

```markdown
## Self-Review T-xx: BLOCKING <n> · WARNINGS <n>

### BLOCKING
1. `file:line`: <what violates spec, checklist, or CLAUDE.md> → <required fix>

### WARNINGS
1. `file:line`: <spec drift or minor issue> → <recommendation>

### Audits
- Checklist rows verified: <covered>/<total> (missing/mismatched items)
- Out-of-spec env vars / config / endpoints: <list or None>
- Tests that cannot fail: <list or None>
- Assertions removed/weakened since first test commit: <list or None>
```
