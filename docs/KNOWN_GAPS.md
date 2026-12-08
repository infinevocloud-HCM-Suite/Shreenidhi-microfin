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
| 7 | T-00 review (2026-12-07) | `toApiDate(Date)` converts to IST before formatting: a picker date at local midnight in a browser zone east of IST becomes the previous day | First ticket with a date picker formats date-only values in local time |

## Resolved

| # | Found in | Gap | Resolved |
|---|---|---|---|
| 3 | T-28 spec (2026-12-07) | A2 grants in the init script run before Flyway creates the tables | T-07 (PR #24, 2026-12-08): `AppGrantsFlywayCallback` applies per-table grants after each migrate; `02-users.sh` only creates users and schema-wide `SELECT`. T-28 reuses the same callback on Azure |
