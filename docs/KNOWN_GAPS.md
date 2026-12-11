# Known gaps

Problems found while working on a ticket that are outside its scope (CLAUDE.md rule 9). One row each; remove the
row when fixed.

| # | Found in | Gap | Suggested fix |
|---|---|---|---|
| 1 | T-00 spec (2026-12-04) | `CLAUDE.md` says "Spring Boot 3.5"; `backend/pom.xml` and `docs/architecture.md` use Spring Boot 4.2.0 | Owner changes the one line in `CLAUDE.md` to 4.2 |
| 2 | T-25 spec (2026-12-07) | The shared filter bar has no state → region → branch cascade (legacy group filter pop-ups had one, `LoanFilterModal.jsx:28-226`); owner chose branch picker only | T-41 / T-19 add a `custom` cascade field (T-23 `GET` location options) if group lists need it |
| 4 | T-28 spec (2026-12-07) | The Capacitor APK loads its screens from `https://localhost` and calls the API on `<apiHost>`, which is cross-origin. T-28 adds the CORS allow-list (`CORS_ALLOWED_ORIGINS`) with the web origin only | T-30 (Android build) adds the APK origin to `CORS_ALLOWED_ORIGINS` |
| 5 | T-28 spec (2026-12-07) | `FILE_STORE_DIR` on the Container App is temporary disk; files are lost on restart | T-29 before any upload feature goes live (T-28 open question 7) |
| 6 | T-00 review (2026-12-07) | `JobRunner`: if the body commits but the SUCCESS status write fails, the row is marked FAILED and the next trigger runs the body again (spec §8 as written); a double run for a money job | First money job (penalties) decides: leave the row RUNNING on a status-write failure so the stale rule applies, or make the body idempotent |
| 9 | T-03 review (2026-12-08) | `DataScopes` keeps the catalogue in a public static registry filled by an `ApplicationRunner`, with a lazy classpath scan if `filter()` runs first | Inject a `PermissionCatalogue` bean instead when T-36 adds the first `scope_applies = 1` code |
| 7 | T-00 review (2026-12-07) | `toApiDate(Date)` converts to IST before formatting: a picker date at local midnight in a browser zone east of IST becomes the previous day | First ticket with a date picker formats date-only values in local time |
| 11 | T-47 build (2026-12-08) | `sn_core.stage_event` needs `SELECT, INSERT` only for `sn_app` on Azure MySQL too (added to `AppGrantsFlywayCallback` locally) | Ensure T-28 / Azure deploy uses the same `AppGrantsFlywayCallback` / least-privilege setup |
| 12 | T-47 spec (2026-12-08) | Rejecting an application after `FEE` is paid does not refund the processing fee in `StageEngine` | Decide and implement reversal/refund handling in T-34 (business) and T-43 (group) |
| 13 | T-32 review (2026-12-09) | Holidays tab has no state picker (no states list endpoint exists); every holiday is saved for all states, although `holiday.state_id`, `POST /api/settings/holidays {stateId}` and `CalendarService.isHoliday(date, stateId)` support per-state holidays | The ticket that adds a states/branches master screen (T-24 or T-36) adds `GET /api/settings/states` and the picker |
| 14 | T-32 review (2026-12-09) | `core.products.api.RateBasis` / `RepaymentFrequency` duplicate `ledger.domain.RateBasis` / `RepaymentFrequency` (same values); T-34/T-41 must map between them | T-09 (first consumer of both) picks one home, or adds a one-line mapper |
| 15 | T-47 review (2026-12-08); again T-04 (2026-12-09: `develop` pushed straight to the feature head, no PR) | `develop` (and `main`) accept direct pushes: T-47 landed on `develop` with no branch, PR or CI gate | Owner turns on GitHub branch protection for `develop` and `main` (require PR + checks); developers push `feature/T-xx-*` only |
| 17 | T-04 spec Assumption 6 (2026-12-10) | Ending **one** session (logout, admin end-one, session limit) does not stop its access token: it works until `exp`, up to 15 min. Only the per-person cut-off (`sessions_valid_after`: reset, end-all, password change, deactivation) is immediate | Accepted for release 1; a per-request `sid` check against the cache would make it immediate if ever needed |
| 16 | T-04 review (2026-12-10) | `AccessTokenFilter` compares `request.getRequestURI()` literally with `PublicEndpoints.PATHS`; a servlet context path (none today) would make `/api/auth/refresh` need a token | Use `getServletPath()` or a request matcher shared with `SecurityConfig` when a context path is introduced |
| 18 | T-24 build (2026-12-10) | Staff cannot be blocked from leaving a branch while holding active loans until business loans exist (G-35) | `UserAccessChangeGuard` extension point added in T-24 (zero beans registered in T-24, so the hook is a no-op); T-36 provides the active-loan bean implementation _(T-24)_ |
| 19 | T-09 spec (2026-12-11) | `RateBasis`, `InterestMethod` and `RepaymentFrequency` exist twice: `ledger.domain` (T-07 entities) and `core.products.api` (T-32 catalogue). Every ledger caller of `ProductCatalog` must map between them | T-09 adds a small `LedgerEnums` mapper. A later cleanup ticket keeps the `core.products.api` set and points the ledger entities at it (one-line `@Enumerated` change per field, no migration) |

## Resolved

| # | Found in | Gap | Resolved |
|---|---|---|---|
| 3 | T-28 spec (2026-12-07) | A2 grants in the init script run before Flyway creates the tables | T-07 (PR #24, 2026-12-08): `AppGrantsFlywayCallback` applies per-table grants after each migrate; `02-users.sh` only creates users and schema-wide `SELECT`. T-28 reuses the same callback on Azure |
| 10 | T-03 review (2026-12-08) | T-07 was merged (PR #24) but its merged docs-sync was not run: `database.md` / `architecture.md` still say `_(T-07, PR #24, pending merge)_` and the tracker row says PR-OPEN | Owner docs-sync 2026-12-09: T-07 and T-47 markers cleared in database.md, architecture.md, api.md; tracker rows set to MERGED |
| 8 | T-03 review (2026-12-08) | CI `secret-scan` (gitleaks, `fetch-depth: 0`) scans **every fetched ref**, so the T-03 PR went red on two Azure built-in role GUIDs in `infra/azure/modules/rbac.bicep:40-41` on the unmerged `feature/T-28-azure-production` branch. Any PR fails while such a branch exists | Owner 2026-12-09: the two `rbac.bicep` fingerprints added to `.gitleaksignore` (not secrets) |
