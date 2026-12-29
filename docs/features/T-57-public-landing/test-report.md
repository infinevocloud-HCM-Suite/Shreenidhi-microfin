# Test Report — T-57 (Public Landing Page Before Login)

## 2026-12-28 — Local verification before PR (`feature/T-57-public-landing` on `develop` `3316263`)

Scope: `T-57` frontend-only landing page (`LandingPage.tsx`, `app.json` i18n copy, `isAppShell.ts` + `isAppShell.test.ts`, `routes.tsx`, `T-57-public-landing.spec.ts`, `T-28-static-hosting.spec.ts` CSP alignment, `playwright.config.ts`, `spec.md`, `tracker.md`). No backend, Flyway, or API changes.

| Suite / Check | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | `0 findings` |
| Frontend lint (`eslint .`) | PASS | `clean` (no literal JSX copy; `app` i18n namespace used) |
| Frontend unit (`vitest run`) | PASS | `50 passed (50)` across `18` test files (includes `isAppShell.test.ts`) |
| Frontend build (`tsc -b && vite build`) | PASS | `built in 7.10s` |
| Targeted Playwright E2E (`T-28`, `T-57` across `chromium` & `app` projects) | PASS | `8 passed, 5 project-skipped, 0 failed (1.8m)` |
| Full Playwright E2E (`npx playwright test --reporter=line`) | PASS | `169 passed, 12 project-skipped, 0 failed (8.8m)` across all `23` spec files (`T-00`–`T-38`, `T-57`) |
| Manual `M1` (installed Capacitor Android APK opens on `/app` → `/login`) | PENDING DEVICE | Covered automatically in Vite `APP` flavor E2E (`app flavor on / skips the landing page and goes straight to /app -> /login`) and `isAppShell.test.ts`; device APK smoke check at release |

## 2026-12-29 — Owner review fixes (`feature/T-57-public-landing`, review of PR #110)

Scope: spec §8/§4 now document the `VITE_CLIENT_KIND=APP` app detection next to `Capacitor.isNativePlatform()`; P4 assertion relaxed to `/app` or any child; spec PR field and tracker row updated; M1 stays pending until the release APK smoke test. No application code changed.

| Suite / Check | Result | Detail |
|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | `0 findings` |
| Frontend lint (`eslint`) | PASS | clean |
| Frontend unit (`vitest run`) | PASS | `50 passed (50)` |
| Frontend build (`tsc -b && vite build`) | PASS | built |
| Playwright `T-57` + `T-28` (`chromium` + `app` projects, isolated ports) | PASS | `8 passed, 5 project-skipped, 0 failed (1.0m)` |
