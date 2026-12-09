---
name: self-review
description: >-
  Read-only audit of a feature ticket against its approved spec and CLAUDE.md rules in a NEW
  conversation before final push. Don't use while actively building or to apply fixes in the
  same conversation (use deliver-ticket for building and fixing).
---

# Self-Review

Perform an adversarial, read-only audit of `feature/T-xx-<slug>` before final push. Must be run in a **NEW conversation** with no prior build history. **Never modify files or fix findings in this conversation.**

## 1. Read Only the Spec, Checklist, and Diff
1. Identify the ticket from `git branch --show-current` (`feature/T-xx-<slug>`).
2. Read only:
   - `docs/features/T-xx-*/spec.md`
   - `docs/features/T-xx-*/checklist.md` (if present)
   - `git diff origin/develop...HEAD` (full branch diff against `origin/develop`)
   - `git log -p origin/develop..HEAD -- backend/src/test frontend/e2e frontend/src` (to audit test assertion history)
   *(Do not bypass `.env` restrictions; open changed source/test lines only as needed for surrounding context.)*

## 2. Audit Checks
Check every item against `CLAUDE.md` rules 1–11 and `spec.md`:

1. **Checklist & Spec Exactness (`checklist.md` + `spec.md`):**
   - For **every** checklist row (business rules, endpoints, permissions, migration DDL/seeds, screens, and every spec test ID), verify BOTH implementation code AND concrete test assertions exist in the diff.
   - Verify test assertions match the spec row **word for word**: exact HTTP status, response JSON fields, DB column states/flags, audit log rows (event, actor, IP), `"unchanged"` counters, and refused (`403` / validation) cases.
2. **Spec Drift & Unapproved Additions:**
   - List every env var, YAML config property, default fallback, dependency, route/endpoint, or DB modification in `git diff origin/develop...HEAD` that does **not** appear in `spec.md`.
   - Flag any unapproved workaround (changed lock order, modified grants/privileges, relaxed startup checks, altered migration already on `develop`).
3. **Tests That Cannot Fail:**
   - Flag any test comparing a constant/literal to itself, asserting only trivial counts without checking exact codes/order, using mock responses that bypass the rule under test, placing Playwright `expect()` inside `page.route(...)`, or omitting standalone `@BeforeEach` reverse-FK cleanup / real `sn_migrate` vs `sn_app` role splits.
4. **Removed or Weakened Assertions:**
   - Compare the first commit touching each test file against `HEAD` (`git log -p origin/develop..HEAD`) and list every assertion weakened, relaxed, `@Disabled`/skipped, or deleted.
5. **Domain & Security Invariants:**
   - Check `BigDecimal` scale 2 `HALF_UP` (zero `double`/`float`), `360`-day interest (no `365`), `CurrentUser` (never caller ID in DTOs), `@PreAuthorize` on every endpoint, specific exception catches, `@Table(catalog = ...)`, module boundaries (`business` vs `group`), recursive array PII masking, and zero hardcoded secrets/credentials.

## 3. Output Format (Strictly Read-Only)
Report findings in this exact format and stop without editing anything:

```markdown
## Self-Review T-xx: BLOCKING <n> · WARNINGS <n>

### BLOCKING
1. `file:line`: <what violates spec/checklist/CLAUDE.md> → <required fix>

### WARNINGS
1. `file:line`: <spec drift / minor test or hygiene issue> → <recommendation>

### Checklist & Diff Audits
- Checklist rows verified: <covered>/<total> (list any missing or mismatched items)
- Out-of-spec env vars / config / endpoints: <list or None>
- Tests that cannot fail: <list or None>
- Assertions removed/weakened since first test commit: <list or None>
```
