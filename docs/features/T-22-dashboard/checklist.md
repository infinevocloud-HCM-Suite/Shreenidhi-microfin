# T-22 Implementation Checklist

Branch: `feature/T-22-dashboard` (from `origin/develop` `2c64194`)
Spec: `docs/features/T-22-dashboard/spec.md` (`APPROVED`, Owner 2026-12-29)

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| Rule 1: `DashboardPermissions` 3 codes (`dashboard.portfolio.view`, `dashboard.collection.view`, `dashboard.pipeline.view`), `SCREEN`, parent `home.view`, `BOTH`, `scopeApplies = true`, sort 11–13; frontend checks `useCan`, backend `@PreAuthorize`; `home.view`-only shows greeting & message | spec.md:36-41 | pending | pending | no |
| Rule 2: Scope resolved per action via `ReportScopeSupport.resolveLoanLevel(user, code, branchId, today)` (Pipeline uses `created_by = caller` for `OWN`); foreign `branchId` → `403 SCOPE_NOT_ALLOWED`; empty `BRANCH`/`OWN` → zeros + `scopeEmpty: true` | spec.md:42-48 | pending | pending | no |
| Rule 3: Active workspace `CurrentUser.loanType()` (`BUSINESS` → `sn_business`, `GROUP` → `sn_group`) via `ReportJdbc.schemaOf` | spec.md:49-51 | pending | pending | no |
| Rule 4: Collection/Pipeline period `from`/`to` (both absent → today; one absent → `400`; `from > to` / `to > today` / span > 366d → `400`) via `ReportFilterValidator.validateEfficiencyRange`; Portfolio ignores period | spec.md:52-56 | pending | pending | no |
| Rule 5: Optional `branchId` narrows; picker shown only for `ALL` or `BRANCH` with 2+ branches | spec.md:57-59 | pending | pending | no |
| Rule 6: Portfolio figures (open loans `closed_on IS NULL`): `activeLoans`, `inTenure`, `tenureOver`, `fundsDeployed`, `outstanding`, `outstandingPrincipal`, `outstandingInterest`, `overdueAmount`, `overdueLoans`, `penaltyDue` | spec.md:60-71 | pending | pending | no |
| Rule 7: Collection figures (period `[from, to]`): `expected`, `collected`, `penaltyCollected`, `totalCollected` (reversals negative), `efficiencyPercent` (`EfficiencyCalculator`), `overdueAtEnd` (open as of `to`), `loansDue`, `loansCollected`, `loansPending`, `receipts` (excl. reversals) | spec.md:72-84 | pending | pending | no |
| Rule 8: Pipeline figures: `pendingByStage[]` (`IN_PROGRESS`, all workspace stages from `sn_core.stage` ordered by `sort_order`), period flow `submitted`, `rejected` (`DATE(updated_at)`), `disbursedCount`, `disbursedAmount` (`{schema}.disbursement`) | spec.md:85-91 | pending | pending | no |
| Rule 9: Every call runs inside `reportJdbc.inSnapshot(...)` (read-only, no `cached_outstanding`) | spec.md:92-93 | pending | pending | no |
| Rule 10: No `report_download_log` row written by dashboard calls | spec.md:94 | pending | pending | no |
| Rule 11: Scope predicates (`ResolvedScope.loanPredicate` for Portfolio/Collection; `branch_id` / `created_by` for Pipeline on `loan_application` / `member_loan_application` + `disbursement` join) | spec.md:95-99 | pending | pending | no |
| Rule 12: Go-live date ignored (all history including migrated loans) | spec.md:100-101 | pending | pending | no |
| Rule 13: Card links gated by action (`loan.account.view` → `/app/loans` / `?status=OVERDUE,NPA`; `collection.view` → `/app/collection`; `report.overdue_emi.view` → `/app/reports?tab=overdue-emi`; Pipeline unlinked) | spec.md:102-105 | pending | pending | no |
| Rule 14: Independent section loading/Retry inline errors; `403` hides section | spec.md:106-107 | pending | pending | no |
| §5 Migration (`V33__T-22_dashboard_permissions.sql`, next free after `V32`): seed 3 permissions + `ADMIN` `ALL` grants | spec.md:166-195 | pending | pending | no |
| §6 Domain & DTOs: `DashboardPermissions`, `PortfolioCards`, `CollectionCards`, `PipelineCards`, `DashboardQueryService`, `DashboardController` | spec.md:201-214 | pending | pending | no |
| §7 Endpoints: `GET /api/dashboard/portfolio`, `GET /api/dashboard/collection`, `GET /api/dashboard/pipeline` with `@PreAuthorize` | spec.md:216-225 | pending | pending | no |
| §9 Frontend: `DashboardPage` (replaces `HomePage`), `DashboardFilters` (Today/This month/Custom + URL query + branch), `PortfolioSection`, `CollectionSection`, `PipelineSection`, `StatCard`, `dashboardApi`, `en/kn` `dashboard.json`, cleanup `shell:home.*` placeholder keys | spec.md:256-277 | pending | pending | no |
| `U1` (`ReportFilterValidationTest.validatePeriod` / `DashboardFilter`): null/null → today, 1 null → 400, reversed/future → 400, span 366 ok / 367 → 400 | spec.md:301 | pending | pending | no |
| `U2` (`PermissionCatalogueConsistencyTest`): `DashboardPermissions` codes, parent `home.view`, `scopeApplies`, sort order match `V33` | spec.md:302 | pending | pending | no |
| `U3` (`EfficiencyTest`): `expected=0` → null, cap `100.0` | spec.md:303 | pending | pending | no |
| `I1`–`I3`: `403` when missing `dashboard.portfolio.view` / `dashboard.collection.view` / `dashboard.pipeline.view` | spec.md:311-313 | pending | pending | no |
| `I4`–`I7`: Portfolio `ALL` open vs closed + partial penalty, `BRANCH` + foreign branch `403`, `BRANCH` empty `scopeEmpty: true`, `OWN` held-today vs ended-yesterday | spec.md:314-317 | pending | pending | no |
| `I8`–`I12`: Collection `today` (`loansDue 2`, `loansCollected 1`, `loansPending 1`, `receipts 1`, reversal subtracted), `I9` parity with `/api/collection/summary`, `I10` month parity with `/api/reports/daily-collection`, `I11` zero expected → `efficiencyPercent: null`, `I12` validation `400`/`200` | spec.md:318-322 | pending | pending | no |
| `I13`–`I15`: Pipeline `today` (6 business stages in order, `submitted`, `rejected`, `disbursedCount`/`disbursedAmount`), `OWN` (`created_by`), `BRANCH` + foreign `403` | spec.md:323-325 | pending | pending | no |
| `I16`–`I18`: `GROUP` workspace (`sn_group` loan + 5 group stages), no `report_download_log` row + `ReportJdbc` used, `EndpointSecurityTest` covers all 3 routes | spec.md:326-328 | pending | pending | no |
| `P1`–`P8` (`frontend/e2e/T-22-dashboard.spec.ts`): `home.view`-only, all 3 sections + formatting + "now" sub-line, Collection presets + URL, branch picker persistence, `scopeEmpty` messages, Retry on 500, gated card links, phone viewport (390px) | spec.md:332-341 | pending | pending | no |

