# T-23 — Test Report

## 2026-12-11 (Verified run on `feature/T-23-locations-screen` @ `e8ef3ba`)

| Suite          | Result | Detail                                    | Time  |
|----------------|--------|-------------------------------------------|-------|
| Backend verify | FAIL   | 306 tests, 3 failed, 11 errors, 0 skipped | 1162s |
| Frontend lint  | PASS   | clean                                     | 9s    |
| Frontend unit  | PASS   | Tests 34 passed (34)                      | 11s   |
| Frontend build | PASS   | built in 12.28s                           | 32s   |
| Playwright e2e | PASS   | 78 passed, 0 failed                       | 227s  |

- Harness check: `node .claude/scripts/check-harness.js` → `HARNESS CHECK PASS (0 findings).`
- Backend logs: `.claude\results\2026-12-11T16-35-10-749Z`
- Frontend & E2E logs: `.claude\results\2026-12-11T16-28-30-395Z`

### T-23 Specific Suites (All Passing)

- `LocationPermissionsTest`: 1 passed, 0 failed, 0 errors
- `LocationRulesTest`: 4 passed, 0 failed, 0 errors
- `LocationsIntegrationTest`: 10 passed, 0 failed, 0 errors
- `frontend/src/features/core/locations/locationValidation.test.ts`: 3 tests passed
- `frontend/e2e/T-23-locations-screen.spec.ts`: 6 E2E tests passed (included in `78 passed, 0 failed`)

### Backend Failures / Errors Breakdown (Inherited from `origin/develop` @ `d6725e9` / Environment)

- **3 Failures (from `origin/develop` T-08):**
  - `RequestIdentityRulesTest.controllersAndRequestBodiesNeverExposeBannedIdentityOrScopeNames`: `Parameter 'loanType' forbidden on trialBalance` (`TrialBalanceController`)
  - `EndpointSecurityTest.everyMainEndpointEnforces401And403AndAllowsAuthorizedUser`: `Status expected:<403> but was:<400>`
  - `MenuIntegrationTest.managesRolePhoneBarValidatesAuditsAndProtectsEndpoints`: `JSON path "$.options.length()" expected:<1> but was:<2>`
- **8 Errors (from `origin/develop` T-08 schedule setup):**
  - `TrialBalanceIntegrationTest` (1 error) and `ReceiptControllerIntegrationTest` (7 errors): `ScheduleException: firstDueDate must be after disbursedOn and not after schedule endDate`
- **3 Errors (Testcontainers MySQL connection timeout):**
  - `ScheduleServiceWriteIntegrationTest` (2 errors) and `MicrofinApplicationTests` (1 error): `Communications link failure`
