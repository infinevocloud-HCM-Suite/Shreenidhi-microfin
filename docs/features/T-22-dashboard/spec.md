# T-22 — Dashboard: cards by permission, figures by scope

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | C. Business loans (C7 in `docs/order-of-work.md`) |
| Loan type | Both |
| Branch | `feature/T-22-dashboard` (from `develop`) |
| PR | [#141](https://github.com/infinevocloud-HCM-Suite/Shreenidhi-microfin/pull/141) (merged 2026-12-30, main `07fd476`) |
| Depends on | T-11 (MERGED), T-36 (MERGED); reads the figure rules built by T-26 (MERGED) and the scope helper `ReportScopeSupport`. Open question K1 (`docs/base/open-questions.md`): the target docs already fix the answer ("one dashboard, cards shown by permission, figures by data scope", features J3, order-of-work C7); no row in `docs/decisions.md` is needed |
| Approved by / date | Owner, 2026-12-29 |

## 1. Requirement

Today the legacy app has three dashboards: the business admin dashboard (portfolio, collection and field activity
with a period, agent and branch filter), the agent dashboard (today's work and this month for the agent's own
loans) and the group-loan dashboard (counts by status and amount totals). Which one a person sees is decided by
role name in the frontend. Managers of one branch see the admin layout with their branches; agents see a
different screen.

The new app has **one Home screen** (`/app/home`, the landing page already seeded by T-06). It shows the same
figures as cards in three sections. A section appears only when the caller holds its action; the figures in a
section are limited to the caller's data scope for that action (`ALL` / `BRANCH` / `OWN`). So an admin sees the
company, a branch manager the branch, and an agent the loans they hold, all on the same screen with the same
cards. The screen works for the active workspace (business or group) and reads the same figure rules as the
Reports (T-26), so a card and the report it links to never disagree.

Users: everyone who logs in (greeting and quick links), admins and accountants (all sections, scope `ALL`),
branch managers (`BRANCH`), field agents (`OWN`), tele-verifiers and approvers (pipeline section only).

## 2. Business rules

Money is `BigDecimal` scale 2 `HALF_UP`, read with `Money.scale`; percentages scale 1 `HALF_UP`. Nothing here
writes: the dashboard is read-only and never touches the ledger. Dates are IST (`AppTime`).

1. **One screen, three sections, three actions.** The Home screen (`home.view`, unchanged) shows a greeting and
   then up to three sections, each behind one new scoped action: **Portfolio** (`dashboard.portfolio.view`),
   **Collection** (`dashboard.collection.view`), **Pipeline** (`dashboard.pipeline.view`). The frontend asks only
   for the sections the caller may see (`useCan`); the backend checks the action on every endpoint regardless.
   A caller with `home.view` and none of the three sees the greeting, the workspace chip and the message "Your
   role has no dashboard figures" with the menu's landing links.
2. **Figures by scope.** Each endpoint resolves the caller's scope for *its own* action with
   `ReportScopeSupport.resolveLoanLevel(user, code, branchId, today)`: `ALL` = every branch of the workspace's
   loan type, `BRANCH` = the caller's branches, `OWN` = loans the caller holds today
   (`LoanOwnership.heldLoanIds(loanType, userId, today)`; the pipeline section uses `created_by = caller`
   instead, rule 11). A `branchId` outside a `BRANCH` scope → `403 SCOPE_NOT_ALLOWED`. A `BRANCH` scope with no
   branches, or an `OWN` scope holding nothing, returns every figure as `0` / `0.00` with `scopeEmpty: true`
   (the screen shows "No loans in your scope" instead of zeros).
3. **Workspace.** The loan type comes from the access token (`CurrentUser.loanType()`), never from a parameter.
   `BUSINESS` reads `sn_business`, `GROUP` reads `sn_group` (`ReportJdbc.schemaOf`). The same three queries run
   for both; only the schema and the application table name differ (rule 11).
4. **Period.** The Collection and Pipeline sections take `from` and `to` (ISO dates, inclusive). Both absent →
   today. One absent → `400 VALIDATION_FAILED`. `from > to`, `to > today`, or `to − from > 365 days` →
   `400 VALIDATION_FAILED` (`ReportFilterValidator.validateEfficiencyRange`, `MAX_SPAN_DAYS = 366`). The screen offers **Today** (default), **This month**
   (1st of the month to today) and **Custom**. The Portfolio section is a snapshot as of today and ignores the
   period.
5. **Branch filter.** `branchId` is optional and only narrows: `ALL` → that branch; `BRANCH` → that branch if it
   is one of the caller's, else 403; `OWN` → the caller's held loans in that branch. The picker is shown only
   when the caller can see more than one branch (`ALL`, or `BRANCH` with 2+ branches), as on the Reports screen.
6. **Portfolio figures (as of today, open loans).** "Open" = `loan_account.closed_on IS NULL` (status ACTIVE,
   OVERDUE or NPA). Figures, each from one SQL over `loan_account`, `loan_installment`, `loan_allocation`,
   `loan_receipt`, `loan_charge` (the T-26 rule "one rule per figure", `review/05-reports.md`):
   - `activeLoans` = count of open loans; `inTenure` = open with `end_date ≥ today`; `tenureOver` = open with
     `end_date < today`.
   - `fundsDeployed` = Σ `principal` of open loans.
   - `outstanding` = Σ over open loans of `GREATEST(0, Σ amount_due − Σ PRINCIPAL/INTEREST allocations with
     receipt_date ≤ today)`; `outstandingPrincipal` = Σ `principal_due` − Σ `PRINCIPAL` allocations (floored at 0, capped at `outstanding`);
     `outstandingInterest` = `outstanding − outstandingPrincipal` (floored at 0).
   - `overdueAmount` = Σ over open loans of unpaid `amount_due` with `due_date ≤ today` (the Daily Collection
     `overdue`); `overdueLoans` = count of open loans with `overdueAmount > 0`.
   - `penaltyDue` = Σ over open loans of PENALTY charge balances (`amount` − allocations to the charge, less
     WAIVER rows that reverse it), exactly the Loan Report `penaltyDue` of T-26.
7. **Collection figures (period [from, to]).**
   - `expected` = Σ `amount_due` of instalments with `due_date` in the period (all loans in scope, open or closed
     on the due date: the instalment was due).
   - `collected` = Σ `PRINCIPAL` + `INTEREST` allocations of receipts with `receipt_date` in the period;
     `penaltyCollected` = `PENALTY` allocations; `totalCollected` = all allocation kinds. Reversal receipts carry
     negative amounts and so reduce the sums (T-38), as in the Daily Collection summary.
   - `efficiencyPercent` = `EfficiencyCalculator.calculate(collected, expected)`: `null` when `expected = 0`
     (card shows "—"), capped at 100.0, scale 1.
   - `overdueAtEnd` = unpaid `amount_due` with `due_date ≤ to` as of `to` (allocations with `receipt_date ≤ to`),
     open loans only.
   - `loansDue` = loans with an instalment due in the period; `loansCollected` = of those, loans with an EMI
     allocation in the period; `loansPending` = `loansDue − loansCollected`. For **Today** these are the
     Collection screen's "due / collected / pending" counts (T-20 rule 8), so the two screens agree.
   - `receipts` = count of POSTED receipts in the period (reversals excluded: `reverses_receipt_id IS NULL`).
8. **Pipeline figures.** Snapshot cards: `pendingByStage[]` = applications with `status = 'IN_PROGRESS'` grouped
   by `current_stage`, one entry per stage of the workspace's loan type from `sn_core.stage` ordered by
   `sort_order` (business: APPLY, DOCUMENTS, TELE_VERIFICATION, FEE, SHOP_VERIFICATION, DISBURSEMENT; group has
   no SHOP_VERIFICATION), count `0` when none. Flow cards follow the period: `submitted` = applications with
   `applied_on` in the period; `rejected` = `status = 'REJECTED'` and `DATE(updated_at)` in the period;
   `disbursedCount` / `disbursedAmount` = rows of `{schema}.disbursement` with `disbursed_on` in the period,
   amount Σ `disbursed_amount`.
9. **Nothing is cached or stored.** Every call computes from the tables inside one `ReportJdbc` snapshot
   (read-only, `REPEATABLE READ`, report pool when configured). `cached_outstanding` is never read (database.md).
10. **No download-log row.** Viewing the dashboard is not a report view; `report_download_log` is not written.
11. **Scope predicates.** Portfolio and Collection: `ResolvedScope.loanPredicate("la", params)` (branch IN and,
    for `OWN`, `la.id IN heldLoanIds`). Pipeline: branch IN on `a.branch_id`; for `OWN`,
    `a.created_by = :userId` (legacy R-06: an agent sees the applications they created); disbursements join the
    application (`d.application_id = a.id`) so the same predicate applies. Business table
    `sn_business.loan_application`, group table `sn_group.member_loan_application`.
12. **Go-live date is ignored.** Figures cover all history including migrated loans (owner decision K3, T-26);
    there is no "Not tracked" state.
13. **Links.** A card links to the screen that explains it only when the caller holds that screen's action:
    Portfolio → `/app/loans` (`loan.account.view`; overdue cards add `?status=OVERDUE,NPA`), Collection →
    `/app/collection` (`collection.view`), penalty due → `/app/reports?tab=overdue-emi`
    (`report.overdue_emi.view`). Pipeline cards have no link until T-19 ships the Loan Pipeline screen.
14. **Errors.** The three sections load independently; one failing shows an inline error with Retry in that
    section while the others render. A `403` on a section (role changed since login) hides the section.

## 3. Legacy behaviour (reference)

Paths: `BM` = `be-main/src/main/java/sreenidhi/microfinanceSystem`, `FM` = `fe-main/src`.

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Admin dashboard guarded by role names ADMIN, APPROVAL_MANAGER, TELE_MANAGER, MANAGER; agent dashboard by AGENT | `BM/controller/AdminDashboardController.java:36`, `BM/controller/AgentDashboardController.java:30` | Changed: actions with data scope (rule 1, D2) |
| 2 | Scope: Admin every branch or one chosen; managers their own branches (403 outside); agent only the applications they created; anyone else 403 | `BM/serviceimpl/dashboard/DashboardScope.java:18-27,153-183` | Yes, as `ALL` / `BRANCH` / `OWN` (rules 2, 11) |
| 3 | No period = today; `tillDate=true` = all time from 2000-01-01; `from` and `to` both required otherwise; `from ≤ to`; `to` not in the future | `DashboardScope.java:34,137-151` | Partly: today default, both-or-none, bounds kept; `tillDate` replaced by presets and a 366-day cap (rule 4, D10) |
| 4 | Portfolio snapshot as of `min(to, today)`, ACTIVE schedules only; in tenure = `loanEndDate ≥ asOf`, else tenure over | `BM/serviceimpl/dashboard/AdminDashboardServiceImpl.java:93-94,135-141` | Yes, as of today only (rule 6) |
| 5 | Outstanding = total − EMI paid, floored at 0; principal part by proportion `outstanding × disbursed ÷ total` | `AdminDashboardServiceImpl.java:142-158` | Changed: principal and interest from the instalment rows and allocation kinds (rule 6, D7) |
| 6 | Overdue amount and overdue-customer count from the due calculator; penalty due = outstanding penalties grouped by loan | `AdminDashboardServiceImpl.java:160-166,334-350` | Yes, from the T-26 figure rules (rule 6) |
| 7 | Collection group = the Agent Efficiency total row (or the chosen agent's row) for the period: expected, collected, efficiency, missed count / amount, penalty collected | `AdminDashboardServiceImpl.java:185-216` | Partly: expected, collected, efficiency, penalty collected (rule 7); missed count stays on the Agent Efficiency report (D4) |
| 8 | Field activity today: loans with EMI due today, done = a `PAYMENT_ADDED` today; tele / shop done = verification records dated today, pending = applications at the stage | `AdminDashboardServiceImpl.java:222-262` | Partly: due / collected / pending loan counts (rule 7); verification "done today" dropped (D6) |
| 9 | Pending cards are a snapshot by stage and status; flow cards (submitted, disbursed + amount, rejected) follow the period; rejected = status contains "rejected" or "failed", counted by `updatedAt` | `BM/service/impl/LoanApplicationServiceImpl.java:322-330,362-399` | Yes (rule 8); rejected = `status = 'REJECTED'` by `updated_at` |
| 10 | Disbursed amount summed as `BigDecimal` then converted to `Double` for the DTO | `LoanApplicationServiceImpl.java:397-398`, `BM/dto/LoanSummaryDTO.java:18` | Changed: `BigDecimal` end to end (rule 2 of CLAUDE.md, D9) |
| 11 | Agent dashboard "today": loans allocated to the agent today (temporary cover wins), ACTIVE only; customers to visit, expected, collected (credited to the agent), not yet collected, efficiency | `BM/serviceimpl/dashboard/AgentDashboardServiceImpl.java:112-184` | Yes, as the Collection section with `OWN` scope (rules 2, 7) |
| 12 | Agent "this month": Agent Efficiency from `max(1st of month, go-live)` to today; `notTracked` before go-live | `AgentDashboardServiceImpl.java:191-208` | Partly: "This month" preset; go-live clipping dropped (rule 12, D5) |
| 13 | Efficiency % scale 1, capped at 100 | `BM/dto/dashboard/AgentDashboardDTO.java:8`, `AdminDashboardServiceImpl.java:369-371` | Yes, through `EfficiencyCalculator` (rule 7) |
| 14 | Group dashboard: `roleName` and `loanType` come from request parameters; filters state / region / branch / centre / member and dates | `BM/controller/groupLoans/DashboardController.java:17-36` | Changed: identity and workspace from the token; branch filter only (D3, D11) |
| 15 | Group KPIs: applied / completed / active / closed / foreclosed / rejected counts, Σ loan amount, Σ interest, Σ disbursed, Σ collected, Σ (EMI − paid) | `BM/repository/groupLoans/DashboardKpiRepository.java:48-94` | Changed: the same portfolio, collection and pipeline cards as business, read from `sn_group` (rule 3, D11) |
| 16 | Business admin cards: 8 count cards (submitted, 5 pending stages, disbursed, rejected), total disbursed amount; pending cards labelled "(now)", flow cards follow the filter | `FM/pages/Dashboard.jsx:66-79,533-535` | Yes, as the Pipeline section (rule 8) |
| 17 | Agent cards: Customers to visit, Expected, Collected, Not yet collected, Efficiency %; month: Expected, Collected, Efficiency %, Overdue; "Open Agent Collection" button | `FM/pages/AgentDashboard.jsx:376-412` | Yes, as the Collection section with a link to `/app/collection` (rules 7, 13) |
| 18 | Group cards: 6 status counts and 5 amount totals | `FM/GroupLoanComponents/GL_Dashboard.jsx:42-57` | Changed (D11) |
| 19 | Which dashboard opens is decided by role name and loan type in the frontend | `FM/components/Auth/AutoDashboardRedirect.jsx:14` | Changed: one screen, sections by action (D1) |

## 4. Differs from legacy

| # | Legacy | New | Why (issue / decision) |
|---|---|---|---|
| D1 | Three dashboards (business admin, agent, group), chosen by role name in the client | One Home screen; sections appear by action, figures by data scope | Features J3, order-of-work C7, open question K1 suggestion |
| D2 | `hasAnyRole(...)` with role names in code; a "manager" counted as approval manager (G-34) | Three scoped actions seeded by Flyway; roles are configured on the Roles screen | CLAUDE.md rule 5 |
| D3 | Group endpoint reads `roleName` and `loanType` from request parameters | Workspace and identity from the access token | CLAUDE.md rule 4 |
| D4 | Agent filter (a user or "Unassigned") and missed count / amount on the admin dashboard | Dropped: per-agent figures and missed instalments live on the Agent Efficiency report (T-26) | Keep the dashboard to cards; one place per figure |
| D5 | Month figures clipped to the go-live date; "Not tracked" before it | All history, migrated loans included | Owner decision K3 (T-26) |
| D6 | Tele / shop verifications done today, from verification-record tables | Not shown; pending-by-stage covers the pipeline. Per-stage daily activity comes with the Loan Pipeline screen (T-19) | Stage history belongs to T-47 / T-19; no verification-record table in the new schema |
| D7 | Outstanding principal by proportion of disbursed to total | Principal and interest from `principal_due` / `interest_due` less the allocation kinds | The ledger records the split; no estimate needed |
| D8 | "Collections done" from `PAYMENT_ADDED` transactions | From receipts and allocations in the period, reversals negative | Single money write path (T-08, T-38) |
| D9 | Disbursed amount as `Double` in the DTO | `BigDecimal` scale 2 | CLAUDE.md rule 2 |
| D10 | `tillDate` = all time since 2000-01-01 | Presets Today / This month / Custom, span ≤ 366 days | Bounded query cost; all-time totals are the Loan Report's job |
| D11 | Group dashboard: status counts and interest total, filters down to member | The same three sections for both workspaces; branch filter only | One screen for both loan types (decision 4, architecture 9); member-level figures are on the member profile (T-41) |
| D12 | Admin dashboard also loads an applications table and dialogs | Cards only; lists are on their own screens | Scope of the ticket |

## 5. Database

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| `sn_core.permission` | New rows | `dashboard.portfolio.view`, `dashboard.collection.view`, `dashboard.pipeline.view` (kind `SCREEN`, parent `home.view`, loan type `BOTH`, `scope_applies = 1`, sort 11–13) |
| `sn_core.role_permission` | New rows | `ADMIN` granted the three with scope `ALL` |
| `sn_core.menu_item` | Unchanged | The `home` item (`/app/home`, `home.view`, phone bar allowed) already exists (V10) |

No table or column changes. Flyway number: the next free on `develop` at build time (`V37` at merge time;
re-check before building, T-14 is in flight).

```sql
-- backend/src/main/resources/db/migration/V37__T-22_dashboard_permissions.sql
-- T-22: three scoped dashboard actions under home.view, granted to ADMIN. created_by = 1 (system user, T-07).
SET @now = CURRENT_TIMESTAMP(3);
SET @home_view = (SELECT id FROM sn_core.permission WHERE code = 'home.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'SCREEN', @home_view, v.label, 'BOTH', v.sort_order, 1, @now, 1
  FROM (          SELECT 'dashboard.portfolio.view'  AS code, 'Home: portfolio cards (open loans, outstanding, overdue, penalty due)' AS label, 11 AS sort_order
        UNION ALL SELECT 'dashboard.collection.view',        'Home: collection cards (expected, collected, efficiency for a period)',       12
        UNION ALL SELECT 'dashboard.pipeline.view',          'Home: pipeline cards (applications by stage, submitted, disbursed, rejected)', 13
       ) v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission p WHERE p.code = v.code);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('dashboard.portfolio.view', 'dashboard.collection.view', 'dashboard.pipeline.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);
```

Action seeds (`sn_core.permission`, `role_permission`): as above. The Java side is `DashboardPermissions` in
`reports` with `@PermissionDef(parent = "home.view", kind = SCREEN, loanType = BOTH, scopeApplies = true)` for
each code; the catalogue test fails the build if the class and the migration differ (T-03).

Data from legacy: N/A — no new tables; the dashboard reads what T-45 / T-14 migrate.

## 6. Domain / DTOs

| Class | Package | New/Changed | Fields |
|---|---|---|---|
| `DashboardPermissions` | `reports` | New | `PORTFOLIO_VIEW`, `COLLECTION_VIEW`, `PIPELINE_VIEW` constants with `@PermissionDef` |
| `PortfolioCards` (record) | `reports.api` | New | `LocalDate asOf`, `boolean scopeEmpty`, `long activeLoans`, `long inTenure`, `long tenureOver`, `BigDecimal fundsDeployed`, `outstanding`, `outstandingPrincipal`, `outstandingInterest`, `overdueAmount`, `long overdueLoans`, `BigDecimal penaltyDue` |
| `CollectionCards` (record) | `reports.api` | New | `LocalDate from`, `to`, `boolean scopeEmpty`, `BigDecimal expected`, `collected`, `penaltyCollected`, `totalCollected`, `BigDecimal efficiencyPercent` (nullable), `BigDecimal overdueAtEnd`, `long loansDue`, `loansCollected`, `loansPending`, `long receipts` |
| `PipelineCards` (record) | `reports.api` | New | `LocalDate from`, `to`, `boolean scopeEmpty`, `List<StageCount> pendingByStage` (`stageCode`, `stageName`, `long count`), `long submitted`, `long disbursedCount`, `BigDecimal disbursedAmount`, `long rejected` |
| `DashboardController` | `reports.api` | New | three `GET` endpoints (§7) |
| `DashboardQueryService` | `reports.query` | New | `portfolio(user, branchId)`, `collection(user, from, to, branchId)`, `pipeline(user, from, to, branchId)`; uses `ReportScopeSupport`, `ReportJdbc`, `ReportFilterValidator`, `EfficiencyCalculator`, `FigureSql`, `StageReadService` (or a direct read of `sn_core.stage`) |
| `ReportFilterValidator` | `reports.query` | Changed | new `validatePeriod(from, to, today)`: both null → today, one null → 400 `VALIDATION_FAILED`, else delegates to `validateEfficiencyRange` (both-or-none, order, not future, `MAX_SPAN_DAYS = 366`) and reports the error as `VALIDATION_FAILED` |
| `DashboardPage`, `PortfolioSection`, `CollectionSection`, `PipelineSection`, `DashboardFilters`, `StatCard`, `dashboardApi.ts` | `frontend/src/features/dashboard/` | New | see §9 |
| `HomePage.tsx` | `frontend/src/features/core/home/` | Removed | replaced by `DashboardPage` at `/app/home`; `shell:home.*` i18n keys for the sample cards and ping button removed, greeting kept |

## 7. Endpoints

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| GET | `/api/dashboard/portfolio` | `dashboard.portfolio.view` | `branchId?` | `PortfolioCards` | 403 (no action or `SCOPE_NOT_ALLOWED`), 403 no workspace |
| GET | `/api/dashboard/collection` | `dashboard.collection.view` | `from?`, `to?` (ISO), `branchId?` | `CollectionCards` | 400 `VALIDATION_FAILED` (rule 4), 403 as above |
| GET | `/api/dashboard/pipeline` | `dashboard.pipeline.view` | `from?`, `to?`, `branchId?` | `PipelineCards` | 400 `VALIDATION_FAILED`, 403 as above |

Acting user and workspace come from the security context (`CurrentUsers.require()`), never from the payload.
All three are read-only `GET`s with no side effects.

## 8. Service logic

All three methods run inside `reportJdbc.inSnapshot(...)` and return within one read-only transaction.

**`portfolio(user, branchId)`**
1. `loanType = ReportScopeSupport.requireWorkspace(user)`; `today = AppTime.today()`.
2. `scope = reportScopeSupport.resolveLoanLevel(user, PORTFOLIO_VIEW, branchId, today)`; if `scope.empty()` →
   zeros with `scopeEmpty = true`.
3. One SQL (same CTE shape as `DailyCollectionReportService.computeSummary`, `asOf = today`, `loanWhere =
   "la.closed_on IS NULL" + scope.loanPredicate("la")`): `base_loans`, `inst_paid` (allocations by instalment
   split into `paid_principal` and `paid_interest`), `inst_by_loan` (Σ `amount_due`, Σ `principal_due`, Σ paid,
   overdue = unpaid with `due_date ≤ today`), `penalty_by_loan` (PENALTY charge balances as the Loan Report).
   Final select: counts and sums per the rule-6 definitions; `in_tenure` = `end_date >= today`.
4. Map with `Money.scale`; `outstandingInterest = max(0, outstanding − outstandingPrincipal)`.

**`collection(user, from, to, branchId)`**
1. Resolve `(from, to)` with `ReportFilterValidator.validateEfficiencyRange(from, to, today)` (both null → today).
2. Scope as above with `COLLECTION_VIEW`, `asOf = today` (OWN = loans held today, as the Collection screen).
3. One SQL: `base_loans` (scope only, open or closed), `due_in_period` (instalments with `due_date BETWEEN :from
   AND :to`: Σ `amount_due`, distinct loan ids), `paid_in_period` (allocations joined to receipts with
   `receipt_date BETWEEN :from AND :to`, grouped by kind; distinct loans with EMI kinds; count of receipts with
   `reverses_receipt_id IS NULL`), `overdue_at_end` (unpaid `amount_due` with `due_date ≤ :to` using allocations
   with `receipt_date ≤ :to`, loans with `closed_on IS NULL OR closed_on > :to`).
4. `efficiencyPercent = EfficiencyCalculator.calculate(collected, expected)`; counts per rule 7.

**`pipeline(user, from, to, branchId)`**
1. Period as above. `loanType` decides the table: `sn_business.loan_application` or
   `sn_group.member_loan_application` (alias `a`); `ScopeFilter scope = DataScopes.filter(PIPELINE_VIEW)`.
2. Predicate: `BRANCH` → `a.branch_id IN (:branches)` (empty set → `scopeEmpty`); `OWN` → `a.created_by =
   :userId`; `ALL` → none; plus `a.branch_id = :branchId` when given and allowed (`scope.allowsBranch`, else
   403 `SCOPE_NOT_ALLOWED`).
3. Stages: `SELECT code, name FROM sn_core.stage WHERE loan_type = :lt ORDER BY sort_order`.
4. Three small SQLs: pending `GROUP BY current_stage WHERE status = 'IN_PROGRESS'`; submitted / rejected counts
   over the period; disbursed `SELECT COUNT(*), COALESCE(SUM(d.disbursed_amount), 0) FROM {schema}.disbursement
   d JOIN {schema}.<application table> a ON a.id = d.application_id WHERE d.disbursed_on BETWEEN :from AND :to`
   + predicate.
5. Fill `pendingByStage` for every stage of the loan type, `0` where no row.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/dashboard/DashboardPage.tsx` (replaces `features/core/home/HomePage.tsx`), `DashboardFilters.tsx` (period preset + custom dates, branch picker), `PortfolioSection.tsx`, `CollectionSection.tsx`, `PipelineSection.tsx`, `StatCard.tsx` (label, value, optional sub-line, optional link, `data-testid`), `dashboardApi.ts` (three calls, typed responses) |
| Route + required action | `/app/home`, `home.view` (unchanged in `appRoutes.ts`; `routes.tsx` maps `/app/home` to `DashboardPage`). Sections rendered only when `useCan('dashboard.<section>.view')` |
| Menu entry | `home` (V10, label `menu.home` "Home", phone bar allowed, landing fallback) — unchanged |
| Replaces legacy screens | `FM/pages/Dashboard.jsx`, `FM/pages/AgentDashboard.jsx`, `FM/GroupLoanComponents/GL_Dashboard.jsx`, `FM/components/Auth/AutoDashboardRedirect.jsx` |
| Layout | Header: greeting (`shell:home.greeting`), workspace chip, "as of dd-MM-yyyy HH:mm" and a Refresh button. Filter row (only if Collection or Pipeline section is visible): preset toggle Today / This month / Custom (two `DatePicker`s, `dd-MM-yyyy`), branch select when rule 5 applies; filters kept in the URL (`?period=today\|month\|custom&from=&to=&branchId=`) through the shared `FilterBar` helpers. Sections in order Portfolio, Collection, Pipeline, each a titled card grid: desktop 4 per row, tablet 2, phone 2 (compact `StatCard`, 44 px touch targets). Pipeline "pending" cards carry the sub-line "now"; flow cards carry the period |
| Portfolio cards | Open loans (sub: in tenure / tenure over), Funds deployed, Outstanding (sub: principal / interest), Overdue amount (sub: n loans), Penalty due |
| Collection cards | Expected, Collected (sub: penalty + other), Efficiency % ("—" when no expected), Overdue at end of period, Loans due / collected / pending (one card with three numbers), Receipts |
| Pipeline cards | One per stage of the loan type ("Pending <stage name>"), Submitted, Disbursed (count, sub: amount), Rejected |
| States | Per-section skeleton while loading; inline error with Retry; `scopeEmpty` → "No loans in your scope" (Portfolio / Collection) or "No applications in your scope" (Pipeline); no section allowed → "Your role has no dashboard figures" |
| Formats | `formatMoney` (Indian grouping, paise only when non-zero) and `formatDate` from `shared/format`; counts plain |
| i18n | new namespace `dashboard` (en; Kannada keys as the project's i18n convention) |

## 10. Edge cases

- Caller with `home.view` only: greeting, no filters, no section calls, message with landing links.
- Section action held at `OWN` by a user holding no loan today: `scopeEmpty: true`, "No loans in your scope";
  the Pipeline section still counts applications they created.
- `BRANCH` scope with no branch link: `scopeEmpty: true` on all three.
- `branchId` of another branch under `BRANCH`: 403 `SCOPE_NOT_ALLOWED`; the picker never offers it, so the
  screen only meets this through a hand-edited URL and shows the section error.
- Group workspace before T-42 / T-43: `OWN` scope is empty (`LoanOwnership` has no group provider), pipeline
  reads `member_loan_application` (no rows until T-43). No error.
- A loan closed inside the period: counted in `expected` and `collected` for the days it was due or paid;
  excluded from `overdueAtEnd` when `closed_on ≤ to`.
- Reversal in the period of a receipt from before the period: `collected` goes down (negative allocation rows),
  matching the Daily Collection and Collection screen figures.
- `from = to = today` with the "Today" preset gives the same `loansDue / loansCollected / loansPending` as
  `GET /api/collection/summary` for the same scope (integration test I9).
- Period of 366 days exactly is allowed; 367 → 400.
- Both workspaces: switching workspace reloads the menu and the dashboard reads the new loan type (the page keys
  its queries on `auth.workspace`).
- The replaced placeholder's "Check connection" button and sample formatter cards go; the T-00 Playwright spec
  P6–P8 asserted on the placeholder's `sample-amount` / `sample-date` / `ping-button`; they now assert the same
  formatting, 401 and 403 invariants on `DashboardPage` (owner approved, review 2026-12-30).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `ReportFilterValidatorTest.validatePeriod` | null/null → today/today; one null → 400; `from > to` → 400; `to` tomorrow → 400; span 366 ok, 367 → 400 |
| U2 | `DashboardPermissionsCatalogueTest` (existing catalogue test picks up the new class) | codes, parent `home.view`, `scopeApplies` match V37 |
| U3 | `EfficiencyCalculatorTest` (existing) | `expected = 0` → null; cap 100.0 (covers the dashboard use) |

**Backend integration (Testcontainers)**: `reports/DashboardIntegrationTest.java`, seeded as
`ReportQueryIntegrationTest` (branches, users with claims, business loans with instalments, receipts,
allocations, charges, an `agent_loan_assignment`, business applications via `TestBusinessApplications`,
a disbursement row).
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | `GET /api/dashboard/portfolio` | user without `dashboard.portfolio.view` | 403 |
| I2 | `GET /api/dashboard/collection` | user without `dashboard.collection.view` | 403 |
| I3 | `GET /api/dashboard/pipeline` | user without `dashboard.pipeline.view` | 403 |
| I4 | portfolio | ADMIN `ALL`, 3 open loans (one with overdue instalment, one with a penalty charge partly paid), 1 closed | `activeLoans 3`, `fundsDeployed` Σ principal of 3, `outstanding` and `outstandingPrincipal` equal the hand-computed sums, `overdueAmount` and `overdueLoans 1`, `penaltyDue` = charge − allocation; closed loan excluded |
| I5 | portfolio | `BRANCH` user linked to branch A only; loans in A and B | figures of A only; `branchId = B` → 403 `SCOPE_NOT_ALLOWED` |
| I6 | portfolio | `BRANCH` user with no branch link | all zero, `scopeEmpty true` |
| I7 | portfolio | `OWN` agent holding one loan today (assignment), another ended yesterday | figures of the one held loan |
| I8 | collection `from = to = today` | ADMIN; instalments due today on 2 loans, one paid in full today, one receipt reversed today | `expected` Σ due, `collected` = paid − reversed, `loansDue 2`, `loansCollected 1`, `loansPending 1`, `receipts 1`, `efficiencyPercent` = `calculate(collected, expected)` |
| I9 | collection today vs `GET /api/collection/summary` | same ADMIN | `loansDue / loansCollected / loansPending` equal `loansDueCount / loansCollectedTodayCount / loansPendingCount` |
| I10 | collection `from = 1st, to = today` | ADMIN | month figures equal `monthExpected` / `monthCollected` of `GET /api/reports/daily-collection?asOf=today` |
| I11 | collection with no instalment due in period | ADMIN | `expected 0.00`, `efficiencyPercent null` |
| I12 | collection validation | ADMIN | `from` only → 400; `to` = tomorrow → 400; span 367 → 400; span 366 → 200 |
| I13 | pipeline today | ADMIN; applications at DOCUMENTS (2), FEE (1), one REJECTED today, one DISBURSED with a `disbursement` row today | `pendingByStage` lists 6 business stages in order with counts 0/2/0/1/0/0, `submitted` = applied today, `rejected 1`, `disbursedCount 1`, `disbursedAmount` = the row |
| I14 | pipeline | `OWN` user who created one application; another user's application in the same branch | only own counted |
| I15 | pipeline | `BRANCH` user of branch A | applications of A only; `branchId = B` → 403 |
| I16 | all three | user with `GROUP` workspace (claims), `sn_group` loan seeded via `GroupLoanAccountRepository` | reads `sn_group`: `activeLoans 1`; pipeline lists 5 group stages (no SHOP_VERIFICATION) |
| I17 | all three | ADMIN | no row written to `report_download_log`; `ReportJdbc` used (snapshot) |
| I18 | `EndpointSecurityTest` (existing) | — | the three endpoints appear with their `@PreAuthorize` codes |

**Playwright (`frontend/e2e/T-22-dashboard.spec.ts`)**, API mocked as the other specs:
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | actions `home.view` only | open `/app/home` | greeting, "Your role has no dashboard figures", no `/api/dashboard/*` request |
| P2 | all three actions | open `/app/home` | three sections; portfolio values formatted (`₹1,00,000`), efficiency `—` when null, pending cards sub-line "now" |
| P3 | `home.view` + `dashboard.collection.view` | open | only Collection section and filters; preset "Today" default; "This month" changes the request `from` to the 1st; Custom shows date pickers; URL carries `period` |
| P4 | all, `ALL` scope with 2 branches in the branch list | pick a branch | every section request carries `branchId`; filter kept after reload |
| P5 | all, mocked `scopeEmpty: true` | open | "No loans in your scope" in Portfolio and Collection, "No applications in your scope" in Pipeline |
| P6 | all, portfolio mock returns 500 then 200 | open, Retry | section error with Retry, other sections rendered; Retry loads the cards |
| P7 | all + `loan.account.view`, `collection.view` | click Overdue card / Collection section link | navigates to `/app/loans?status=OVERDUE,NPA` and `/app/collection`; without those actions the cards are plain |
| P8 | all, phone viewport (390 px) | open | two cards per row, filters in the drawer, bottom bar shows Home |

**Manual** (only what can't be automated)
| ID | Steps | Expected |
|---|---|---|
| M1 | After T-45 migration on the review database, compare Portfolio "Outstanding" and "Overdue" with the Loan Report totals as of today | Equal to the paise |

## 12. Rollback

Code: revert the PR. DB (Flyway has no undo):
```sql
DELETE rp FROM sn_core.role_permission rp JOIN sn_core.permission p ON p.id = rp.permission_id
 WHERE p.code IN ('dashboard.portfolio.view', 'dashboard.collection.view', 'dashboard.pipeline.view');
DELETE FROM sn_core.permission
 WHERE code IN ('dashboard.portfolio.view', 'dashboard.collection.view', 'dashboard.pipeline.view');
```
Data impact: none (read-only feature). Roles that were granted the codes on the Roles screen lose them with the
rows; the Home screen falls back to the greeting.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md` (permission rows, V37)  - [ ] `docs/base/api.md` (three endpoints)  - [ ] `docs/base/screens.md` (Home row: replace the placeholder entry)
- [ ] `docs/architecture.md` (section 10 Reports: dashboard endpoints in `reports`; no structure change)  - [ ] `docs/KNOWN_GAPS.md`
- [ ] `docs/base/features.md` J3 → T-22 built; `docs/base/open-questions.md` K1 → answered by this spec

## 14. Assumptions

1. Open question K1 is treated as answered by the target docs (features J3, order-of-work C7: "cards by
   permission, figures by scope"); no new row in `decisions.md`.
2. The Home screen keeps `home.view`, the `home` menu item and the `/app/home` route; the three new codes are
   children of `home.view` so the Roles screen tree shows them under Home. `DashboardPermissions` lives in the
   `reports` module because the dashboard reads all three schemas (architecture 4).
3. The dashboard reuses T-26's figure definitions by sharing SQL fragments (`FigureSql`) and the CTE shape of
   `computeSummary`; the builder may extract a package-private helper from `DailyCollectionReportService`
   rather than copy the text, as long as the Daily Collection figures do not change (I10 guards this).
4. "Pending" applications are `status = 'IN_PROGRESS'` whatever the `stage_status` (`PENDING` or `SENT_BACK`);
   a sent-back application is still waiting at that stage.
5. `rejected` counts `status = 'REJECTED'` by `updated_at`, as legacy did; T-47's stage history is not read.
6. The migration number is `V37`: `V34` (T-42), `V35` (T-55) and `V36` (T-56) reached `develop` while T-22 was in review, so the file was renumbered from `V34` at merge time.
7. Rule 4 is `ReportFilterValidator.validatePeriod`, a thin wrapper over `validateEfficiencyRange` (T-26,
   `MAX_SPAN_DAYS = 366`) that adds the dashboard defaults (null / null → today) and the `VALIDATION_FAILED` code.
8. Agents normally hold `dashboard.collection.view` at `OWN` and `dashboard.pipeline.view` at `OWN`; whether they
   also get `dashboard.portfolio.view` is a role decision on the Roles screen, not in code.

## 15. Open questions

Decided by the owner on approval (2026-12-29): the suggestion under each question is the answer.

1. **Portfolio for agents.** Should the default agent role see the Portfolio section at `OWN` (their held loans'
   outstanding and overdue)? Suggestion: yes, it is the legacy "customers to visit" view in money terms; roles
   are seeded by the owner on the Roles screen, so this only affects the recommendation in the release notes.
2. **Period cap.** 366 days (one year) as the longest custom period, or 92 days to keep the query cheap on the
   production dataset? Suggestion: 366; the SQL is one pass over instalments and allocations in the period.
3. **Pipeline links.** When T-19 ships, the pending-stage cards should link to the matching pipeline tab. Add
   that in T-19 (one line in `PipelineSection`), or leave the cards unlinked? Suggestion: T-19 adds it.
4. **Rejected by `updated_at`.** Acceptable, or should "rejected in period" use the stage-history row that set
   `FAILED / REJECTED` (T-47) for an exact date? Suggestion: `updated_at` now (as legacy), stage history when
   T-19 exposes it.
