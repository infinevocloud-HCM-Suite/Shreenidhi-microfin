---
trigger: model_decision
description: >-
  Rules for writing and maintaining backend tests (backend/src/test/**),
  frontend unit tests (frontend/src/**/*.test.ts), and Playwright E2E tests (frontend/e2e/**).
---

# Test Rules

- **Spec completeness**: Every spec test ID must assert EVERYTHING its spec row lists: HTTP status, response body fields, direct DB columns/flags, audit rows (`login_audit` / `audit_log` including event, actor, and IP), and `"unchanged"` counters.
- **Success and failure paths**: Cover both positive (allowed) and negative (refused/invalid) paths for every endpoint, looping all restricted tables where applicable and checking exact seed codes and ordering.
- **Tests must be able to fail**: Never write tautological assertions (never compare a constant with itself, and never alias constants across packages in parity tests).
- **Playwright**: Place `expect()` in the test body, never inside `page.route()` handlers (capture payloads inside the handler and assert outside).
- **Standalone & clean**: Tests must run standalone in any order—perform full reverse-FK cleanup in `@BeforeEach`.
- **Real DB roles**: `@SpringBootTest` + `TestcontainersConfiguration` tests must exercise real DB user/role splits with no hardcoded password literals.
- **Synthetic data**: Never copy real customer data into tests or fixtures.
