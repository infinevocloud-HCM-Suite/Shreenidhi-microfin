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

`/app` opens the first menu entry the user may see, else `/unauthorized`. No session → `/login?returnTo=…`.
