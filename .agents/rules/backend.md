---
trigger: model_decision
description: >-
  Rules for backend Spring Boot, JPA, Flyway, security, and ledger implementation
  under backend/src/main/**.
---

# Backend Rules

- **Spec check order**: Follow the spec's order of checks (`if/else` order and lock acquisition order) exactly, including combined edge states.
- **Money**: Use `BigDecimal` (scale 2, `HALF_UP`) and DB `DECIMAL(15,2)`. Never use `double` or `float`. All balance/money changes go through the ledger posting service.
- **Interest**: Use a 360-day basis (30 days/month). Never use `365` in interest or EMI math.
- **Acting user**: Always read the acting user from `CurrentUser` (security context), never from request DTOs, body, or params.
- **Authorization**: Guard every controller endpoint with `@PreAuthorize("hasAuthority('<ACTION_CODE>')")`. Never use role names in code.
- **Exceptions**: Catch only the specific exception expected (e.g., duplicate-key `DataIntegrityViolationException`) and rethrow all others.
- **Flyway**: DB changes only via a new `db/migration/V<n>__T-xx_<desc>.sql` using the next free `<n>` on `origin/develop`. Never edit a migration that already exists on `origin/develop`.
- **JPA & Packages**: Entities must set `@Table(catalog = "sn_core" | "sn_business" | "sn_group", name = "...")` (never `schema =`). `business` and `group` packages must never import each other.
