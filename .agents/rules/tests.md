---
trigger: glob
globs: "backend/src/test/**, frontend/e2e/**, frontend/src/**/*.test.ts"
description: "Test authoring, completeness, and isolation constraints matching approved T-xx specs."
---

# Test Rules

- **Match the spec word for word:** Each spec test ID must assert EVERY item its spec row lists — HTTP status, response body fields, DB columns and flags, audit rows (including event, actor, and IP), and all `"unchanged"` counters or unmodified rows.
- **Both paths for every endpoint:** Test both the allowed/happy path and the failure/refused paths (`403` without permission, validation/business rejections, and rollback paths where applicable).
- **Falsifiable assertions only:** A test must be able to fail when production code breaks. Never compare a constant with itself, never hardcode pass results, and never assert only counts when the spec checks exact codes or sort order.
- **Playwright:** Keep every `expect(...)` in the test body — never place assertions inside `page.route(...)` callbacks. Assert happy path, refused path, and zero console errors or unexpected 5xx responses.
- **Standalone isolation & cleanup:** Every test must pass standalone regardless of execution order. In `@BeforeEach`, delete test rows in full reverse-FK order before parents (`number_sequence`, `branch`, `region`, `state`, etc.).
- **Real privilege splits & coverage:** Integration suites must exercise real DB role separation via `TestcontainersConfiguration` (`sn_migrate` vs `sn_app`, never `root` only) and loop over all restricted/immutable tables rather than spot-checking.
- **Zero credentials in tests:** Never commit password literals (`"change-me-*"` or hardcoded `DriverManagerDataSource` strings) or real customer PII. Read test passwords/config from properties, env, or container setup.
- **Immutability of intent:** Never weaken, skip, or delete an assertion to make a failing build green.
