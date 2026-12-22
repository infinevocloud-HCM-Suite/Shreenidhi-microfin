# Test Report — T-28

## 2026-12-22 — Owner review: Bicep follows live `rg-sn-prod` (InvoiceLLM, owner session)

Owner decision: live Azure is the source of truth; the spec (PR #72) and this Bicep describe it. Changes:
Key Vault name parameter `kv-sn-prodd` (Bicep + 3 scripts + README); MySQL default `Standard_B2s`/`Burstable`
with system-managed maintenance on Burstable; API `apiCpu`/`apiMemory` (0.5 / 1Gi), revision mode Multiple;
federated credentials created one by one; Front Door parameters and `id-sn-mysql-dir-prod` removed (T-51);
storage and `snet-sn-pe` Service Endpoint as built; GitHub Contributor on `acrsnprod`; `lock-mysql-sn-prod`
only after bootstrap; CORS and availability tests fall back to the default hosts; `db-firewall.sh` lifts and
restores the MySQL lock, always disables public access and exits non-zero on a failed close; `seed-secrets.sh`
writes only on `SecretNotFound` and keeps values off the command line; `url.full` query masked in telemetry;
runbooks without the replica; production-chain CORS pre-flight test.

| Suite / Check | Result | Detail |
|---|---|---|
| Full backend verify at `59b8571` (before these changes) | PASS | 504 tests, 0 failed |
| `ProdProfileIntegrationTest`, `CorsConfigTest`, `ProdStartupCheckTest` after changes | PASS | 12 tests, 0 failed (new I3 production-chain pre-flight) |
| `az bicep build` (`main.bicep`) and `build-params` (`main.bicepparam`) | PASS | exit 0 |
| `bash -n` on the 5 scripts | PASS | |
| Harness check | PASS | 0 findings |
| Frontend / Playwright | NOT RUN | no frontend change in this commit |
| Azure `what-if` against live `rg-sn-prod` | PENDING | admin run; expected noise listed in README |

## 2026-12-08 — Owner review fixes (6 LARGE + 11 SMALL) & post-T-03 verification

Synced `origin/feature/T-28-azure-production` (`de7cdae` `review-notes.md`) and merged `origin/develop` (`a8dcd91`, including `T-03` PRs #26 & #27) into `feature/T-28-azure-production`.

### Fix loop 1 — 2026-12-08 (6 LARGE + 11 SMALL review findings)

Cause → change → result:
- **LARGE #1 (`seed-secrets.sh`)**: Replaced endless `tr -dc ... </dev/urandom | head -c 48` (which crashed with `SIGPIPE` rc 141 under `pipefail`) with finite `head -c 512 /dev/urandom | LC_ALL=C tr -dc 'A-Za-z0-9'` loop, sliced to 48 characters with explicit length check → verified 6/6 secret sets succeed cleanly.
- **LARGE #2 (`alerts.bicep`, `main.bicep`, `infra/azure/README.md`, `spec.md`)**: Passed `logAnalyticsId` to `alerts.bicep` and scoped `alert-sn-db-firewall-open` to `log-sn-prod` instead of the resource group; added one-off manual `az monitor diagnostic-settings subscription create` step to `infra/azure/README.md` (`Administrative` category → `log-sn-prod`) and recorded `> CHANGED during build` in `spec.md`.
- **LARGE #3 (`db-firewall.sh`, `infra/azure/README.md`, `docs/runbooks/production-access.md`, `spec.md`)**: Option A implemented — `db-firewall.sh open` prints only the `admin-*` rule name on stdout and holds the session open until Enter / `Ctrl+C` / terminal exit; `EXIT`, `INT`, `TERM`, and `HUP` traps idempotently delete that session's rule (`close` remains for manual cleanup). Updated README, runbook, and spec M4/M5 wording to the 2-terminal flow.
- **LARGE #4 (`modules/rbac.bicep`)**: Replaced generic `Contributor` with `Container Apps Contributor` (`358470bc-b998-42bd-ab17-a7e34c199c0f`) on `ca-sn-api-${env}` (`githubAppContributor`).
- **LARGE #5 (`infra/azure/README.md`, `spec.md`)**: Added step 4 prerequisite before `deployOnly=all` to pre-create `id-sn-app-prod` and have an Entra Privileged Role / Global Administrator grant tenant `Directory Readers` so MySQL `ActiveDirectory` admin lookup succeeds; documented `> CHANGED during build` in spec rule 14.
- **LARGE #6 (`develop` merge + `test-report.md`)**: Merged `origin/develop` (`T-03` at `a8dcd91`), re-ran all verification suites, and added this report.
- **SMALL #1–#11**: Renamed `AllowAllWindowsAzureIps` → `AllowAzureServices` in `mysql.bicep` & `README.md`; added rule 7 & M2 HTTP→HTTPS redirect `CHANGED` note (`containerapps.bicep`); removed `'0'` default on `SN_MONTHLY_BUDGET` in `main.bicepparam` (with `SN_MONTHLY_BUDGET=500` passed in CI `build-params`); removed temp file `TMP_CNF` in `create-db-users.sh` in favour of `MYSQL_PWD`; silenced output in `seed-secrets.sh`; switched KQL `ResourceGroup ==` → `=~` in `alerts.bicep`; added `CHANGED` note for omitted `spring.flyway.*` in `spec.md` §6; removed `app.cors.allowed-origins` from base `application.yml`; aligned `spec.md` I2 text with §5 allowlisted-mutable-tables grants; updated `.github/workflows/pr-checks.yml` `bicep` job to loop over all `.bicep` files and fail on any SARIF `error` or `warning`; filled `Reviewer` (`S Banerjee (owner)`), `Fix loops`, and `Review rounds` on `T-28` in `docs/tracker.md`.

### Latest Verification Results (2026-12-08, post-fix)

| Suite / Check | Result | Detail | Time |
|---|---|---|---|
| Harness check (`node .claude/scripts/check-harness.js`) | PASS | 0 findings | <1s |
| Backend verify (`node .claude/scripts/run-tests.js --be`) | PASS | 96 tests, 0 failed, 0 errors, 0 skipped | 192s |
| Frontend lint (`node .claude/scripts/run-tests.js --fe --e2e`) | PASS | clean (`eslint .`) | 2s |
| Frontend unit (`vitest run`) | PASS | Tests 16 passed (16) | 3s |
| Frontend build (`vite build`) | PASS | built in 5.09s | 10s |
| Frontend SWA build (`SWA_CONFIG=1 npm run build:swa`) | PASS | built in 8.30s; `dist/staticwebapp.config.json` written | 18s |
| Playwright e2e (`T-00` P1–P12 + `T-28` P1–P3) | PASS | 15 passed, 0 failed | 30s |
| Bicep build & SARIF lint (`main.bicep` + 11 `modules/*.bicep`) | PASS | 12/12 files: 0 errors, 0 warnings | 108s |
| Bicep params (`main.bicepparam`) | PASS | Fails when `SN_MONTHLY_BUDGET` unset; passes with test env var | 38s |
| C2 repo scans (`infra/azure/**`) | PASS | 0 email literals, 0 password assignments, 0 non-RBAC GUIDs | <1s |
| ShellCheck + traps (`infra/azure/scripts/*.sh`) | PASS | 4/4 scripts clean; `EXIT` and `INT` traps present in `db-firewall.sh` | 12s |
| Mocked bash script behavior (`seed-secrets`, `create-db-users`, `db-firewall`) | PASS | 0 SIGPIPE / stdout, `MYSQL_PWD` used, `open` holds and `SIGTERM` trap cleans rule | 16s |
| Docker build (`docker build --progress=plain -t sn-api:ci backend`) | PASS | Built; App Insights agent `3.7.10` SHA-256 verified | 53s |
| Docker security & metadata checks (`C5`, `C7`) | PASS | `uid=10001`, `TZ=IST`, `Java 21.0.13.1`, 0 leaked files | <5s |
| Docker readiness against MySQL 8.4 (`C6`) | PASS | `prod` profile + `db-users.sql` + `DB_SSL_MODE=REQUIRED` → `{"status":"UP"}` | 40s |

### Suites covered & logs
- Backend log: `.claude/results/2026-12-08T11-08-20-819Z/be.log`
  - Unit (`U1–U5`): `CorsConfigTest`, `ProdStartupCheckTest`, `RequestIdSpanAttributeTest` (+ `T-00`, `T-07`, `T-03` suites)
  - Testcontainers MySQL 8.4 (`I1–I4`): `ProdProfileIntegrationTest` (+ all repo integration & ArchUnit suites)
- Frontend & E2E logs: `.claude/results/2026-12-08T11-17-53-182Z/` (`fe-lint.log`, `fe-unit.log`, `fe-build.log`, `e2e.log`)
  - Playwright specs: `frontend/e2e/T-00-shared-pieces.spec.ts` (12 tests) and `frontend/e2e/T-28-static-hosting.spec.ts` (`P1–P3`, including CSP `vite preview` console check)
- Production manual checks (`M1`–`M9`): Pending real Azure provisioning after merge (`infra/azure/README.md` run log).
