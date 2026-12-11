# T-09 — Test Report

## 2026-12-11 (Final verified run after self-review fixes on `7121226`)

| Suite          | Result | Detail                                   | Time |
|----------------|--------|------------------------------------------|------|
| Backend verify | PASS   | 263 tests, 0 failed, 0 errors, 0 skipped | 607s |
| Frontend lint  | PASS   | clean                                    | 5s   |
| Frontend unit  | PASS   | Tests 29 passed (29)                     | 3s   |
| Frontend build | PASS   | built in 5.22s                           | 13s  |
| Playwright e2e | PASS   | 62 passed, 0 failed                      | 101s |

- Harness check: `node .claude/scripts/check-harness.js --base origin/develop` → `HARNESS CHECK PASS (0 findings).`
- Logs: `.claude\results\2026-12-11T05-52-28-719Z` (run with `JAVA_TOOL_OPTIONS=-Dspring.test.context.cache.maxSize=4` for local Docker Desktop 3.74 GB memory limit).

## 2026-12-11 (Initial verified run on `feature/T-09-schedule-interest` after rebase onto `origin/develop`)

| Suite          | Result | Detail                                   | Time |
|----------------|--------|------------------------------------------|------|
| Backend verify | PASS   | 263 tests, 0 failed, 0 errors, 0 skipped | 427s |
| Frontend lint  | PASS   | clean                                    | 4s   |
| Frontend unit  | PASS   | Tests 29 passed (29)                     | 3s   |
| Frontend build | PASS   | built in 4.80s                           | 13s  |
| Playwright e2e | PASS   | 62 passed, 0 failed                      | 87s  |

- Harness check: `node .claude/scripts/check-harness.js --base origin/develop` → `HARNESS CHECK PASS (0 findings).`
- Logs: `.claude\results\2026-12-11T05-33-37-650Z` (run with `JAVA_TOOL_OPTIONS=-Dspring.test.context.cache.maxSize=4` for local Docker Desktop 3.74 GB memory limit).

## Deliberate Differences from `spec.md`

1. **Integration test class naming (`QuoteControllerIntegrationTest`, `ScheduleServiceWriteIntegrationTest` vs `*IT`):** `backend/pom.xml` configures `maven-surefire-plugin` (`*Test.java`) with no Failsafe plugin; `*IT` tests would be skipped by `./mvnw verify`. Named `*IntegrationTest` matching `T-05` and `T-24`.
2. **Inactive product check (`ProductCatalog.ProductTerms.active`):** Spec §8 assumes `ProductCatalog` already throws 404 for inactive products, whereas `ProductCatalogImpl.loadProduct` only checks `findById`. Added `boolean active` to `ProductCatalog.ProductTerms` so `ScheduleService.preview` throws `404 Product` when `!terms.active()` without breaking future callers reading historical products.
3. **Database-backed menu integration after `T-06` rebase (`b99e9f6`):** `T-06` replaced `frontend/src/app/menu.tsx` and `menu.test.ts` with `sn_core.menu_item`, `appRoutes.ts`, `menuIcons.ts`, and `GET /api/me/menu`. As anticipated by spec §9 L272 (`"The menu_item row moves to Flyway when T-06 merges"`), `V11__T-09_loan_quote_permissions.sql` inserts the `emi-calculator` `menu_item` row (`loan.quote`), `appRoutes.ts` registers `/app/tools/emi-calculator`, `menuIcons.ts` registers `calculate`, and `frontend/e2e/T-09-emi-calculator.spec.ts` mocks `GET /api/me/menu`.

