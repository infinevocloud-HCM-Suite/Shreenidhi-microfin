# T-34 Test Report

## Current Status
- `node .claude/scripts/check-harness.js --base origin/develop`: **PASS** (0 findings)
- Backend unit tests (`U1`–`U5`: `RateResolverTest`, `ScheduleServiceTest`, `BusinessApplicationTermsTest`, `GuarantorValidatorTest`, `ProductCatalogEffectiveFromTest`): **PASS**
- `node .claude/scripts/run-tests.js --fe --e2e`:

| Suite | Result | Detail | Time |
|---|---|---|---|
| Frontend lint | PASS | clean | 4s |
| Frontend unit | PASS | Tests 48 passed (48) | 3s |
| Frontend build | PASS | built in 5.05s | 17s |
| Playwright e2e | PASS | 140 passed, 0 failed | 232s |

- Backend integration suite (`node .claude/scripts/run-tests.js --be`): **BLOCKED** — Docker Desktop daemon is not running on the host (`Could not find a valid Docker environment`).

## Deliberate Differences from Spec
None
