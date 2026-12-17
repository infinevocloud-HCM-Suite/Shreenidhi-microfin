# Backend Test Rules

Follow [.agents/rules/tests.md](../../../.agents/rules/tests.md):
- Every spec test ID must assert everything its spec row lists (status, body, DB columns/flags, audit rows incl. event/actor/IP, "unchanged" counters).
- Cover success and failure paths for every endpoint.
- Tests must be able to fail (never compare a constant with itself).
- Standalone tests with full reverse-FK cleanup in `@BeforeEach` and real DB role splits in Testcontainers.
