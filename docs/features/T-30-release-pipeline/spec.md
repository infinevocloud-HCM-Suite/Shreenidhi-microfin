# T-30 — Release pipeline: approval, backup, Flyway job, traffic shift, rollback, Android app

| Field | Value |
|---|---|
| Status | MERGED |
| Phase | D. Migration and Azure (D6 in `docs/order-of-work.md`) |
| Loan type | Core (delivery; serves both loan types) |
| Branch | `feature/T-30-release-pipeline` (from `develop`) |
| PR | #87 (merged 2026-12-23) |
| Depends on | **T-28** (Azure production: spec APPROVED and on `main`; the pipeline deploys into what T-28 builds, so `/deliver T-30` needs T-28's `infra/azure/` merged). Uses the approved specs of T-00 (problem body, request id, job scheduler, shell), T-01 (login), T-04 (`X-Client`). Decisions **Q8, Q10, N2, A5, E1**: all DECIDED (Q10 wording changes, section 4 row 3) |
| Approved by / date | Owner, 2026-12-07 |
| Amended | **2026-12-14 (owner):** second federated credential for the new GitHub organisation `Infinevo-Platform` (P-6). **2026-12-18 (hybrid separate VNet + isolated registry alignment):** Shreenidhi keeps its own **`acrsnprod`** (Basic, `rg-sn-prod`, `sn-api:<tag>`) instead of shared `crinfinevo` (Front Door in `T-51` is the only shared resource); `id-sn-github-prod` uses in-RG `AcrPush` + `Contributor` on `acrsnprod`; `wait-revision.sh` checks control-plane states only once Front Door ingress IP restrictions are active (rules 6, 11–12, 28). **2026-12-22:** Key Vault updated to `kv-sn-prodd` (`kv-sn-prod` globally taken) **2026-12-22 (owner, live Azure):** `ca-sn-api-prod` was created with revision mode **Multiple** and `caj-flyway-prod` already exists in `rg-sn-prod` (hand-built, image `sn-api:<sha>`, manual trigger, `id-sn-github-prod` Contributor on it): rule 26 brings the job into Bicep to match it, rule 27 no longer changes the revision mode. |

## 1. Requirement

Today nothing reaches production except by hand (T-28 section 8, steps 6 and 9). The business needs releases that:

- build **one image per commit**, once, and never rebuild it for production;
- go to production **only after the owner approves** (Q8; owner, 2026-12-07); _revised 2026-12-29: the owner removed the required-reviewer rule from the `production` environment, so a green `main` deploys without a click (architecture §Q8)_;
- **back up the database first**, apply database changes in a separate step, start the new version beside the old one
  with no traffic, and move traffic only when it is healthy (architecture §11);
- **roll back in minutes** by moving traffic back to the previous version;
- build the **Android app** for field agents (N2): the web app wrapped with Capacitor, HTTPS only, same app id as
  legacy, downloaded from the web portal, and the server refusing app versions older than the latest release.

**Model: HCM Suite's deploy pipeline** (owner, 2026-12-07: "copy HCM exactly" for how Flyway runs). Reference:
`D:\Infinevoclouds\.github\workflows\deploy.yml` (jobs `gate`, `build`, `migrate`, `release`, `health`, `shift`,
`verify`) and `D:\Infinevoclouds\infra\azure\modules\flyway-job.bicep`. Read-only reference, like the legacy folders.
What is copied:

| HCM Suite | Shreenidhi (T-30) |
|---|---|
| Deploy starts from a green CI run on `main` (`workflow_run`) or by dispatch; the gate refuses a sha without green CI | Same |
| Image built once per sha in ACR (`az acr build`), tag `git-<sha>` | Same, `sn-api:git-<sha>` |
| Flyway runs in a **Container Apps job** (`caj-flyway-<env>`) on the same image as the migration user, before any new revision; the app never runs Flyway | Same, `caj-flyway-prod` as `sn_migrate` |
| The job's log must prove Flyway applied something, or that the schema is already at a numeric version | Same rule (rule 10) |
| New revision at 0 % traffic, health polled by name, traffic 100 % to new and 0 % to old in one call; any failure shifts back; then the old revision is deactivated | Same (rules 12–16) |
| Approval: GitHub environment on the `migrate` job only | Same; reviewer = the owner |
| Frontend is a container app | Static Web App (T-28), deployed after `verify` (rule 17) |
| — | Database backup before Flyway (architecture §11, O5); Android APK (N2) |

**Users:** developers (their merged change ships in the next release), the owner (approves releases and rollbacks),
HCM admins (one-time Azure set-up), field agents (download and update the APK).

**Not in T-30:** other Azure changes (T-28 rule 24, admin-applied); UAT or trial environment (E1, T-31a); Play Store
(N2); iOS; a test of Flyway scripts against the previous production schema (section 4 row 3).

## 2. Business rules

Names: `<sha>` full commit id, `<sha7>` its first 7 characters, `<tag>` = `git-<sha>`, `<run>` =
`github.run_number` of `deploy.yml`, suffix `<sfx>` = `r<run>-<sha7>`.

**Trigger and gate**
1. Workflow `.github/workflows/deploy.yml` starts on:
   - `workflow_run` of workflow **"PR checks"**, `types: [completed]`, `branches: [main]`; the gate's job-level `if`
     also requires `conclusion == 'success'` and `head_repository.full_name == github.repository` (fork guard, as
     HCM);
   - `workflow_dispatch` (no inputs; production is the only environment, E1).
2. `pr-checks.yml` gains `main` in `push.branches`, so every commit that reaches `main` has a CI run to start from.
   Docs-only pushes run CI too; the gate stops them with "no change under `backend/` or `frontend/` since the live
   release" (compares `<sha>` with the live tag of rule 11), so the owner is not asked to approve a docs change.
3. **Gate job** (no Azure access): fails loudly when `vars.AZURE_CLIENT_ID`, `AZURE_TENANT_ID`,
   `AZURE_SUBSCRIPTION_ID`, `API_HOST` or `WEB_HOST` is unset; for a dispatch, finds a successful "PR checks" run for
   the dispatched sha through the GitHub API (`permissions: actions: read`) and fails if there is none. Outputs `sha`,
   `sha7`, `tag`, `sfx`, `versionCode`.
4. One deployment at a time: `concurrency: { group: deploy-prod, cancel-in-progress: false }`, shared with
   `rollback.yml`.
5. No release windows (owner, 2026-12-07): the owner chooses when to approve.

**Build job** (before approval; changes nothing in production)
6. **Backend image, once ever:** if `az acr manifest show --registry acrsnprod --name sn-api:<tag>` succeeds, skip the
   build; else `az acr build --registry acrsnprod --image sn-api:<tag> --platform linux/amd64 backend/`, then lock it:
   `az acr repository update --name acrsnprod --image sn-api:<tag> --write-enabled false --delete-enabled false`
   (isolated registry `acrsnprod` in `rg-sn-prod`, P-4)
   (every released image stays available for rollback). Log in again to Azure after the build (HCM's note: the OIDC
   assertion expires after 5 minutes).
7. **Frontend, twice** (no Azure): web build to `dist/` and app build to `dist-app/` → Capacitor → **unsigned** release
   APK (rule 19). Both uploaded as workflow artifacts (30 days).
8. **Job summary:** live `<liveSha7>` → new `<sha7>`, `git log --oneline <liveSha>..<sha>`, migration files added
   between them, APK `versionCode`. The owner reads it before approving.

**Migrate job** (`environment: production`; the **only** job with an environment, so one approval releases the chain)
9. **Approval.** Environment `production`: required reviewer = **the owner** only; deployment branches `main` only;
   "prevent self-review" off (one reviewer). Set by a repo admin in the repository settings; no names in the repo.
   Nothing touches production before approval.
10. Steps, each failing the job (and so the whole chain) on error:
    1. **Backup:** `az mysql flexible-server backup create -g rg-sn-prod -n mysql-sn-prod --backup-name
       pre-<sha7>-<yyyyMMddHHmm>` (IST). Kept with the other backups (35 days, T-28 rule 12).
    2. **Pin the job image:** `az containerapp job update -g rg-sn-prod -n caj-flyway-prod --image
       acrsnprod.azurecr.io/sn-api:<tag>`, then read it back; a different image fails the job.
    3. **Start** `caj-flyway-prod` (`az containerapp job start`, keep the execution name); poll its status every 15 s up
       to 20 minutes until `Succeeded`, `Failed` or `Degraded`. A failed status query is retried, never read as a result.
    4. **Log:** `az containerapp job logs show … --tail 300` (the CLI maximum), retried up to 6 times 20 s apart until
       non-empty (Log Analytics lags); written to the job summary.
    5. **Verdict** (`scripts/ci/flyway-verdict.sh flyway.log`), copied from HCM. Accept only:
       - **A.** status `Succeeded` and `Successfully applied N migration(s)` with N ≥ 1; or
       - **B.** status `Succeeded`, `Successfully validated N` with N ≥ 1, a line `is up to date` or `No migration
         necessary`, and `Current version of schema` with a number (not `<< Empty Schema >>`). Logged as a warning
         "Flyway APPLIED NOTHING".

       Anything else fails with the missing evidence by name. No revision is created.

**Release, health, shift, verify** (log in as `id-sn-github-prod`, no environment, as HCM)
11. **Release:** check `sn-api:<tag>` is in ACR; record the revision now serving traffic (`ingress.traffic[?weight>0]`,
    else the newest active one; none → fail "no rollback target") as `prev`; create revision
    `ca-sn-api-prod--<sfx>` with `az containerapp update … --image acrsnprod.azurecr.io/sn-api:<tag>
    --revision-suffix <sfx> --set-env-vars APP_VERSION=<sha> APP_MIN_VERSION_CODE=<versionCode>`, with traffic pinned
    first so the new revision gets **0 %** (`ingress traffic set --revision-weight <prev>=100`). Revision mode
    **Multiple** (rule 22).
12. **Health:** poll revision `<sfx>` **by name** every 15 s, up to 10 minutes, until `healthState=Healthy` and
    `runningState=Running` (derived from the container's `/actuator/health/readiness` probe). Direct runner
    HTTP checks to `<revision FQDN>` are skipped whenever Front Door IP restrictions (T-51) are active on ingress,
    because the ingress rejects non-Front Door callers with 403; `verify` (rule 14) still validates HTTP readiness
    through `<apiHost>`. Failure → deactivate the new revision; `prev` still has 100 %.
13. **Shift:** one call, `az containerapp ingress traffic set --revision-weight <sfx>=100 <prev>=0`. Any failure in
    this job shifts back to `<prev>=100` from inside the job (HCM: `verify` never runs if `shift` fails).
14. **Verify:** the revision with 100 % is `<sfx>`, its image is `sn-api:<tag>`, and `GET
    https://<apiHost>/actuator/health/readiness` = 200 three times 10 s apart. Any failure shifts traffic back to
    `<prev>` and fails.
15. **Then** deactivate the older revisions so their database pools close (`az containerapp revision deactivate`).
    This step can warn but never fail.
16. **Database changes must keep the previous version working** (expand now, contract in a later release). Between
    rule 10 and rule 13 the old revision serves the new schema, and a rollback (rule 18) runs the old image on it. So a
    script may add tables, nullable columns, columns with defaults, indexes and data. It may not drop or rename anything
    the previous version reads, or add `NOT NULL` without a default, until a release where no running code uses it.
    There is no automatic check; the reviewer checks it at `/review` (Q10, section 4 row 3).

**Publish job** (after `verify`)
17. Steps:
    1. **Sign the APK** (rule 20) and copy it to `dist/downloads/shreenidhi-finance.apk`.
    2. **Frontend:** read the Static Web App deploy token at run time (`az staticwebapp secrets list`, masked with
       `::add-mask::`), deploy `dist/` to `swa-sn-web-prod`.
    3. **Smoke:** `https://<webHost>/version.json` has `"version":"<sha>"`; `HEAD
       https://<webHost>/downloads/shreenidhi-finance.apk` = 200, `Content-Type: application/vnd.android.package-archive`.
    4. **Record:** GitHub release `release-<yyyyMMdd-HHmm>-<sha7>` on `<sha>` (`permissions: contents: write`) with
       assets `web-<sha7>.zip` (`dist/` with the APK), `shreenidhi-finance-<versionCode>.apk`, `flyway-<sha7>.log`.

    A publish failure leaves the new backend live (safe: old web files work with it, rule 16) and fails the run; the
    owner re-runs the failed job.

**Rollback**
18. `.github/workflows/rollback.yml`, `workflow_dispatch` with input `release_tag` (must match `release-*`), on
    `environment: production` (owner approval), same concurrency group. Steps:
    - find the release's revision `ca-sn-api-prod--<sfx>`. If it still exists: `az containerapp revision activate`,
      health as rule 12, then traffic `<sfx>=100`, current `=0`. If it is gone: create a new revision from that
      release's image with suffix `rb<run>-<sha7>` at 0 %, then rules 12–15;
    - deploy that release's `web-<sha7>.zip` and smoke as rule 17.3 with its sha.

    **Flyway is not run and no database change is undone.** Target: previous version live within **5 minutes** of
    approval when its revision still exists.

**Flyway in its own job** (HCM model)
19. Profiles:
    - `application-prod.yml`: `spring.flyway.enabled: false` (the app never migrates in production).
    - New `application-migrate.yml` (used as `SPRING_PROFILES_ACTIVE=prod,migrate`): `spring.flyway.enabled: true`,
      `spring.main.web-application-type: none`, `logging.level.org.flywaydb: INFO`. Hibernate `validate` still runs
      after Flyway, which also checks the new code against the new schema.
    - New `MigrationRunner` (`@Profile("migrate")`, `ApplicationRunner`): logs the Flyway `info()` current version and
      exits with `SpringApplication.exit` (0 on success), then `System.exit` so the container job's replica stops;
      `app.migrate.exit-jvm=false` (tests only) keeps the JVM alive (amended 2026-12-23). It also refuses to run
      inside a web application context, because `application-migrate.yml` ships placeholder auth defaults that are
      safe only while no request is served. T-00's scheduling config is `@Profile("!migrate")`, so no
      job starts in the migration job; T-01's `FirstAdminBootstrap` is `@Profile("!migrate")` too
      (amended 2026-12-23: the job must not write users, and sn_migrate is not an application writer).
    - `AppGrantsFlywayCallback` (T-28) grants per-table privileges to the *runtime datasource user*, which in
      this job is sn_migrate itself. Amended 2026-12-23: new property `app.db.app-user` (set to
      `${APP_GRANTS_USER:sn_app}` in `application-migrate.yml`) names the serving user to grant, so the
      callback keeps granting sn_app and the same-user guard still protects every other profile.
    - `application.yml`: `spring.flyway.ignore-migration-patterns: "*:future"` (Flyway's default, written down because
      rollback relies on it), `out-of-order: false`, `validate-on-migrate: true`. Local development is unchanged: the
      app migrates at start.

**Frontend builds and Android app (N2)**
20. **Builds**, same commit:
    - **Web:** `VITE_API_BASE_URL=https://<apiHost>/api`, `VITE_CLIENT_KIND=WEB`, `VITE_SHOW_APK_LINK=1`,
      `SN_VERSION=<sha>`, `SWA_CONFIG=1`, `SWA_API_ORIGIN=https://<apiHost>` → `npm run build:web`.
    - **App:** same API address, `VITE_CLIENT_KIND=APP`, `VITE_APP_VERSION_CODE=<versionCode>` → `npm run build:app`,
      then `./gradlew assembleRelease -PsnVersionCode=<versionCode> -PsnVersionName=<versionName>` (unsigned).

    `versionCode` = **1000 + `<run>`** (always above legacy's `1`); `versionName` = `1.<yyyyMMdd>.<run>`. The Gradle
    build fails if either property is missing.
21. **Capacitor project** in `frontend/`:
    - `capacitor.config.ts`: `appId: 'com.ashtsiddhi.shreenidhifinance'`, `appName: 'Shreenidhi Finance'`,
      `webDir: 'dist-app'`, `server.androidScheme: 'https'`, **no `cleartext`**, `android.adjustMarginsForEdgeToEdge:
      'force'`, `plugins.SystemBars: { insetsHandling: 'css', style: 'LIGHT' }` (legacy, for T-06's bottom bar).
      **CapacitorHttp is not enabled**: calls use `fetch` with CORS, like the web.
    - `frontend/android/`: from `npx cap add android`, committed. `minSdk 24`, `targetSdk 36`,
      `android:usesCleartextTraffic="false"`, no release `signingConfig`. No keystore files in the repo (`.gitignore`
      and check C3).
    - App origin `https://localhost` is added to the Container App's `CORS_ALLOWED_ORIGINS` (rule 23; closes Known
      gap 4).
22. **Signing key: a new key** (owner, 2026-12-07). The legacy key is not looked for. Consequence: the new APK cannot
    install over the legacy app; each agent uninstalls the legacy app once, planned in T-31a. One-time
    `infra/azure/scripts/seed-android-keystore.sh` (HCM admin): generates a PKCS12 key with `keytool` (RSA 4096,
    validity 30 years, alias from `ANDROID_KEY_ALIAS`), stores `android-keystore` (base64), `android-keystore-password`,
    `android-key-password` in `kv-sn-prodd`; refuses if they exist; prints only the certificate SHA-256, which goes into
    repository variable `ANDROID_CERT_SHA256`.
    **Signing** (publish job): secrets read with `az keyvault secret show`, masked; keystore written to `$RUNNER_TEMP`
    and deleted in an `always()` step; `zipalign -p 4`; `apksigner sign`; `apksigner verify --print-certs` must show
    `ANDROID_CERT_SHA256`, else fail. Losing this key means every agent reinstalls again; the README says so (Key Vault
    soft delete and purge protection keep it, T-28 rule 16).
23. **Minimum app version, raised automatically with every release** (owner, 2026-12-07). The revision gets env var
    `APP_MIN_VERSION_CODE` = this release's `versionCode` (rule 11). The app sends `X-App-Version: <versionCode>` with
    T-04's `X-Client: APP`. `AppVersionFilter`, for every request except `OPTIONS` and `/actuator/**`:
    - `X-Client` ≠ `APP` (exact match, as T-04 rule 4) → pass;
    - `app.android.min-version-code` = 0 (default; local development) → pass;
    - `X-App-Version` missing, not a positive integer, or below the minimum → **426** problem body (T-00 rule 3)
      `code=APP_UPDATE_REQUIRED`, properties `minVersionCode`, `downloadUrl` (= `APP_DOWNLOAD_URL`). This includes
      `POST /api/auth/login`.

    No database setting and no migration: the value lives on the revision, so a rollback (rule 18) brings back that
    release's minimum with it.
24. **Frontend handling.** The API client (`shared/api/client.ts`, T-00/T-04) adds `X-App-Version` when
    `VITE_CLIENT_KIND=APP` (the app build fails if `VITE_APP_VERSION_CODE` is unset). Any 426 `APP_UPDATE_REQUIRED`
    clears the session and routes to public page **`/update-required`**: title "Update required", text "A new version
    of the app is available. Download and install it to continue.", button opening `downloadUrl` (Capacitor opens other
    hosts in the phone's browser). **Login page**, web build with `VITE_SHOW_APK_LINK=1` only: link "Download the
    Android app" → `/downloads/shreenidhi-finance.apk`. i18n keys (T-00): `app.update.title`, `app.update.body`,
    `app.update.download`, `login.downloadApp`.
25. **Static Web App config** (T-28 template `frontend/swa/staticwebapp.config.template.json`, changed):
    `navigationFallback.exclude` adds `/downloads/*`, `/version.json`; `mimeTypes` `.apk` →
    `application/vnd.android.package-archive`; route `/downloads/*` headers `Cache-Control: no-cache`,
    `Content-Disposition: attachment`; route `/version.json` `Cache-Control: no-cache`. `frontend/scripts/version-file.mjs`
    writes `dist/version.json` = `{"version": SN_VERSION, "builtAt": <ISO, IST>}` (`SN_VERSION` unset → `"local"`).

**Azure changes** (Bicep in `infra/azure/`, applied by an HCM admin with what-if, T-28 rule 24)
26. New module `modules/flyway-job.bicep`: Container Apps job **`caj-flyway-prod`** in `cae-sn-prod`, trigger
    `Manual`, parallelism 1, replica timeout 1200 s, retry limit 0, **0.5 vCPU / 1 GiB** (amended 2026-12-23: the
    live hand-built `caj-flyway-prod` runs 0.5/1Gi and Bicep must match it so an admin what-if shows no change;
    the original 1 vCPU / 2 GiB figure was never deployed), image = `apiImage`, identity
    `id-sn-app-prod` (AcrPull and Key Vault references, as T-28). Env: `SPRING_PROFILES_ACTIVE=prod,migrate`,
    `TZ=Asia/Kolkata`, `DB_HOST`, `DB_USER=sn_migrate`, `DB_PASSWORD` and `FLYWAY_PASSWORD` = secretref
    `db-migrate-password`, `FLYWAY_USER=sn_migrate`, `APPLICATIONINSIGHTS_CONNECTION_STRING`,
    `APPLICATIONINSIGHTS_ROLE_NAME=sn-migrate` (matches live).
27. `modules/containerapps.bicep` (T-28 rule 17 changed; revision mode is already `Multiple` since T-28): `FLYWAY_USER` /
    `FLYWAY_PASSWORD` **removed** from `ca-sn-api-prod` (the app no longer migrates); env adds `APP_VERSION`
    (= tag of `apiImage`), `APP_MIN_VERSION_CODE` (param `appMinVersionCode`, default `0`), `APP_DOWNLOAD_URL` =
    `https://<webHost>/downloads/shreenidhi-finance.apk`; `CORS_ALLOWED_ORIGINS` = `https://<webHost>,https://localhost`.
    Traffic is not written by Bicep (the pipeline owns it). `main.bicepparam` reads `apiImage` from `SN_API_IMAGE` and
    `appMinVersionCode` from `SN_APP_MIN_VERSION_CODE` (amended 2026-12-23: `SN_` prefix matches T-28's
    deploy-time variable convention); `scripts/live-image.sh` prints both live values, so an admin's
    infra deploy never changes the running version (README: export them before what-if).
28. Roles (`modules/identity.bicep`, `modules/rbac.bicep`), resource scope only:

    | Identity | Change | Scope |
    |---|---|---|
    | `id-sn-github-prod` | + federated credential subjects `repo:infinevocloud-HCM-Suite/Shreenidhi-microfin:ref:refs/heads/main` **and** `repo:Infinevo-Platform/Shreenidhi-microfin:ref:refs/heads/main` (jobs after `migrate` have no environment, as HCM; two organisations until the move is done, P-6) | — |
    | `id-sn-github-prod` | + Contributor on `acrsnprod` (for `az acr build` and the tag lock); keeps `AcrPush` from T-28 (`modules/rbac.bicep`, `rg-sn-prod` only, P-4) | `acrsnprod` |
    | `id-sn-github-prod` | + Contributor | `caj-flyway-prod` |
    | `id-sn-github-prod` | + Key Vault Secrets User, **per secret** | `kv-sn-prodd/secrets/android-keystore`, `…/android-keystore-password`, `…/android-key-password` |

    Secret-scope roles need the secrets to exist: README order is seed keystore, then deploy.
29. **Observability (A5):** `backend/appinsights/applicationinsights.json` adds `"customDimensions": { "app_version":
    "${APP_VERSION}" }`. Traces from the Flyway job carry role name `sn-migrate` (`APPLICATIONINSIGHTS_ROLE_NAME` on the
    job).

**CORS** (T-28 rule 8 changed)
30. Allowed request headers add **`X-Client`** (sent by T-04 on every call; missing in T-28) and **`X-App-Version`**.

**PR checks** (`pr-checks.yml`, new job `release-scripts`)
31. `actionlint` on all workflows; `shellcheck scripts/ci/*.sh infra/azure/scripts/*.sh`; verdict fixtures (test C2);
    repo check C3; `application-prod.yml` has `spring.flyway.enabled: false` and only `application-migrate.yml` enables
    it among the `prod*` profiles (as HCM's "spring.flyway confined" check).

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Release by hand: back up with `mysqldump`, stop the old backend, start the new jar (downtime) | `be-main/deploy/nonprod-2026-10-22/RUNBOOK.md:45`, `:48-49` | Backup first: **yes** (Azure on-demand). Manual with downtime: **no** |
| 2 | Rollback = stop the new backend, restore the dump, start the old backend | `be-main/deploy/nonprod-2026-10-22/RUNBOOK.md:57-60` | Changed: traffic back to the previous revision, no restore (rule 18) |
| 3 | Flyway applies migrations when the backend starts | `be-main/deploy/nonprod-2026-10-22/RUNBOOK.md:65`; `be-main/pom.xml:70-75` | Changed: separate Flyway job before the new revision (rule 19) |
| 4 | Android app id `com.ashtsiddhi.shreenidhifinance`, name "Shreenidhi Finance", web files from `dist` | `fe-main/capacitor.config.json:2-4` | Yes (rule 21) |
| 5 | Plain HTTP allowed in the app | `fe-main/capacitor.config.json:5-6`; `fe-main/android/app/src/main/AndroidManifest.xml:10` | **No** → HTTPS only (N2) |
| 6 | API calls through the native HTTP plugin | `fe-main/capacitor.config.json:12-13` | No → `fetch` + CORS |
| 7 | Edge-to-edge margins, system bars in CSS | `fe-main/capacitor.config.json:8-9`, `:15-17` | Yes |
| 8 | `minSdk 24`, `targetSdk 36` | `fe-main/android/variables.gradle:2`, `:4` | Yes |
| 9 | `versionCode 1`, `versionName "1.0"` | `fe-main/android/app/build.gradle:16-17` | No → per release (rule 20) |
| 10 | Release signing from a local `keystore.properties`, debug key if missing | `fe-main/android/app/build.gradle:3-7`, `:25-39` | No → new key in Key Vault, signed after approval, certificate checked (rule 22) |
| 11 | APK built on a developer PC (`build:release`) | `fe-main/package.json:15-16` | No → pipeline |
| 12 | Web menu "Download app" → `/downloads/shreenidhi-finance.apk`, hidden in the native app | `fe-main/src/components/common/Navbar.jsx:224-226`, `:262-263` | Yes, same path; link on the login page |
| 13 | Native detected with `Capacitor.isNativePlatform()` | `fe-main/src/hooks/useMobileApp.js:10` | Changed: build flag `VITE_CLIENT_KIND` (T-04) |
| 14 | No minimum app version | absence in `fe-main/src/api/axiosInstance.js` | No → minimum = latest release (rule 23; open-questions O3) |

## 4. Differs from legacy

| # | Legacy / review page / earlier spec / decision | New | Why |
|---|---|---|---|
| 1 | Manual jar with downtime | Pipeline: approval, backup, Flyway job, 0 % revision, traffic shift | Q8; architecture §11; HCM model |
| 2 | Review page: image on merge to an integration branch, auto-deploy to UAT | From green CI on `main`; no UAT | E1, Q8 |
| 3 | **Decision Q10**: run every Flyway script on an empty database **and on a copy of the previous production schema** | Empty database only: CI's Testcontainers run (`./mvnw verify`) applies every script, and the gate requires it green. **No previous-schema test**; the expand-then-contract rule (16) is checked by the reviewer | Owner, 2026-12-07: copy HCM exactly, which has no such test. **`docs/decisions.md` Q10 is re-worded at `/approve`** |
| 4 | Architecture §11 / T-28 rule 20: Flyway runs at app start as `sn_migrate` | Flyway only in `caj-flyway-prod`; the app has no Flyway credentials | HCM model; the old revision never runs migrations |
| 5 | T-28 rule 17: revision mode Single | Multiple, traffic owned by the pipeline | Needed for 0 % revisions and shift-back |
| 6 | Review page: signed build on a tag, Play Store | Every release, signed after approval, downloaded from the web portal | N2 |
| 7 | Legacy key; app updates in place | **New key**; agents uninstall the legacy app once | Owner, 2026-12-07 |
| 8 | No minimum version | Minimum = latest release's `versionCode`, automatic | Owner, 2026-12-07 (O3) |
| 9 | Cleartext, native HTTP | HTTPS, `fetch` + CORS origin `https://localhost` | N2; Known gap 4 |
| 10 | T-28 rule 8 CORS headers | + `X-Client`, `X-App-Version` | T-04 sends `X-Client`; T-28 missed it |
| 11 | T-28: `id-sn-github-prod` only federated to environment `production` | Also federated to `ref:refs/heads/main` | As HCM: jobs after `migrate` carry no environment, so the owner approves once |
| 12 | Review page: approver "two named people" | **Owner only** | Owner, 2026-12-07 |
| 13 | T-28 (2026-12-07) / Manager 26-row table (2026-12-18): own registry `acrsnprod`, image `sn-api` | Kept (`acrsnprod` in `rg-sn-prod`, image `sn-api:<tag>`, Front Door is the only shared resource) | P-4 (amended 2026-12-18) |
| 14 | One GitHub organisation in the federated credentials | Old and new organisation (`Infinevo-Platform`) until the repo move is complete | P-6 (owner, 2026-12-14) |

## 5. Database

**N/A — no Flyway migration.** T-30 changes no table. The minimum app version is an env var on the revision (rule 23),
not an `app_setting`.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| — | — | — |

Action seeds: **N/A** — no endpoint, no permission.

Data from legacy: **N/A** — nothing copied. Legacy app installs are replaced, not upgraded (rule 22).

## 6. Domain / DTOs

| Class / file | Package / path | New/Changed | Content |
|---|---|---|---|
| `AppVersionFilter` | `core.auth` | New | `OncePerRequestFilter`, rule 23; in `SecurityConfig` after the CORS filter and before token authentication (426 carries CORS headers and applies to login) |
| `AppVersionProperties` | `core.auth` | New | `@ConfigurationProperties("app.android")`: `long minVersionCode` (`APP_MIN_VERSION_CODE`, default 0), `String downloadUrl` (`APP_DOWNLOAD_URL`) |
| `MigrationRunner` | `common.config` | New | Rule 19 |
| `ProdStartupCheck` | `common.config` | Changed (T-28) | In `prod` without `migrate`: fails when `APP_DOWNLOAD_URL` is empty or not `https://` |
| `CorsConfig` | `common.web` | Changed (T-28) | Rule 30 |
| scheduling config | `common.jobs` (T-00) | Changed | `@Profile("!migrate")` |
| `application.yml`, `application-prod.yml`, `application-migrate.yml` | `backend/src/main/resources/` | Changed / Changed / New | Rule 19; `app.android.*` |
| `applicationinsights.json` | `backend/appinsights/` | Changed (T-28) | Rule 29 |
| `client.ts` | `frontend/src/shared/api/` | Changed | Rule 24 |
| `UpdateRequiredPage.tsx` | `frontend/src/features/core/app/` | New | Route `/update-required` |
| `LoginPage.tsx` | `frontend/src/features/core/auth/` | Changed (T-01) | Download link |
| `capacitor.config.ts`, `android/` | `frontend/` | New | Rule 21 |
| `version-file.mjs` | `frontend/scripts/` | New | Rule 25 |
| `staticwebapp.config.template.json` | `frontend/swa/` | Changed (T-28) | Rule 25 |
| `package.json` | `frontend/` | Changed | `@capacitor/core`, `@capacitor/android`, `@capacitor/cli` 8.x pinned; scripts `build:web` = `vite build && node scripts/version-file.mjs && node scripts/swa-config.mjs`, `build:app` = `vite build --outDir dist-app && cap sync android` |

Layering note (amended 2026-12-23): `SecurityConfig` and `ProdStartupCheck` (`common`) import `AppVersionFilter` /
`AppVersionProperties` from `core.auth` — the first `common` → `core` dependency in main sources. Accepted for now
because this spec itself places the filter in `core.auth` and wires it in `common`; no module-boundary rule
(`business` ↔ `group`) is affected. Moving the two classes to `common` is a candidate cleanup for a later ticket.

426 problem body (T-00 format):

```json
{ "type": "about:blank", "status": 426, "title": "App update required", "code": "APP_UPDATE_REQUIRED",
  "detail": "This app version is no longer supported.", "minVersionCode": 1042,
  "downloadUrl": "https://app.example.test/downloads/shreenidhi-finance.apk", "requestId": "…" }
```

## 7. Endpoints

**No new endpoint and no new action code.** Changed behaviour of every existing endpoint (rule 23):

| Method | Path | Action (`hasAuthority`) | Request | Response | Errors |
|---|---|---|---|---|---|
| any | `/api/**` incl. `POST /api/auth/login` | unchanged | `X-Client: APP`, `X-App-Version` | unchanged | **426** `APP_UPDATE_REQUIRED` below the minimum |

The filter reads only headers and configuration; the acting user is unaffected.

## 8. Service logic

**Repository layout (new / changed):**

```
.github/workflows/deploy.yml           # jobs gate → build → migrate → release → health → shift → verify → publish
.github/workflows/rollback.yml         # rule 18
.github/workflows/pr-checks.yml        # push to main (rule 2); job release-scripts (rule 31)
scripts/ci/flyway-verdict.sh           # rule 10.5
scripts/ci/fixtures/flyway/*.log       # synthetic Flyway logs for test C2
scripts/ci/wait-revision.sh            # rule 12
scripts/ci/sign-apk.sh                 # rule 22
scripts/ci/smoke.sh                    # rule 17.3
infra/azure/modules/flyway-job.bicep   # rule 26
infra/azure/modules/containerapps.bicep, identity.bicep, rbac.bicep, main.bicep, main.bicepparam   # rules 27–28
infra/azure/scripts/live-image.sh      # rule 27
infra/azure/scripts/seed-android-keystore.sh  # rule 22
infra/azure/README.md                  # release set-up; infra deploy with SN_API_IMAGE / SN_APP_MIN_VERSION_CODE
docs/runbooks/release.md               # approve, read the summary, rollback, what each failure means
docs/runbooks/release-recovery.md      # a Flyway script failed half-way: fix forward; last resort restore pre-<sha7>
```

**Job graph** (each job `needs` the one above, so a failure stops where it happens):
`gate` → `build` → `migrate` (environment `production`, owner approval) → `release` → `health` → `shift` → `verify`
→ `publish`. Permissions per job: `contents: read`, `id-token: write`; `gate` adds `actions: read`; `publish` has
`contents: write`.

**One-time set-up (README), HCM admin and repo admin:**
1. `seed-android-keystore.sh`; put the printed SHA-256 in `ANDROID_CERT_SHA256`.
2. `export SN_API_IMAGE SN_APP_MIN_VERSION_CODE` from `live-image.sh`; what-if; deploy (rules 26–28).
3. Repo settings: environment `production` → required reviewer the owner, branches `main`; repository variables
   `AZURE_CLIENT_ID` (`id-sn-github-prod`), `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `API_HOST`, `WEB_HOST`,
   `ANDROID_KEY_ALIAS`, `ANDROID_CERT_SHA256`. Identifiers only; **no GitHub secrets** (T-28 rule 16). The ids survive the
   subscription and tenant display-name change (P-1) and the repository transfer to `Infinevo-Platform` (P-6); repository
   variables and environments move with the repo. Nothing in the workflows names the organisation.
4. First release by `workflow_dispatch`. `prev` is the T-28 revision (placeholder or first image).

**Normal release:** owner confirms moving `develop` to `main` → CI green on `main` → `gate`, `build` (~10 min) → owner
reads the summary and approves → `migrate` … `publish` (~15 min) → release recorded.

## 9. Screens

| Item | Detail |
|---|---|
| Screen | `frontend/src/features/core/app/UpdateRequiredPage.tsx` (new); `features/core/auth/LoginPage.tsx` (link) |
| Route + required action | `/update-required`: public, no action. Login page: public (unchanged) |
| Menu entry | None |
| Replaces legacy screens | Legacy navbar "Download app" (`fe-main/src/components/common/Navbar.jsx:224-270`) |

## 10. Edge cases

- **CI not green for the sha** (dispatch): the gate fails; nothing built.
- **Docs-only commit on `main`:** the gate stops it (rule 2); no approval asked.
- **Approval never given:** the run waits (GitHub limit 30 days), then fails; production untouched.
- **Flyway job fails or applies nothing it should** (rule 10.5): no revision is created; the old version keeps serving
  the schema as Flyway left it. MySQL DDL is not transactional, so a half-applied script is fixed forward with a new
  script; restore from `pre-<sha7>` is the last resort (`release-recovery.md`).
- **New revision never healthy:** deactivated; old revision keeps 100 %. The schema has already moved forward, which
  rule 16 makes safe.
- **Shift or verify fails:** traffic is shifted back inside the job (rules 13–14).
- **Rollback after a contract change** (a later script dropped something): the old revision fails health; the rollback
  stops and current traffic is unchanged.
- **Minimum raised before the new APK is downloadable:** between `shift` and `publish` (a few minutes) the app gets
  426 with a link that still serves the previous APK. Agents who download in that window get the old APK and are
  refused again; the update page says "try again in a few minutes" when the downloaded version is still refused.
  Releases are approved by the owner at a time of their choosing (rule 5).
- **Backend-only release:** still raises the minimum, so agents update after every release. Accepted (owner,
  2026-12-07).
- **Rollback and the APK:** the rolled-back revision's minimum is lower, so newer installed APKs keep working; the
  release's web zip brings its older APK back to the download link.
- **Legacy app on agents' phones:** different key, so Android refuses the new APK as an update; uninstall first (T-31a
  plan). The legacy app does not send `X-Client`, and it calls the legacy server anyway.
- **Wrong signing key:** certificate check fails in `publish`; backend already live (safe); fix and re-run `publish`.
- **Two runs close together:** the second waits (rule 4); the owner rejects the older one waiting for approval.
- **Image tag already in ACR** (re-run): build skipped (rule 6); the tag is locked.
- **Infra deploy by an admin:** uses the live image and minimum (rule 27), so it never changes the running version;
  Bicep writes no traffic.
- **OIDC token expiry** during a long ACR build: second login (rule 6).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `AppVersionFilterTest` (MockMvc standalone) | min 0, `X-Client: APP`, no version → 200 |
| U2 | `AppVersionFilterTest` | min 1042: `APP` + `1042` or `1050` → 200; `APP` + `1041` → 426 `APP_UPDATE_REQUIRED`, `minVersionCode 1042`, `downloadUrl`; `APP` + missing / `abc` / `-1` → 426 |
| U3 | `AppVersionFilterTest` | min 1042: `X-Client: WEB`, missing, or `app` (lower case), no version → 200; `OPTIONS` with `APP` → passes; `/actuator/health/readiness` with `APP` → passes |
| U4 | `ProdStartupCheckTest` (extends T-28 U4) | `prod`: `APP_DOWNLOAD_URL` empty → fails naming it; `http://…` → fails; `https://…` → starts. `prod,migrate`: starts without it |
| U5 | `CorsConfigTest` (extends T-28 U1) | pre-flight from `https://localhost` requesting `x-client, x-app-version, authorization` → 200, all allowed |

**Backend integration (Testcontainers MySQL 8.4)**: no new endpoint, so no new 403 rows.
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Start with profiles `prod,migrate` on an empty database (users from `db-users.sql`, `DB_SSL_MODE=REQUIRED`) | — | Flyway applies all scripts as `sn_migrate`; log has `Successfully applied N migration`; no web port opened; no scheduled job ran; process exit code 0 |
| I2 | Same again on the migrated database | — | exit 0; log has `Successfully validated`, `is up to date`, `Current version of schema … <n>` |
| I3 | Start with profile `prod` (as `sn_app`, no `FLYWAY_*`) on the migrated database | — | starts; readiness UP; `flyway_schema_history` unchanged |
| I4 | Start `prod` on a database whose history has an extra applied `V999` not on the classpath, with `spring.flyway.enabled=true` | — | context starts (future migration ignored, rule 19) |
| I5 | `POST /api/auth/login`, `X-Client: APP`, `X-App-Version: 1041`, `Origin: https://localhost`, `APP_MIN_VERSION_CODE=1042` | anonymous | 426 body as section 6; `Access-Control-Allow-Origin: https://localhost`; no `login_audit` row |
| I6 | Same with `X-App-Version: 1042` | person | passes the version filter: 401 `BAD_CREDENTIALS` for an unseeded user, not 426 (amended 2026-12-23: proves the filter lets a current version through to the login flow; the full 200 login is already covered by T-01's `AuthIntegrationTest`) |
| I7 | `GET` a T-00 test endpoint with token, `X-Client: APP`, version 1041 | user with the action | 426 (filter before authorisation) |

**CI / pipeline checks**
| ID | Where | Expected |
|---|---|---|
| C1 | `release-scripts`: `actionlint`; `shellcheck` on `scripts/ci/*.sh`, `infra/azure/scripts/*.sh` | zero findings |
| C2 | `release-scripts`: `flyway-verdict.sh` on fixtures — (a) `Succeeded` + `Successfully applied 3 migrations` → 0; (b) `Succeeded` + `No migration necessary` only → 1, names `no-migrations-found`, `no-current-version-line`; (c) `Successfully validated 0` + up to date → 1; (d) `Current version of schema: << Empty Schema >>` → 1; (e) validated 12 + `is up to date` + `Current version of schema …: 12` → 0 with warning "APPLIED NOTHING"; (f) status `Failed` with an applied line → 1 | as stated |
| C3 | `release-scripts`: no `*.jks`, `*.p12`, `*.keystore`, `keystore.properties` in the repo; `AndroidManifest.xml` `usesCleartextTraffic="false"`; `capacitor.config.ts` has no `cleartext` and has the legacy `appId`; Flyway confined (rule 31) | as stated |
| C4 | App build: `./gradlew assembleRelease -PsnVersionCode=1001 -PsnVersionName=1.20261207.1` (developer machine or CI) | unsigned APK; `aapt dump badging` shows the package and `versionCode 1001`; without the properties the build fails |

**Playwright (`frontend/e2e/T-30-app-release.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | anonymous | web build with `VITE_SHOW_APK_LINK=1`; open `/login` | link "Download the Android app", `href=/downloads/shreenidhi-finance.apk` |
| P2 | anonymous | web build without it | no link |
| P3 | anonymous | app build (`VITE_CLIENT_KIND=APP`, `VITE_APP_VERSION_CODE=1042`, Playwright project `app`); submit login (mocked API) | request has `X-Client: APP`, `X-App-Version: 1042`; no download link |
| P4 | anonymous | app build; mocked login returns 426 `APP_UPDATE_REQUIRED` | `/update-required` with i18n title and a button to `downloadUrl`; no session in `localStorage` |
| P5 | logged-in user | app build; a later mocked call returns 426 | session cleared, `/update-required` shown |
| P6 | — | `swa-config.mjs` and `version-file.mjs` with `SN_VERSION=abc123` into a temp `dist/` | fallback excludes `/downloads/*`, `/version.json`; `.apk` MIME; `/downloads/*` no-cache + attachment; `version.json` = `abc123` |
| P7 | — | app build without `VITE_APP_VERSION_CODE` | exits non-zero naming the variable |

**Manual (production; owner + HCM admin + developer; results in the README run log)**
| ID | Steps | Expected |
|---|---|---|
| M1 | First release by dispatch | gate and build pass; owner asked to approve; after approval: backup `pre-<sha7>-…` in `az mysql flexible-server backup list`; Flyway job `Succeeded` with verdict A; new revision 100 %, old deactivated; `version.json` = sha; GitHub release with 3 assets |
| M2 | Dispatch on a sha whose CI failed | gate fails; nothing built |
| M3 | Second release with one new script; call `/actuator/health/readiness` every second during it | no failed call; old revision deactivated at the end |
| M4 | **Rollback practice:** `rollback.yml` with the first release's tag | previous version live within 5 min of approval; `version.json` = old sha; App Insights `app_version` = old sha |
| M5 | Admin infra what-if with the values from `live-image.sh` | no change to image, minimum or traffic |
| M6 | Phone: uninstall legacy app; download the APK from the login page; install; log in | works over HTTPS |
| M7 | After the next release, open the old APK | update page; button opens the browser on the new APK; after install, login works |
| M8 | Restore practice from a `pre-<sha7>` backup (`release-recovery.md`: restore to a new server, check `flyway_schema_history`, delete it) | restored; result logged |
| M9 | Push a docs-only commit to `main` | CI runs; the deploy gate stops it; no approval asked |

## 12. Rollback

- **Code:** revert the PR. Releases go back to T-28's manual steps. Note: with the app's Flyway disabled in `prod`
  (rule 19), reverting also restores T-28's migrate-at-start and its `FLYWAY_*` env; apply the Bicep revert first.
- **DB:** no migration; nothing to undo.
- **Azure:** revert the Bicep change, what-if, apply (T-28 rule 24): `caj-flyway-prod`, the extra roles and the `main`
  federated credential go; revision mode back to Single.
- **Data impact:** none. Images, backups and GitHub releases stay. Installed APKs keep working once
  `APP_MIN_VERSION_CODE` is back to 0.

## 13. Docs to update (docs-sync)
- [x] `docs/decisions.md` Q10: "Empty database in CI; no previous-schema test; expand-then-contract checked at review" (owner, 2026-12-07) — done at `/approve` (2026-12-07)
- [ ] `docs/base/database.md`: N/A (no table change); note Flyway runs only in `caj-flyway-prod` in production
- [ ] `docs/base/api.md`: 426 `APP_UPDATE_REQUIRED`; headers `X-App-Version`; CORS headers `X-Client`, `X-App-Version`; origin `https://localhost`
- [ ] `docs/base/screens.md`: `/update-required`; login download link
- [ ] `docs/architecture.md` §11: release flow as built (HCM model, Flyway job, 0 % revision, shift, owner approval, rollback by traffic); remove "Today only the pull-request checks exist"; §9: pipeline builds and signs the APK; new key
- [ ] `docs/developer-setup.md`: `build:app` and the Android SDK; profile `migrate`; expand-then-contract rule for migrations
- [ ] T-28 spec cross-refs: revision mode Multiple; `FLYWAY_*` moved to the job; CORS headers; `main` federated credential; Known gap 4 closed
- [ ] `docs/KNOWN_GAPS.md`: remove row 4
- [ ] `CHANGELOG`

## 14. Assumptions

1. HCM Suite's `deploy.yml` and `flyway-job.bicep` are the model; differences are only those in section 1's table
   (SWA frontend, backup, APK, one environment).
2. GitHub-hosted `ubuntu-latest` runners have Node 24, Java 21 (setup-java) and the Android SDK with
   `zipalign`/`apksigner`; versions pinned in the workflow.
3. The legacy app is uninstalled from agents' phones at the switch (T-31a), because of the new key.
4. The owner's GitHub account is the only required reviewer; the owner accepts approving every release and rollback.
5. Agents update the APK after every release, including backend-only ones (automatic minimum).
6. Legacy app icons and splash images (`fe-main/icons`, `fe-main/assets`) are brand assets, copied into
   `frontend/assets/` and generated with `@capacitor/assets`.
7. The download link sits on the login page only.

## 15. Open questions

All five answered by the owner on 2026-12-07:

| # | Question | Answer |
|---|---|---|
| 1 | Legacy Android signing key | **New key now.** Agents uninstall the legacy app once (rule 22) |
| 2 | Q10 "copy of the previous production schema" | **Copy HCM exactly:** Flyway in its own Container Apps job, strict log verdict, 0 % revision and shift; no previous-schema test (section 4 row 3) |
| 3 | Who approves releases and rollbacks | **Owner only** (rule 9) |
| 4 | Raise the minimum app version by hand or with each release | **Automatic with each release** (rule 23) |
| 5 | Release window | **No block** (rule 5) |
