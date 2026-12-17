# Playwright E2E Rules

Follow [.agents/rules/tests.md](../../.agents/rules/tests.md):
- Place `expect()` in the test body, never inside `page.route()` handlers.
- Cover happy path for an allowed user, refused user, and no console errors or 5xx responses.
- Assert everything the spec test ID lists using synthetic test data only.
