# T-57 — Public landing page before login

| Field | Value |
|---|---|
| Status | PR-OPEN |
| Phase | E. Polish (new, owner 2026-12-24) |
| Loan type | Core |
| Branch | `feature/T-57-public-landing` (from `develop`) |
| PR | #110 |
| Depends on | T-30 (MERGED — APK download URL and `/downloads/shreenidhi-finance.apk` exist) |
| Approved by / date | Owner, 2026-12-24 |

## 1. Requirement
The legacy site opened on a public company home page (hero banner, company pitch), with login behind it; the new
platform opens straight on the login form. The owner wants the legacy behaviour back (owner 2026-12-24): visiting
the web root shows a company-branded landing page with a **Login** button and a **Download app** (APK) link.
Used by the public and by field staff fetching the APK; no data access.

## 2. Business rules
1. `GET /` on the web shows the public landing page; no authentication, no API call, no data.
2. The landing page has exactly two actions: **Login** → `/login`, and **Download app** →
   `/downloads/shreenidhi-finance.apk` (same origin, the file T-30's publish job uploads).
3. Inside the Capacitor Android app, `/` keeps today's behaviour (straight to `/app`, which lands on login when
   signed out) — the app never shows the landing page (legacy parity: `fe-main/src/App.jsx:174` does the same via
   `isMobileApp`).
4. The page shows only public marketing copy; never environment details, versions, or anything from the API.
5. Signed-in users who open `/` still see the landing page (they can press Login, which forwards an
   authenticated session to `/app` as today). No session check runs on the landing page.

## 3. Legacy behaviour (reference)
| Rule | Legacy |
|---|---|
| `/` renders public Home with Navbar and Footer on web; mobile app redirects to `/app` | `fe-main/src/App.jsx:174` |
| Hero copy: rotating pitch for rural/group/business loans | `fe-main/src/pages/Home.jsx:12-28` |
| Separate public About and Contact pages | `fe-main/src/App.jsx:175-176` |

## 4. Differs from legacy
| Difference | Why |
|---|---|
| One landing page only; no About/Contact pages, no image carousel | Keep scope minimal (owner asked for "home page with Login and APK link"); more pages can be their own ticket |
| Static hero text (no 5-second rotation, no legacy images) | Legacy images are legacy assets; new page uses the MUI theme and plain text; avoids copying binaries from the reference repo |
| Explicit **Download app** button (legacy had none) | The APK is distributed from this host since T-30 |
| App detection is `Capacitor.isNativePlatform()` **or** the `VITE_CLIENT_KIND=APP` build flag (legacy: `isMobileApp` only) | T-30 moved native detection to the build flag; the flag also lets Playwright's `app` project test the redirect |

## 5. Database
N/A — frontend-only; no tables, no migration, no action codes.

## 6. Domain / DTOs
N/A — no backend change.

## 7. Endpoints
N/A — no new endpoints. The page links to the existing static file `/downloads/shreenidhi-finance.apk`
(uploaded by T-30's publish job) and the existing `/login` route.

## 8. Service logic
N/A — no backend change. Frontend routing only:
- `frontend/src/app/routes.tsx`: replace `path: '/' → <Navigate to="/app" replace />` with
  `path: '/' → <LandingPage />` when running in a browser; when `Capacitor.isNativePlatform()` **or**
  `import.meta.env.VITE_CLIENT_KIND === 'APP'` (the build flag the API client already uses for app detection since
  T-30, `frontend/src/shared/api/client.ts`), keep `<Navigate to="/app" replace />`. Helper:
  `frontend/src/app/routing/isAppShell.ts` (synchronous, unit-tested).
- New `frontend/src/features/core/home/LandingPage.tsx`: MUI page, company name "Shreenidhi Finance", short
  hero copy (adapted from the legacy pitch), primary button **Login** (`/login`), secondary button
  **Download app** (plain `<a href="/downloads/shreenidhi-finance.apk">`). Footer line with the company name.
- No Redux state, no API client import (keeps the page out of the auth/401 interceptor path).

## 9. Screens
| Screen | Route | Action | Notes |
|---|---|---|---|
| Landing | `/` | none (public) | Brand header, hero copy, Login + Download app buttons; responsive (phone first) |

## 10. Edge cases
- Capacitor app: `/` must not flash the landing page before redirecting (check `isNativePlatform()` synchronously).
- Deep links (`/app/...`, `/login?...`) are untouched; only the exact `/` route changes.
- APK not yet uploaded on a fresh environment: the link 404s — acceptable; page shows no availability check.

## 11. Tests
**Backend unit**: N/A — no backend change.

**Backend integration (Testcontainers)**: N/A — no endpoint.

**Playwright (`frontend/e2e/T-57-public-landing.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | anonymous | open `/` | landing page renders: company name, Login and Download app buttons; no console errors, no API request fired |
| P2 | anonymous | click **Login** | lands on `/login` form |
| P3 | anonymous | read **Download app** href | equals `/downloads/shreenidhi-finance.apk` |
| P4 | signed-in user | open `/` then click Login | reaches `/app` (existing authenticated forwarding; the index redirect then lands on the first menu item, e.g. `/app/home`) |

**Manual**
| ID | Steps | Expected |
|---|---|---|
| M1 | Open the installed Android app | opens on login (never the landing page). Pending until the release APK smoke test (review 2026-12-29) |

## 12. Rollback
Revert the routing change (`/` back to `<Navigate to="/app" />`) and delete `LandingPage.tsx`; no data impact.

## 13. Docs to update (docs-sync)
- `docs/base/screens.md`: add the Landing row (route `/`, none/public).
- `docs/tracker.md`, `docs/CHANGELOG.md` as usual.

## 14. Assumptions
1. English-only copy for now; i18n keys added under the existing `app` namespace so translation can follow.
2. No About/Contact pages, no images, no CMS — text lives in the component.
3. The company display name is "Shreenidhi Finance" (as in the APK DNAME); owner can give final wording at review.

## 15. Open questions
1. Final marketing copy and whether a logo image should be used (owner to supply asset) — build proceeds with text-only if unanswered.
