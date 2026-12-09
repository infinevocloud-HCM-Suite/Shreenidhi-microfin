# Screens

One row per screen as built. Source of truth is `frontend/src` on `develop`; `/docs-sync` keeps this file in step.

| Screen | Route | Required action | What it does | Code | Ticket |
|---|---|---|---|---|---|
| Login | `/login` | none | Username and password, error banner from the error `code`, loading state; returns to `returnTo` after login | `features/core/auth/LoginPage.tsx` | T-00 |
| Select workspace | `/select-workspace` | none (logged in) | Two cards, Business and Group; skipped when the user has one workspace | `features/core/auth/SelectWorkspacePage.tsx` | T-00 |
| Layout | `/app/*` | per child route | Top bar (name, workspace chip, language, logout); desktop ≥ md: 240 px drawer with grouped menu; phone: bottom bar, up to 5 entries plus More. Menu filtered by `actions` | `app/layout/AppLayout.tsx`, `app/menu.tsx` | T-00 |
| Home (placeholder) | `/app/home` | `home.view` | Greeting, workspace, sample amount and date through the formatter; "check connection" button used by tests. T-22 replaces it | `features/core/home/HomePage.tsx` | T-00 |
| Unauthorized | `/unauthorized` | none | Access denied; go to first allowed page, switch workspace, log out | `shared/pages/UnauthorizedPage.tsx` | T-00 |
| Not found | `/not-found`, any unknown path | none | Page not found | `shared/pages/NotFoundPage.tsx` | T-00 |
| Loan Settings | `/app/settings/loan` | `settings.view` (menu entry `loan-settings`, group Settings) | Admin screen for the caller's workspace loan type, six tabs. **Products**: list (name, code, rate, amount band, Default / Active chips) and one product form for add / edit / view (terms, days and limits, amount ranges with tenure picker and live contiguity check, penalty rule or slabs, document checklist; one Save; 409 reloads the form) — edit behind `settings.product.edit`. **Global**: one row per `app_setting` key with a typed input — `settings.app.edit`. **Holidays**: year picker, add date / name (all states only in release 1), delete only for future dates — `settings.calendar.edit`. **Financial years**: list, add, make current — `settings.calendar.edit`. **Lists**: lookup type picker, values table, add / edit / deactivate; fixed types (`PAYMENT_MODE`, `FILE_TYPE`) show a lock and no Add — `settings.lookup.edit`. **History**: paged `audit_log` SETTING rows; tab shown only with `settings.history.view` | `features/core/settings/LoanSettingsPage.tsx`, `ProductsTab.tsx`, `ProductFormDialog.tsx`, `AppSettingsTab.tsx`, `HolidaysTab.tsx`, `FinancialYearsTab.tsx`, `LookupsTab.tsx`, `HistoryTab.tsx`, `api.ts` | T-32 |

`/app` opens the first menu entry the user may see, else `/unauthorized`. No session → `/login?returnTo=…`.
