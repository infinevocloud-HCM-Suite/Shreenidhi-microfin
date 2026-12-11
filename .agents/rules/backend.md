---
trigger: glob
globs: "backend/src/main/**"
description: "Backend Java, JPA, Flyway, money math, security, and error-handling rules."
---

# Backend Rules

- **Spec check order & scope:** Follow the spec's order of validation and business checks exactly. Add no extra config properties, env vars, fallbacks, endpoints, or side effects. Stop and report if the spec is wrong or cannot be met.
- **Money & 360-day interest:** Use `BigDecimal` (scale `2`, `RoundingMode.HALF_UP`) and SQL `DECIMAL(15,2)` — never `double`, `float`, `Double`, or `Float`. Compute interest on a `360`-day year (never `365`), pass explicit scale and `RoundingMode` on divisions, and perform all balance/installment changes only through `ledger` posting.
- **Acting user & `@PreAuthorize`:** Resolve the acting user strictly from `CurrentUser` / security context (never trust caller/agent IDs from request DTOs or parameters). Annotate every endpoint with `@PreAuthorize("hasAuthority('<ACTION>')")` matching a seeded Flyway permission constant (`@PermissionDef` in `*Permissions`).
- **Specific exception handling:** Catch only the specific checked/runtime exception expected and translate it cleanly; rethrow all other exceptions. Never catch `SQLException` or `Exception` silently without logging or rethrowing.
- **Flyway & JPA:** DB changes only via a new `backend/src/main/resources/db/migration/V<n>__T-xx_<desc>.sql` using the next free version on `origin/develop` (schema-qualified names like `sn_core.users`, permission seeds, `ADMIN` grants). Never edit a migration already on `develop`. Entities must set `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")` — never `schema =`. Keep `ddl-auto` at `validate` and acquire multi-write locks in uniform spec order inside `@Transactional`.
- **Module isolation & fail-closed guards:** `business` and `group` packages must never import each other; `core`, `ledger`, and `common` import neither. Keep grants allowlist-driven (excluding `flyway_schema_history`, config-driven grantee), credential checks fail-closed (no silent fallbacks), and PII masking recursive across scalars, nested objects, and arrays.
