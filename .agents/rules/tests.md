---
trigger: glob
globs: "backend/src/test/**, frontend/e2e/**, frontend/src/**/*.test.ts"
description: "Test authoring, spec-row completeness, falsifiability, and isolation rules."
---

# Test Rules

- **Assert everything the spec row lists:** Each spec test ID must assert every item listed in its spec row: HTTP status, response body fields, DB columns and flags, audit rows (including event, actor, and IP), and all `"unchanged"` counters or untouched rows.
- **Success and failure paths:** Cover both happy paths and failure/refused paths (`403` without permission, validation errors, business rejections, and transaction rollback) for every endpoint.
- **Tests must be able to fail:** Write falsifiable assertions that break when production code breaks. Never compare a constant or literal with itself, never hardcode pass results, and never assert only counts when the spec specifies exact codes or sort order.
- **Playwright:** Place every `expect(...)` in the test body — never inside `page.route(...)` callbacks. Assert happy path, refused path, and zero console errors or unexpected `5xx` responses.
- **Standalone isolation and cleanup:** Every test must pass standalone regardless of execution order. In `@BeforeEach`, delete test rows in full reverse-FK order (`number_sequence`, `branch`, `region`, `state`, etc.).
- **Real privilege splits & coverage:** Integration tests must exercise real DB role separation via `TestcontainersConfiguration` (`sn_migrate` vs `sn_app`, never `root` only) and loop over all restricted/immutable tables rather than spot-checking.
- **Zero credentials or real PII:** Never commit password literals or real customer data; use synthetic test data and read test config/passwords from properties or container setup.
- **Do not weaken assertions:** Never weaken, skip, `@Disabled`, or delete an assertion to get green.
