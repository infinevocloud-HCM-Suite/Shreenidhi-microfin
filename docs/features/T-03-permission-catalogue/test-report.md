# Test Report — T-03

## 2026-12-08 — Developer build (branch head 21c385d)

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 88 tests, 0 failed, 0 errors, 0 skipped | 131s |

Log: `.claude/results/2026-12-08T09-34-25-934Z/be.log`

### Suites covered
- Unit (`U1–U7`): `DataScopeTest`, `AccessClaimsCodecTest`, `AccessAuthenticationsTest`, `ScopeFilterTest`,
  `DataScopesTest`, `PermissionCatalogueScannerTest`, `ScopeSpecificationsTest`
- ArchUnit (rules 5, 12): `ArchitectureTest` with negative fixtures `BadControllerRulesFixture`, `SecuredAnnotationFixture`
- Testcontainers MySQL 8.4 (`I1–I11`): `PermissionCatalogueConsistencyTest` (I1, I2), `PreAuthorizeRulesTest` (I3),
  `EndpointSecurityTest` (I4–I7), `GrantResolverIntegrationTest` (I8), `RequestIdentityRulesTest` (I9),
  `ScopeSpecificationsIntegrationTest` (I10), `InvalidPermissionStartupTest` (I11)
- Frontend / Playwright: N/A (no frontend change, spec §9)

## 2026-12-08 — Owner review fixes (side-branch review, no PR)

Fixed in the session: migration renamed V4 → V3 (no V3 existed; T-32 renumbers to V4); `SecurityConfig`
`authenticated()` deviation recorded in spec §7 / Assumption 3; I7 fixture now proves sort_order-then-code ordering;
I8(a) asserts every BUSINESS/BOTH catalogue code has ALL; ArchUnit rule for class-level `@PreAuthorize` role names
(+ `ClassLevelRoleFixture`); banned-name check recurses into nested request records; this report added.

| Suite | Result | Detail | Time |
|---|---|---|---|
| Harness check | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 89 tests, 0 failed, 0 errors, 0 skipped | 469s |

Log: `.claude/results/2026-12-08T09-48-31-226Z/be.log`
