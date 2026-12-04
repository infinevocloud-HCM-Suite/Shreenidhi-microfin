---
name: design
description: Turn a ticket (T-xx) into an approval-ready spec at docs/features/T-xx-<slug>/spec.md. Reads the target docs, the legacy code for the business rules, and this repo's code; writes the spec; lists assumptions and legacy differences; then STOPS for human approval. Never changes application code. Use when the user runs /design T-xx or describes a new feature.
---

# /design T-xx [short requirement]

Goal: a spec that /build can implement without guessing. **No code changes, no branches.**

## Steps
1. **Pick the ticket.** Use the T-xx from `docs/order-of-work.md` (new work continues from the highest id). Slug = 2–4
   kebab-case words. Check `docs/tracker.md`: every ticket in "Depends on" must be MERGED, and every decision the
   ticket needs (`docs/decisions.md`) must be DECIDED. If not, stop and tell the user which ones are missing.
2. **Read, in this order. Stop reading once you have enough.**
   - `docs/architecture.md` (target design), the ticket row in `docs/order-of-work.md`, the feature rows it covers in
     `docs/base/features.md`, the tables in `docs/base/database.md`, and the ticket's questions in `docs/base/open-questions.md`.
   - `docs/legacy-reference.md` → the **legacy code** it points to for this area (backend and frontend). Record
     each business rule you take from it with `file:line`. Legacy docs are background only; legacy code wins.
   - This repo's code that the ticket touches (entities, migrations, services, pages). Code beats docs.
3. **Write** `docs/features/T-xx-<slug>/spec.md` from `docs/_TEMPLATE.md`. Fill in every section; write "N/A —
   reason" instead of deleting one. Requirements:
   - Exact schema (`sn_core` / `sn_business` / `sn_group`), table and column names, plus the full migration SQL
     (`V<n>__T-xx_<desc>.sql`; find `<n>` by listing `backend/src/main/resources/db/migration/`).
   - Every endpoint lists its **action code** for `@PreAuthorize("hasAuthority('...')")`, and the role→action
     seed rows go in the migration.
   - Money in BigDecimal / DECIMAL(15,2); interest on a 360-day basis; balances change only via the ledger.
   - "Legacy behaviour" table (rule → legacy `file:line`) and "Differs from legacy" table (what changes and why).
   - Data migration impact: which legacy tables/columns feed the new ones (for the migration tickets).
   - Test cases: JUnit + Testcontainers (backend), Playwright (`frontend/e2e/T-xx-*.spec.ts`) for any screen.
   - `Status: DRAFT`.
4. **Update** `docs/tracker.md`: the ticket's status → `SPEC-DRAFT`, spec link.
5. **Report to the user** (short): spec path, a 5-line summary, tables/endpoints/screens touched, numbered
   **Assumptions**, **Open questions**, legacy differences, and "Reply `approve T-xx` (or give changes)".
6. **STOP.** Don't start /build in the same turn. The owner approves with `/approve T-xx`, which marks the spec
   APPROVED, updates the tracker and puts the spec on `develop` and `main` through a docs-only PR.

## Don'ts
- Don't edit the legacy folders (a hook blocks it).
- Don't invent stage names, roles, actions or columns. Find them in the legacy code or the target docs, or list
  them as open questions.
- Don't widen scope. Adjacent problems go to `docs/KNOWN_GAPS.md`.
- Never copy real customer data from the legacy DB into a spec. Use made-up examples.
