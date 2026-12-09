---
trigger: glob
globs: "backend/src/main/**"
description: "Backend Java, JPA, Flyway, money math, security, and error-handling invariants."
---

# Backend Rules

- **Spec order & zero extra features:** Follow the spec's order of validation and business checks exactly. Do not add unapproved config properties, fallbacks, endpoints, or side effects. Stop and report if the spec contradicts itself or cannot be met.
- **Money & 360-day math:** Represent money and rates strictly with `BigDecimal` (scale `2`, `RoundingMode.HALF_UP`) and SQL `DECIMAL(15,2)` — never `double`, `float`, `Double`, or `Float`. Compute interest on a `360`-day year (`Money.DAYS_IN_YEAR`, never `365`). Pass explicit scale and `RoundingMode` on every division. All balance, paid-amount, and installment status updates go only through `ledger` posting.
- **Acting user & endpoint security:** Resolve the caller exclusively from `CurrentUser` / security context — never read acting user/agent IDs from request DTOs or params. Annotate every endpoint method (or controller) with `@PreAuthorize("hasAuthority('<ACTION>')")` matching a seeded Flyway permission constant (`@PermissionDef` in `*Permissions`). Never add `permitAll()` or widen CORS unless specced.
- **Exceptions (catch specific only):** Catch only the specific checked/runtime exception you explicitly handle and translate; rethrow all unexpected exceptions. Never catch `SQLException` or `Exception` silently without logging or rethrowing.
- **Database, JPA & locking:** Add only new Flyway migrations `backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql` using the next free version on `origin/develop` and schema-qualified names (`sn_core.users`). Never edit a migration already on `develop`. Entities must use `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")` — never `schema =`. Keep `ddl-auto` at `validate`. Multi-write service methods must be `@Transactional` and acquire locks in uniform spec order.
- **Module boundaries & fail-closed behavior:** `business` and `group` packages must never import each other; `core`, `ledger`, and `common` import neither. Keep privilege/grant automation strictly allowlist-driven (excluding `flyway_schema_history`, config-driven grantee), keep credential bindings fail-closed (no fallbacks), and mask PII recursively over scalars, nested objects, and array elements.
