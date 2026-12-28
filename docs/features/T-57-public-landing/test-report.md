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
