# T-55 — Period Due List Checklist

Spec: [spec.md](spec.md) (`Status: APPROVED`, `Owner, 2026-12-29`)

| item | spec line | code file:line | test file:line | done |
|---|---|---|---|---|
| **Rule 1:** Permission `report.period_due.view` (`SCREEN`, parent `report.view`, `BOTH`, `sort_order=709`, `scope_applies=1`) & `report.export` for export; workspace required (`403 FORBIDDEN`) | spec §2.1 | | | [ ] |
| **Rule 2:** Scope `ALL` / `BRANCH` (out-of-scope `branchId` → `403 SCOPE_NOT_ALLOWED`, empty → zero rows) / `OWN` (held loans as of `today`, other `agentId` → `403 SCOPE_NOT_ALLOWED`, empty → zero rows) | spec §2.2 | | | [ ] |
| **Rule 3:** Date range defaults `[today, today+6]`; future dates allowed; `from <= to`; inclusive span `<= 366` days; else `400 INVALID_FILTER` | spec §2.3 | | | [ ] |
| **Rule 4:** `loan_installment` joined to `loan_account` where `due_date BETWEEN :from AND :to` and `la.status IN ('ACTIVE','OVERDUE','NPA')`; live cache balances (`principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balanceDue = GREATEST(0, amount_due - paid_amount)`) | spec §2.4 | | | [ ] |
| **Rule 5:** Status filter `ALL` \| `UNPAID` \| `OVERDUE` \| `PAID` (invalid → `400 INVALID_FILTER`); derived row status (`PAID` / `OVERDUE` / `PARTLY_PAID` / `PENDING`) | spec §2.5 | | | [ ] |
| **Rule 6:** Optional filters `branchId`, `agentId` (holder as of `today`), `q` (min 2 chars after trim, else `400 INVALID_FILTER`; loan number or borrower name/phone in active schema) | spec §2.6 | | | [ ] |
| **Rule 7:** Ordering `i.due_date ASC, la.loan_number ASC, i.seq_no ASC`; `page >= 0` (default `0`), `1 <= size <= 100` (default `20`) | spec §2.7 | | | [ ] |
| **Rule 8:** Totals across all matching rows (not just current page): `instalments`, distinct `loans`, `principalDue`, `interestDue`, `amountDue`, `paidAmount`, `balanceDue` (scale 2, `HALF_UP`) | spec §2.8 | | | [ ] |
| **Rule 9:** Export `XLSX` / `PDF` via `ReportExporter` (branded letterhead, `CellSanitizer`, chunks of 500, cap 5,000 → `EXPORT_LIMIT_EXCEEDED`, slug `period-due`, totals footer) | spec §2.9 | | | [ ] |
| **Rule 10:** `DownloadLogPort.record` with `reportCode = 'PERIOD_DUE'`; `SCREEN` on `page == 0` only; `XLSX`/`PDF` on every export; stores `branchId`, `rowCount`, filters | spec §2.10 | | | [ ] |
| **Rule 11:** All queries and exports run inside `reportJdbc.inSnapshot(...)` (`REPEATABLE READ`, read-only, 30 s timeout) | spec §2.11 | | | [ ] |
| **Migration:** `V33__T-55_period_due_permissions.sql` inserts `report.period_due.view` into `sn_core.permission` | spec §5 | | | [ ] |
| **Migration:** `V33__T-55_period_due_permissions.sql` grants `report.period_due.view` (`ALL`) to `ADMIN` in `sn_core.role_permission` | spec §5 | | | [ ] |
| **Permission & enum:** `ReportPermissions.PERIOD_DUE_VIEW` with `@PermissionDef` and `ReportCode.PERIOD_DUE(false, "Period Due List", "period-due")` | spec §6 | | | [ ] |
| **DTOs:** `PeriodDueRow` and `PeriodDueResponse` (with `Totals`) | spec §6 | | | [ ] |
| **Validator:** `ReportFilterValidator.validatePeriodDueRange` and `parsePeriodDueStatus` | spec §6 | | | [ ] |
| **Service:** `PeriodDueReportService.run(...)` and `export(...)` | spec §8 | | | [ ] |
| **Endpoint:** `GET /api/reports/period-due` (`@PreAuthorize("hasAuthority('report.period_due.view')")`, acting user from `CurrentUsers.require()`) | spec §7 | | | [ ] |
| **Endpoint:** `GET /api/reports/period-due/export` (`@PreAuthorize("hasAuthority('report.export')")` + scope check on `report.period_due.view`) | spec §7 | | | [ ] |
| **Screen:** `frontend/src/features/reports/PeriodDueTab.tsx` wired into `ReportsPage.tsx` (`?tab=period-due`, guarded by `useCan('report.period_due.view')`) | spec §9 | | | [ ] |
| **API & i18n:** `reportsApi.ts` methods/types + `en/reports.json` & `kn/reports.json` keys | spec §9 | | | [ ] |
| **U1:** `ReportFilterValidationTest` — `validatePeriodDueRange` defaults `[today, today+6]`, allows future dates, accepts 366-day span, rejects `from > to` & 367-day span with `INVALID_FILTER` | spec §11 | | | [ ] |
| **U2:** `ReportFilterValidationTest` — `parsePeriodDueStatus` null/blank → `ALL`, case-insensitive `UNPAID`/`OVERDUE`/`PAID`, rejects invalid with `INVALID_FILTER` | spec §11 | | | [ ] |
| **U3:** `ReportCodeTest` — `PERIOD_DUE` accepted by `parseAny`, rejected by `parseSchedulable` | spec §11 | | | [ ] |
| **I1:** `GET /api/reports/period-due` without `report.period_due.view` → `403 FORBIDDEN` | spec §11 | | | [ ] |
| **I2:** `GET /api/reports/period-due/export?format=XLSX` without `report.export` → `403 FORBIDDEN` | spec §11 | | | [ ] |
| **I3:** `ADMIN` future 7-day window → `200`, only active-loan instalments ordered by `due_date, loan_number, seq_no`, excludes `CLOSED`/`FORECLOSED`/`WRITTEN_OFF`, exact `BigDecimal` totals, `SCREEN` download log recorded | spec §11 | | | [ ] |
| **I4:** `ADMIN` `?page=1` → `200`, second page returned, no extra `SCREEN` row in `report_download_log` | spec §11 | | | [ ] |
| **I5:** `ADMIN` `?status=OVERDUE` / `UNPAID` / `PAID` → exact expected subsets and matching totals | spec §11 | | | [ ] |
| **I6:** `BRANCH` user `?branchId=<other>` → `403 SCOPE_NOT_ALLOWED`; allowed branch returns only that branch's instalments | spec §11 | | | [ ] |
| **I7:** `OWN` user without `agentId` returns only held loans; `?agentId=<other>` → `403 SCOPE_NOT_ALLOWED` | spec §11 | | | [ ] |
| **I8:** `GROUP` workspace user queries `sn_group` only; never leaks `sn_business` rows | spec §11 | | | [ ] |
| **I9:** `ADMIN` export `XLSX` and `PDF` → `200`, valid non-empty stream, `filename="period-due.xlsx"` / `.pdf`, download log recorded with format `XLSX`/`PDF` | spec §11 | | | [ ] |
| **I10:** `ADMIN` `?from=2026-12-10&to=2026-12-01` → `400 INVALID_FILTER` | spec §11 | | | [ ] |
| **E1:** `ADMIN` opens `/app/reports?tab=period-due`, sets `From`/`To`, filters `Status`, checks rows & totals footer, clicks Excel export (`200`, no console errors or 5xx) | spec §11 | | | [ ] |
| **E2:** User without `report.period_due.view` opens `/app/reports` → `Period Due List` tab hidden | spec §11 | | | [ ] |
| **E3:** `OWN`-scoped user opens `/app/reports?tab=period-due` → Branch selector hidden, scoped rows render | spec §11 | | | [ ] |
| **M1:** Visual check of exported XLSX/PDF letterhead, column widths, and totals matching screen | spec §11 | | | [ ] |
