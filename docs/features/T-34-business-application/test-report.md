# T-34 Test Report

## Test Results (`node .claude/scripts/run-tests.js`)

Owner review re-run, 2026-12-23, on the review fixes (commit `b6bddac`).

| Suite          | Result | Detail                                   | Time  |
|----------------|--------|------------------------------------------|-------|
| Backend verify | PASS*  | 505 tests, 0 failed after re-run         | 5304s |
| Frontend lint  | PASS   | clean                                    | 12s   |
| Frontend unit  | PASS   | Tests 48 passed (48)                     | 17s   |
| Frontend build | PASS   | built in 15.59s                          | 46s   |
| Playwright e2e | PASS   | 140 passed, 0 failed                     | 729s  |

\* In the full run, 11 `core`/`ledger` test classes failed with `Failed to obtain JDBC Connection`. The cause was
that the Testcontainers MySQL container dropped while Docker was overloaded by suites from other sessions. No
assertion failed. Those 11 classes were then re-run alone with
`./mvnw verify -Dtest=<the 11 classes>` and all passed (51 tests, 0 failures, 0 errors).

- Harness check (`node .claude/scripts/check-harness.js --base origin/develop`): **PASS** (0 findings).
- Developer's run before the review: backend 503 tests, Playwright 140, all pass
  (`.claude\results\2026-12-22T14-57-53-934Z`).

## Tests added in the owner review
- I3: a migrated customer with no Aadhaar gets `CUSTOMER_KYC_INCOMPLETE`.
- Guarantee cap: counts open applications and disbursed ones with an active loan, but not rejected ones. Also
  covers `SELF_GUARANTOR`.
- I11: on resubmit, the replaced guarantor and their files are soft-deactivated.
- I15: PAN is masked or shown in full depending on `customer.view_full_id`; the list is filtered by BRANCH and OWN
  scope.
- Resubmitting to an inactive branch returns `400 INACTIVE_BRANCH`.
- I18: uploading a file without permission returns 403.
- Files: one `FILE_VIEW` audit row per view, the soft-remove is recorded in the DB, removal is refused with
  `STAGE_FILES_LOCKED` at tele-verification, and a shop-verification user can remove and upload shop files.
- Concurrency: a create and a resubmit that share a guarantor, run in parallel, both succeed (no deadlock).

## Merge with develop after T-21 (2026-12-23)
- T-21 merged first and took `V23`, so this ticket's migration is now `V24__T-34_business_application.sql`. Its
  content is unchanged, and it doesn't overlap with T-21's migration.
- T-21's new `LoanAccountsIntegrationTest` saved business loan accounts with made-up `application_id`s. That breaks
  this ticket's FK to `loan_application`. The test now creates synthetic applications, the same way the other
  ledger tests do.
- Focused re-run after the merge: T-34, T-21 loan accounts, schema, endpoint security, menu and customer classes.
  38 tests, 0 failures.

## Deliberate Differences from Spec
| Spec | Built | Why |
|---|---|---|
| Flyway `V23` | `V24` | T-21 merged first and took `V23`. |
| §8.2 lock order: customer, then application, then `guarantor_lock` | Resubmit (`PUT`) locks the customer, then `guarantor_lock` rows in ascending Aadhaar order, then the application row | A create and a resubmit sharing a guarantor deadlocked: create holds `guarantor_lock` and then reads the application rows in the guarantee count `FOR UPDATE`, while resubmit held the application row and waited on `guarantor_lock`. With `guarantor_lock` taken first on both paths, the two calls now run one after the other. Covered by `parallelCreateAndResubmitSharingAGuarantorBothSucceed`. |
