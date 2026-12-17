# Backend Main Rules

Follow [.agents/rules/backend.md](../../../.agents/rules/backend.md):
- Exact spec order of checks and lock acquisition.
- `BigDecimal` (scale 2, `HALF_UP`) for money; 360-day interest basis.
- Acting user from `CurrentUser`; `@PreAuthorize("hasAuthority('<ACTION_CODE>')")` on every endpoint.
- Catch only the specific expected exception and rethrow the rest.
- New Flyway migration only, using the next free number on `origin/develop`.
- `@Table(catalog = ..., name = ...)` (never `schema =`); `business` and `group` never import each other.
