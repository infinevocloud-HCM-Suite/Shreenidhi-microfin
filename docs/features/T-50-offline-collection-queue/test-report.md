# T-50 Test Report

| Suite | Result | Details |
|---|---|---|
| Frontend lint (`npm run lint`) | PASS | 0 errors, 0 warnings |
| Frontend typecheck (`npx tsc -b`) | PASS | 0 errors |
| Frontend unit (`npm test`) | PASS | 19 test files, 55 tests passed (includes `syncQueue.test.ts`: 5 tests) |
| Playwright E2E (`T-50-offline-collection-queue.spec.ts`, `T-20-collection-screen.spec.ts`) | PASS | 8/8 tests passed (`T-50`: 3/3, `T-20`: 5/5) |

E2E-1 and E2E-2 run as one Playwright test (queue offline, then go online and sync), so the file has 3 tests covering the 4 spec scenarios.

## Deliberate differences from the spec
None.
