# T-28 — Azure production for the new app

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D4 in `docs/order-of-work.md`) |
| Loan type | Core (infrastructure; serves both loan types) |
| Branch | `feature/T-28-azure-production` (from `develop`) |
| PR | #… |
| Depends on | **T-00** (request id, health probes, `SecurityConfig`, safe logging, IST clock): spec approved; **`/deliver T-28` waits until T-00 is MERGED** (owner, 2026-12-07: spec now, build after T-00). Decisions **7, N1, E1, Q8, Q9, Q10, O5, A3, A5, A6**: all DECIDED (7, Q10, O5 on 2026-12-07) |
| Approved by / date | Owner, 2026-12-07 |
| Amended | **2026-12-14 (owner):** shared-platform decisions **P-1 to P-8** (`docs/decisions.md`). Shared registry `crinfinevo` replaces `acrsnprod`; the firewall alert reads the subscription Activity Log in `law-infinevo-shared`; `id-sn-github-prod` trusts the repo under both GitHub organisations. Rules 5, 17, 21, 23, section 4, section 8, assumptions 9 and 11, question 8 |

## 1. Requirement

The new app needs a production home on Azure. Only the new app moves (N1). There is one environment, production (E1). Releases go out only after a named person approves (Q8).

**Kept simple on purpose** (owner, 2026-12-07): no Front Door, no virtual network, no subnets, no private endpoints, no jump machine. The InvoiceLLM set-up is the model. Each resource has its own public endpoint, closed by its own firewall and by Entra ID roles. An admin opens the database firewall for their own IP from the IDE when they need to, does the work, and closes it again. Front Door and a virtual network can be added later if needed (section 4, "Adding the network later").

The work covers:

- the backend as a Docker image;
- every Azure resource described as Bicep code in this repo (`infra/azure/`);
- a MySQL database behind a firewall, with daily backups and a read replica for reports (A3);
- secrets in Key Vault;
- the backend on its own HTTPS address and the web screens on Static Web Apps;
- monitoring into Application Insights with the request id on every trace (A5);
- alert e-mails and a monthly cost alert;
- an "open firewall → work → close firewall" routine for admins, which is also the route for approved read-only support checks (O5).

The resources go into a **new resource group in the existing HCM Suite subscription (InvoiceLLM)** (decision 7, 2026-12-07). The HCM Suite admins are the admins and release approvers for this group too. They are referenced as an Entra group passed in at deploy time, so no names or e-mail addresses are kept in the repo.

**Who uses it:**
- HCM Suite admins deploy and run it.
- T-30 builds the release pipeline on top of it.
- T-29 puts customer files in its storage account.
- T-26 points `reports` at its read replica.
- T-31 does the go-live into it.

**Not in T-28:**
- The release pipeline (image per merge, approval, backup before release, rollback, the Flyway tests of Q10) is **T-30**.
- The temporary trial environment is left to **T-31a** (Q9, 2026-12-07). The templates take an `env` name parameter, so T-31a can create a short-lived copy from the same code.
- Customer data is not loaded until go-live (T-31). Until then production holds only the Flyway-created empty schemas.

## 2. Business rules

Naming: `<env>` = `prod`. Two public addresses, both deploy parameters, settled before the first production build (open question 3):
- `<webHost>` for the screens, e.g. `app.<domain>`;
- `<apiHost>` for the API, e.g. `api.<domain>`.

**Placement and cost**
1. Every resource sits in **one resource group `rg-sn-prod`** in the HCM Suite subscription, region **Central India** (`centralindia`). The only exception is the Static Web App (rule 18). The Bicep is **resource-group scoped**: it never deploys to, reads or changes another resource group or the subscription (the subscription is shared with HCM Suite).
2. Every resource carries the tags `app=shreenidhi-microfin`, `env=<env>`, `owner=shreenidhi`, `ticket=T-28`. This lets the shared subscription's bill be split by tag and by resource group.
3. A **budget** `budget-sn-prod` on the resource group, monthly. The amount comes from parameter `monthlyBudget` (set at deploy time, owner 2026-12-07; no default). It e-mails `alertEmails` at 80 % and 100 % actual spend and at 100 % forecast.

**Network and access (no virtual network)**
4. **MySQL** (primary and replica):
   - *public access* mode with firewall rules;
   - the only standing rule is `AllowAzureServices` (`0.0.0.0`–`0.0.0.0`), so the Container App can connect, because a Container App without a virtual network has no fixed outbound IP;
   - every connection needs TLS (`require_secure_transport=ON`) and a MySQL user and password;
   - no developer or office IP is allowed at rest.
5. **Admin firewall routine** (owner, 2026-12-07). `infra/azure/scripts/db-firewall.sh`, run by an HCM admin from the IDE terminal (`az` logged in as themselves):

   | Command | What it does |
   |---|---|
   | `open [primary\|replica\|both]` | Finds the caller's public IP (`https://api.ipify.org`) and adds rule `admin-<yyyyMMddHHmm>` for that `/32`. Prints only the rule name. Default target `replica` |
   | `close` | Removes every rule whose name starts with `admin-` on both servers |
   | `status` | Lists the rules. Exits 1 if any `admin-` rule exists |

   The admin runs `open`, does the work (e.g. `mysql` as `sn_report` on the replica), then runs `close`. The script registers `close` on `EXIT` and `INT`, so an interrupted session still closes the firewall.
   A nightly safety net, `alert-sn-db-firewall-open`, e-mails the admins when any `admin-` rule is older than 12 hours. It is a Log Analytics query on the Activity Log, `Microsoft.DBforMySQL/flexibleServers/firewallRules/write` with no matching delete. The subscription's Activity Log is exported once, to the shared workspace **`law-infinevo-shared`** in `rg-infinevo-shared` (P-8), so the alert rule (in `rg-sn-prod`) queries that workspace, filtered on `resourceGroup == 'rg-sn-prod'`. `log-sn-prod` carries only the app's own telemetry. The query needs *Log Analytics Reader* on `law-infinevo-shared` for the alert rule's identity, granted by an admin (rule 21).
6. **Key Vault and storage** keep public endpoints. They are protected by **Entra ID roles only**:
   - Key Vault: RBAC mode, no access policies.
   - Storage: `allowSharedKeyAccess=false`, `allowBlobPublicAccess=false`, TLS 1.2.

   Only the identities and the admin group of rule 21 can read or write. No network firewall is set on either, because a Container App without a virtual network has no fixed IP to allow.
7. **Backend address.** Container App `ca-sn-api-prod` has external ingress, HTTPS only (HTTP is refused, not redirected), TLS 1.2 minimum, and custom domain `<apiHost>` with an Azure-managed certificate. Nothing else stands in front of it.
8. **CORS.** The screens (`https://<webHost>`) call the API on `https://<apiHost>`, a different origin. This changes T-01 assumption 10 (same origin); see section 4.
   - The backend allows only the origins listed in `CORS_ALLOWED_ORIGINS` (comma-separated).
   - Methods `GET, POST, PUT, PATCH, DELETE, OPTIONS`.
   - Request headers `Authorization, Content-Type, X-Request-Id, Accept-Language`. The response header `X-Request-Id` is exposed.
   - No credentials (the token is a Bearer header, T-01). Pre-flight is cached for 1 h.
   - In profile `prod`, every origin must start with `https://`, and the app refuses to start when the list is empty.
   - Production value: `https://<webHost>`. T-30 adds the Android app origin (Known gap 4).
9. **No web firewall.** Abuse protection is what the app already has: T-01 lockout after 5 failed logins per account, and short tokens (T-04). Rate limiting at the edge comes with Front Door if it is added later.
10. **Support access to production data (O5).**
    - Only an HCM admin can open the database firewall (rule 5), because it needs Contributor on the MySQL server. So every support check goes through an admin, by approval.
    - Support reads data as MySQL user `sn_report` **on the read replica only**.
    - MySQL audit logging records every connection (rule 15).
    - The Activity Log records every firewall rule opened and closed.

**Database**
11. MySQL Flexible Server `mysql-sn-prod`:
    - MySQL **8.4**, General Purpose `Standard_D2ads_v5`, 64 GiB storage with auto-grow and auto-scaling IOPS.
    - Server parameters: `lower_case_table_names=1` (set at creation; cannot be changed later), `character_set_server=utf8mb4`, `collation_server=utf8mb4_0900_ai_ci`, `time_zone=+05:30`, `require_secure_transport=ON`, `tls_version=TLSv1.2,TLSv1.3`, `sql_generate_invisible_primary_key=OFF`. These match `infra/docker-compose.yml`.
    - Databases `sn_core`, `sn_business`, `sn_group` (utf8mb4 / `utf8mb4_0900_ai_ci`).
    - High availability **off** (owner, open question 2). Maintenance window Sunday 03:00 IST (UTC Saturday 21:30).
12. **Backups (O5):**
    - Automatic daily backups kept **35 days**, with point-in-time restore.
    - **Geo-redundant backup on** (copy in South India, the paired region; A6). This can only be set at creation.
    - A **restore test every month** follows `docs/runbooks/restore-test.md`: restore to a new server, open its firewall for the admin, run the check script, delete the server, record the result.
13. **Read replica** `mysql-sn-prod-replica` (A3): same region, same SKU, same firewall rule set. Reports (T-26) and support read it, never the primary.
14. **Three database users**, created by `infra/azure/sql/db-users.sql`. The admin runs it once from the IDE through `db-firewall.sh open primary`; `create-db-users.sh` reads the passwords from Key Vault into mysql session variables, so they never appear on screen or in a file.
    - `sn_migrate`: all privileges on the three schemas. Runs Flyway.
    - `sn_app`: `SELECT, INSERT, UPDATE, DELETE` on the three schemas, no DDL. The application uses it.
    - `sn_report`: `SELECT, SHOW VIEW` on the three schemas, for reports and support.

    All are `REQUIRE SSL`. Users replicate to the replica. The **A2 immutability grants are T-07's**: after the first Flyway run, the admin runs **the same grant file T-07 ships for local MySQL** against production. One source, no drift (Known gap 3).

    The server admin login `snadmin` (Key Vault secret `mysql-admin-password`) is used only for this and for break-glass. The Entra admin of the server is the HCM admin group `adminGroupObjectId`.
15. MySQL logs go to Log Analytics: `audit_log_enabled=ON`, `audit_log_events=CONNECTION`, and the slow query log (`long_query_time=2`). Query text is not audited, so no customer data lands in the log.

**Secrets**
16. Key Vault `kv-sn-prod`:
    - RBAC mode, purge protection on, soft delete 90 days, `enabledForTemplateDeployment=true` so Bicep can read `mysql-admin-password` with `getSecret`.
    - Secrets (names fixed): `mysql-admin-password`, `db-migrate-password`, `db-app-password`, `db-report-password`, `app-jwt-secret` (T-01), `file-store-signing-key` (T-00).
    - Later tickets add their own secrets, for example the mail key and the temporary bootstrap-admin password at go-live.
    - Values are created by `infra/azure/scripts/seed-secrets.sh` (`az keyvault secret set`, run by an admin holding *Key Vault Secrets Officer*):
      - random, 48 alphanumeric characters (the JWT secret is 48 random bytes, base64);
      - **existing secrets are never overwritten**;
      - nothing is printed.

    The Container App reads secrets through **Key Vault references**, using its user-assigned identity `id-sn-app-prod` (*Key Vault Secrets User*). They reach the app as environment variables (section 6). No secret is in GitHub, the repo, the image or a Bicep parameter file.

**Backend container**
17. Container Apps environment `cae-sn-prod`:
    - workload profile *Consumption*, **no virtual network**;
    - logs go to `log-sn-prod`.

    Container App `ca-sn-api-prod`:
    - **1 vCPU, 2 GiB**; min replicas **1**, max **2** (HTTP scale rule, 50 concurrent requests). A7: stateless, and every lock is in the database.
    - Revision mode Single; T-30 may change it.
    - Target port 8080.
    - Image `crinfinevo.azurecr.io/shreenidhi/sn-api:<git-sha>` from the shared registry **`crinfinevo`** (`rg-infinevo-shared`, P-4), pulled with `id-sn-app-prod` (*AcrPull*). Shreenidhi images live only under the `shreenidhi/` repository path.

    Probes:
    - startup `/actuator/health/liveness` (period 10 s, failure threshold 30, so Flyway has 5 minutes);
    - liveness `/actuator/health/liveness` (period 30 s, threshold 3);
    - readiness `/actuator/health/readiness` (period 10 s, threshold 3). Readiness includes the database.

**Frontend hosting**
18. Static Web App `swa-sn-web-prod`, plan **Standard**, custom domain `<webHost>`. Its location parameter defaults to `eastasia`, because Static Web Apps has no Indian region. It holds only the built JS, CSS and images; no customer data. API calls go straight from the browser to `<apiHost>` in Central India, never through the Static Web App (A6).
    - The build writes `dist/staticwebapp.config.json` from the template `frontend/swa/staticwebapp.config.template.json` with `frontend/scripts/swa-config.mjs`, using `SWA_API_ORIGIN` (`https://<apiHost>`). The build fails if it is unset when `SWA_CONFIG=1`.
    - Contents:
      - SPA fallback to `/index.html`, excluding `/assets/*`;
      - `Cache-Control: no-cache` on `/index.html` and `public, max-age=31536000, immutable` on `/assets/*`;
      - global headers: `Strict-Transport-Security: max-age=31536000; includeSubDomains`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: same-origin`, `Content-Security-Policy: default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; connect-src 'self' <SWA_API_ORIGIN>; frame-ancestors 'none'; base-uri 'self'; form-action 'self'`.

**Image, profile, observability**
19. **Docker image** (`backend/Dockerfile`, multi-stage):
    - The build stage uses `eclipse-temurin:21-jdk` and `./mvnw -q -DskipTests package`, then extracts the jar with `-Djarmode=tools extract --layers --launcher`.
    - The runtime stage uses `eclipse-temurin:21-jre-noble`, adds `tzdata`, sets `TZ=Asia/Kolkata`, and runs as **non-root** user `app` (uid 10001).
    - It adds the **Application Insights Java agent 3.x** at a pinned version, checked against a pinned SHA-256 at build time.
    - JVM: `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=Asia/Kolkata -javaagent:/opt/appinsights/agent.jar`.
    - No secrets, no `.env`, and no test resources in the image (`backend/.dockerignore`). Base images are pinned by digest.
20. **Production profile** `application-prod.yml` (section 6), selected with `SPRING_PROFILES_ACTIVE=prod`:
    - TLS to MySQL with identity check (`sslMode=VERIFY_IDENTITY`; Azure's CA is in the JRE trust store);
    - Flyway runs as `sn_migrate`, the app runs as `sn_app`;
    - graceful shutdown (30 s); `forward-headers-strategy: framework` (the Container Apps ingress sets `X-Forwarded-*`);
    - health details never shown;
    - **no request or payload logging**: the legacy `CommonsRequestLoggingFilter` is not recreated, and an integration test asserts that no `AbstractRequestLoggingFilter` bean exists;
    - `org.springframework.web` at WARN.

    Application Insights `appi-sn-prod` is workspace-based, on `log-sn-prod` (Log Analytics, **90 days**). The agent configuration `backend/appinsights/applicationinsights.json` is copied into the image:
    - role name `sn-api`;
    - sampling 100 %, except requests to `/actuator/health/**` at 0 %;
    - **log capture off**: logs go only through the container console, which is masked by T-00's `PiiMaskingConverter`, into `ContainerAppConsoleLogs`. This is because the agent would capture log messages before masking;
    - a telemetry processor **deletes `url.query`** from request and dependency telemetry, so phone or Aadhaar search values never reach telemetry;
    - SQL statements keep the agent's default sanitising.

    `RequestIdFilter` (T-00) adds the request id to the current span as attribute **`sn.request_id`** (OpenTelemetry API; no-op without the agent).

**Roles and alerts**
21. Managed identities and roles. All are scoped to the resource named; **nothing at subscription scope**.

| Identity / group | Role | Scope |
|---|---|---|
| `id-sn-app-prod` (user-assigned, used by the Container App) | AcrPull | `crinfinevo` (registry in `rg-infinevo-shared`; repository condition `shreenidhi/*` where ABAC is available, else registry scope, accepted P-4) |
| `id-sn-app-prod` | Key Vault Secrets User | `kv-sn-prod` |
| `id-sn-app-prod` | Storage Blob Data Contributor | `stsndocsprod` (used from T-29) |
| `id-sn-github-prod` (user-assigned; **two** federated credentials for environment `production`: subject `repo:infinevocloud-HCM-Suite/Shreenidhi-microfin:environment:production` and `repo:Infinevo-Platform/Shreenidhi-microfin:environment:production`, so the GitHub organisation move (P-6) never breaks a release; the old one is removed in the platform clean-up) | AcrPush | `crinfinevo` |
| `alert-sn-db-firewall-open` (alert rule identity) | Log Analytics Reader | `law-infinevo-shared` |
| `id-sn-github-prod` | Container Apps Contributor | `ca-sn-api-prod` |
| `id-sn-github-prod` | Contributor | `mysql-sn-prod` (on-demand backup before a release, T-30) |
| `id-sn-github-prod` | Contributor | `swa-sn-web-prod` (deploy token read at run time, T-30) |
| `adminGroupObjectId` (HCM Suite admins) | Key Vault Secrets Officer | `kv-sn-prod` |

HCM admins already hold Contributor or Owner on the subscription (assumption 1), which covers opening and closing the MySQL firewall.

The two roles on `crinfinevo` and the one on `law-infinevo-shared` are in another resource group. They are not in this repo's Bicep (whose scope is `rg-sn-prod`); `infra/azure/scripts/shared-roles.sh` prints the three `az role assignment create` commands and a *User Access Administrator* on the subscription runs them once (section 8, step 3a).

22. **Delete locks** (`CanNotDelete`) on `mysql-sn-prod`, `mysql-sn-prod-replica`, `kv-sn-prod` and `stsndocsprod`.
23. Action group `ag-sn-prod` e-mails the addresses in parameter `alertEmails`. The list is supplied at deploy time and never committed.

| Alert | Signal | Condition | Severity |
|---|---|---|---|
| `alert-sn-api-down` | Standard availability test from 3 locations on `https://<apiHost>/actuator/health/readiness` (`SSLCheck: true`, `SSLCertRemainingLifetimeCheck: 7`) | 2 locations fail for 5 min (or TLS cert ≤ 7 days) | 0 |
| `alert-sn-web-down` | Standard availability test on `https://<webHost>/` (`SSLCheck: true`, `SSLCertRemainingLifetimeCheck: 7`) | 2 locations fail for 5 min (or TLS cert ≤ 7 days) | 1 |
| `alert-sn-api-errors` | App Insights failed requests (5xx) | > 10 in 5 min | 1 |
| `alert-sn-api-slow` | App Insights server response time | average > 2 s over 15 min | 2 |
| `alert-sn-api-restarts` | Container App `RestartCount` | > 3 in 15 min | 1 |
| `alert-sn-db-storage` | MySQL `storage_percent` | > 80 % | 1 |
| `alert-sn-db-cpu` | MySQL `cpu_percent` | > 80 % for 30 min | 2 |
| `alert-sn-db-replica-lag` | Replica `replication_lag` | > 300 s for 15 min | 2 |
| `alert-sn-db-firewall-open` | Activity Log query on `law-infinevo-shared` (rule 5) | an `admin-` rule older than 12 h | 2 |
| Budget | rule 3 | 80 %, 100 %, forecast 100 % | — |

24. **Changing the Azure set-up** works as follows:
    - An HCM admin runs `az deployment group what-if`, reads the change list, then runs `az deployment group create`, both as the README shows. That admin is the named person who approves the change.
    - Pull requests that touch `infra/azure/**` run `bicep build` and `bicep lint` in CI, with no Azure login.
    - Applying infra changes is never automatic.
25. **Idempotent.** Running the same templates again with the same parameters gives a what-if with **no changes**. The only exception is the ignorable `Microsoft.Web/staticSites` noise documented in the README. Temporary `admin-` firewall rules are not in the templates; the deployment leaves them alone, and `db-firewall.sh close` removes them.

## 3. Legacy behaviour (reference)

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | The backend is a jar started by hand with a profile and port on a company server; Flyway applies migrations at start-up | `be-main/deploy/nonprod-2026-10-22/RUNBOOK.md:49`; Flyway `be-main/pom.xml:70-75` | Flyway at start: **yes** (as `sn_migrate`). Hand-started jar: **no** → container image |
| 2 | Java 17, Spring Boot 3.4.5 | `be-main/pom.xml:9`, `be-main/pom.xml:31` | No → Java 21, this repo's Boot version |
| 3 | Every request is logged with query string and body (up to 10 000 chars) | `be-main/src/main/java/sreenidhi/microfinanceSystem/MicrofinanceSystemApplication.java:23-31` | **No** → no request or payload logging (rule 20) |
| 4 | CORS allows `http://` and `localhost` origins next to the production domain, from code | `be-main/src/main/java/sreenidhi/microfinanceSystem/config/SecurityConfig.java:83`; `config/WebConfig.java:18` | Partly: CORS is kept, because the screens and the API are on two addresses as in legacy. The list now comes from `CORS_ALLOWED_ORIGINS`, and only `https://` is allowed in production (rule 8) |
| 5 | Scheduled jobs mix explicit `Asia/Kolkata` zone and server zone; two jobs run every minute | `be-main/src/main/java/sreenidhi/microfinanceSystem/service/impl/PenaltyScheduler.java:61` (zone set); `…/Scheduler/LoanEmiScheduler/EmiDueAndPenaltyScheduler.java:37` (no zone); `…/Scheduler/reportScheduler/ReportSchedulerRunner.java:16` and `…/service/impl/EmailScheduleRunner.java:52` (every minute) | IST kept and made certain: container `TZ`, JVM zone, MySQL `time_zone=+05:30` (rules 11, 19). Jobs run under T-00's `JobRunner` lock, so two replicas are safe (rule 17) |
| 6 | The frontend takes the API address at build time from `VITE_API_BASE_URL` | `fe-main/src/api/axiosInstance.js:6-23` | Yes (T-00 rule 14). Production value `https://<apiHost>/api` |
| 7 | The Android app id is `com.ashtsiddhi.shreenidhifinance` and plain HTTP is allowed | `fe-main/capacitor.config.json:2`, `fe-main/capacitor.config.json:6` | Out of scope here; the HTTPS-only APK and its CORS origin are T-30 (N2, Known gap 4) |
| 8 | No Dockerfile, pipeline, monitoring or automated backups exist (manual dumps) | absence in `be-main/` root listing; `docs/review/08-azure.md` "Checked in the code on 1 Dec 2026" | No → all of this ticket |

## 4. Differs from legacy

The legacy app is not on Azure. These rows are differences from the legacy hosting *and* from the review page's Azure design (`docs/review/08-azure.md`).

| # | Legacy / review page / earlier spec | New | Why (issue / decision) |
|---|---|---|---|
| 1 | Review: UAT + production | Production only; templates take `env`, so T-31a can create a temporary copy | E1, Q9 (2026-12-07) |
| 2 | Review: new Azure account; templates in a separate repo | Existing HCM Suite subscription, own resource group, Bicep in `infra/azure/` | Decision 7 (2026-12-07); architecture §11 |
| 3 | Review: Front Door with web firewall; database and files on a private network; VPN or jump box | **No Front Door, no virtual network, no private endpoints, no jump machine.** Firewall on MySQL (Azure services plus a temporary admin IP); Entra roles on Key Vault and storage | Owner, 2026-12-07: as InvoiceLLM; add later if required. Less cost and fewer moving parts |
| 4 | T-01 assumption 10: one address, `/api` on the same host, no CORS | Two addresses (`<webHost>`, `<apiHost>`) with a CORS allow-list from env | Follows from row 3: nothing routes `/api` on the web address |
| 5 | Review: infra changes applied by the pipeline after approval | Applied by an HCM admin with what-if then create; CI only lints | Rare changes; no wide pipeline identity in a shared subscription |
| 6 | Review: Java 17 | Java 21 | This repo's stack |
| 7 | Static Web Apps in India | Static Web Apps in `eastasia` (no Indian region); static files only; API calls go straight to India | A6 concerns customer data; the bundle holds none |
| 8 | Review: one database user | Three users: migrate, app, report | A2 (no DDL for the app), A3 (read-only reports) |
| 9 | Review: monitoring agent captures logs | Agent log capture off; masked console logs only; query strings dropped from telemetry | No personal data in logs (architecture §4) |
| 10 | Spec of 2026-12-07: own registry `acrsnprod` (Basic) | Shared registry `crinfinevo` (Standard, `rg-infinevo-shared`), images under `shreenidhi/` | P-4 (owner, 2026-12-14): one registry for the three apps; HCM and InvoiceLLM pipelines unaffected |
| 11 | Spec of 2026-12-07: Activity Log query in `log-sn-prod` | Subscription Activity Log exported once to `law-infinevo-shared`; the alert reads it there | P-8 (owner, 2026-12-14): `log-sn-prod` stays app telemetry only |
| 12 | Spec of 2026-12-07: one federated credential, org `infinevocloud-HCM-Suite` | Two credentials, old and new organisation `Infinevo-Platform` | P-6 (owner, 2026-12-14): repo moves organisation; dual trust before the move |

**What this trades away** (accepted by the owner, 2026-12-07):
- **MySQL** accepts connection attempts from any Azure IP (`AllowAzureServices`), including other tenants' resources. The password, TLS and audited connections are the protection.
- **Key Vault and storage** answer on the internet. Only Entra roles protect them.
- **No edge rate limiting or attack rules.** Login lockout (T-01) is the only brute-force guard.

**Adding the network later** (for whoever picks this up):
- MySQL in public-access mode can take a **private endpoint** later without a rebuild; then remove `AllowAzureServices`.
- Key Vault and storage can take private endpoints and `publicNetworkAccess: Disabled` at any time.
- A Container Apps environment **cannot** join a virtual network after creation. Create a new environment and move the app; it is stateless, so this takes minutes.
- Front Door goes in front of both addresses. CORS can then be dropped by routing `/api` on the web address.

**Later: joining the shared platform network — ticket T-51, not part of T-28** (owner, 2026-12-07; shaped 2026-12-14 by decisions P-1 to P-8). T-51 is specced and approved like any ticket, after T-28 and T-30 are merged and the shared production network exists:
- Join the shared production virtual network `vnet-platform-prod` (`10.30.0.0/16`, in `rg-infinevo-shared`, P-3b):
  - a new Container Apps environment in Shreenidhi's own subnet `snet-sn-cae` (`10.30.6.0/23`), app moved over (stateless);
  - MySQL, Key Vault and storage private endpoints in the shared private-endpoint subnet `snet-shrd-pe` (`10.30.3.0/24`), then `AllowAzureServices` removed and `publicNetworkAccess` disabled;
  - the shared private DNS zones in `rg-infinevo-shared`, including `privatelink.mysql.database.azure.com`.
- Shreenidhi's own domains and routes on the shared Front Door `afd-infinevo-shared`, with its own WAF policy if the rules differ. `/api` routed on the web address; CORS dropped.
- The admin firewall routine becomes: enable public access, add own IP, work, remove the IP, disable public access; or work from the shared ops subnet `snet-shrd-ops`.

## 5. Database

**N/A — no Flyway migration.** T-28 changes no schema. It creates the MySQL server, the three empty databases and the users (server set-up, not schema). Flyway (as `sn_migrate`) builds the schemas on the first container start, exactly as locally.

| Schema.table | New/Changed | Columns / notes |
|---|---|---|
| — | — | Databases `sn_core`, `sn_business`, `sn_group` created on Azure (rule 11); users `sn_migrate`, `sn_app`, `sn_report` (rule 14) |

Server set-up SQL (not a Flyway file). The script feeds the passwords in as session variables read from Key Vault; they are generated alphanumeric only (rule 16), so the quoting below is safe:

```sql
-- infra/azure/sql/db-users.sql
-- Run once on mysql-sn-prod as snadmin by infra/azure/scripts/create-db-users.sh (after db-firewall.sh open primary).
-- The script sets @migrate_pw, @app_pw, @report_pw from Key Vault; nothing secret is in this file.
CREATE DATABASE IF NOT EXISTS sn_core     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS sn_group    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_migrate''@''%'' IDENTIFIED BY ''', @migrate_pw, ''' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_app''@''%'' IDENTIFIED BY ''', @app_pw, ''' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
SET @s = CONCAT('CREATE USER IF NOT EXISTS ''sn_report''@''%'' IDENTIFIED BY ''', @report_pw, ''' REQUIRE SSL');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- Flyway owner: everything on the three schemas, nothing else on the server.
GRANT ALL PRIVILEGES ON sn_core.*     TO 'sn_migrate'@'%';
GRANT ALL PRIVILEGES ON sn_business.* TO 'sn_migrate'@'%';
GRANT ALL PRIVILEGES ON sn_group.*    TO 'sn_migrate'@'%';

-- Application: data only, no DDL. T-07's immutability grants (A2) are applied after the first Flyway run
-- by running T-07's local grant file against this server (rule 14).
GRANT SELECT, INSERT, UPDATE, DELETE ON sn_core.*     TO 'sn_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON sn_business.* TO 'sn_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON sn_group.*    TO 'sn_app'@'%';

-- Reports and support: read only (used on the replica).
GRANT SELECT, SHOW VIEW ON sn_core.*     TO 'sn_report'@'%';
GRANT SELECT, SHOW VIEW ON sn_business.* TO 'sn_report'@'%';
GRANT SELECT, SHOW VIEW ON sn_group.*    TO 'sn_report'@'%';
```

Action seeds: **N/A** — no endpoint, no permission.

Data from legacy: **N/A** — T-28 copies no data. Legacy data reaches production only through `/migrate` at go-live (T-31, N7). The admin runs it from their machine with `db-firewall.sh open primary`, which replaces N7's "VPN or jump box". The legacy server's settings do not constrain this server, because the copy goes through the local `sn_legacy` dump and the posting service (architecture §12).

## 6. Domain / DTOs

No domain classes. Backend files and configuration:

| Class / file | Package / path | New/Changed | Content |
|---|---|---|---|
| `CorsProperties` | `common.web` | New | `@ConfigurationProperties("app.cors")`: `List<String> allowedOrigins` |
| `CorsConfig` | `common.web` | New | `CorsConfigurationSource` bean from rule 8; empty list → no CORS mapping (dev uses the Vite proxy, as T-00) |
| `SecurityConfig` | `common.security` | Changed (T-00 class) | `http.cors(withDefaults())`, so pre-flight `OPTIONS` passes before authentication |
| `ProdStartupCheck` | `common.config` | New | `@Profile("prod")`; fails start-up with a message naming `CORS_ALLOWED_ORIGINS` when the list is empty or any origin is not `https://` |
| `RequestIdFilter` | `common.web` | Changed (T-00 class) | After setting MDC: `Span.current().setAttribute("sn.request_id", id)` |
| `pom.xml` | `backend/` | Changed | Adds `io.opentelemetry:opentelemetry-api` (version from the Spring Boot BOM); test scope `io.opentelemetry:opentelemetry-sdk-testing` |
| `application-prod.yml` | `backend/src/main/resources/` | New | Below |
| `Dockerfile`, `.dockerignore` | `backend/` | New | Rule 19 |
| `applicationinsights.json` | `backend/appinsights/` | New | Rule 20 |

```yaml
# application-prod.yml — Azure production. Every value comes from the environment
# (Container App env vars; secrets via Key Vault references). Nothing secret here.
spring:
  datasource:
    url: jdbc:mysql://${DB_HOST}:3306/sn_core?sslMode=${DB_SSL_MODE:VERIFY_IDENTITY}&serverTimezone=Asia/Kolkata
    username: ${DB_USER}
    password: ${DB_PASSWORD}
    hikari:
      maximum-pool-size: ${DB_POOL_SIZE:10}
  flyway:
    user: ${FLYWAY_USER}
    password: ${FLYWAY_PASSWORD}
  lifecycle:
    timeout-per-shutdown-phase: 30s
server:
  shutdown: graceful
  forward-headers-strategy: framework
management:
  endpoint:
    health:
      show-details: never
      group:
        readiness:
          include: readinessState,db
app:
  cors:
    allowed-origins: ${CORS_ALLOWED_ORIGINS:}
logging:
  level:
    root: INFO
    org.springframework.web: WARN
    org.hibernate.SQL: WARN
```

Container App environment (names are the contract with later tickets; `secretref` = Key Vault reference):

| Env var | Value | Source |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` | plain |
| `TZ` | `Asia/Kolkata` | plain (also in the image) |
| `DB_HOST` | `mysql-sn-prod.mysql.database.azure.com` (Bicep output) | plain |
| `DB_USER` / `DB_PASSWORD` | `sn_app` / `db-app-password` | plain / secretref |
| `FLYWAY_USER` / `FLYWAY_PASSWORD` | `sn_migrate` / `db-migrate-password` | plain / secretref (names from T-07) |
| `REPORT_DB_HOST` / `REPORT_DB_USER` / `REPORT_DB_PASSWORD` | replica host / `sn_report` / `db-report-password` | plain / secretref. **T-26 uses these names** for the `reports` datasource |
| `APP_JWT_SECRET` | `app-jwt-secret` | secretref (T-01) |
| `FILE_STORE_SIGNING_KEY` | `file-store-signing-key` | secretref (T-00) |
| `FILE_STORE_DIR` | `/tmp/files` | plain. Temporary disk; no uploads in production before T-29 (open question 7) |
| `MAIL_PROVIDER` | `log` | plain, until a mail ticket |
| `CORS_ALLOWED_ORIGINS` | `https://<webHost>` | plain |
| `APPLICATIONINSIGHTS_CONNECTION_STRING` | `appi-sn-prod` connection string (Bicep output) | plain |

## 7. Endpoints

**N/A — no new endpoint and no new action code**, so there is no role→action seed. In `prod`:
- every existing endpoint answers CORS pre-flight for the allowed origins only;
- a cross-origin call from any other origin gets no `Access-Control-Allow-Origin` header, so the browser blocks it (Spring returns 403 to the pre-flight).

## 8. Service logic

**Repository layout (new):**

```
infra/azure/
  main.bicep                 # resource-group scope; wires the modules below
  main.bicepparam            # values via readEnvironmentVariable(); no ids, e-mails, hosts or secrets committed
  bicepconfig.json           # linter: secure-parameter-default, outputs-should-not-contain-secrets,
                             #   no-hardcoded-env-urls, no-unused-params, use-secure-value-for-secure-inputs → error
  modules/monitoring.bicep   # log-sn-prod (90 days), appi-sn-prod
  modules/identity.bicep     # id-sn-app-prod, id-sn-github-prod + federated credential (environment production)
  modules/keyvault.bicep     # kv-sn-prod (RBAC, purge protection, soft delete 90 d)
  modules/mysql.bicep        # mysql-sn-prod (public access + AllowAzureServices rule), databases, parameters,
                             #   diagnostics, replica (same rule), Entra admin
  modules/storage.bicep      # stsndocsprod: StorageV2, Standard_GRS, no public blob access, no shared-key access,
                             #   TLS1.2, blob and container soft delete 30 d, versioning; container loan-docs (private)
  modules/containerapps.bicep# cae-sn-prod (no vnet), ca-sn-api-prod (rule 17; env vars section 6; custom domain <apiHost>)
  modules/staticweb.bicep    # swa-sn-web-prod (Standard, custom domain <webHost>)
  modules/alerts.bicep       # ag-sn-prod, availability tests, metric and log alerts (rule 23)
  modules/budget.bicep       # budget-sn-prod
  modules/rbac.bicep         # role assignments of rule 21; delete locks of rule 22
  sql/db-users.sql           # section 5
  scripts/db-firewall.sh     # rule 5: open | close | status
  scripts/seed-secrets.sh    # rule 16
  scripts/create-db-users.sh # reads 3 passwords from Key Vault into mysql session vars, runs db-users.sql
  scripts/first-image.sh     # az acr build -r crinfinevo -t shreenidhi/sn-api:<git-sha> backend/ (first image, before T-30)
  scripts/shared-roles.sh    # prints the role assignments outside rg-sn-prod (crinfinevo AcrPull/AcrPush, law-infinevo-shared reader)
  README.md                  # runbook below; parameters; cost; what-if noise; "adding the network later"
docs/runbooks/restore-test.md      # monthly restore test (rule 12), result log (date, restore point, minutes, checks OK)
docs/runbooks/production-access.md # O5: who approves, open → read replica as sn_report → close; never the primary
```

**Parameters** (`main.bicepparam`, every value read from an environment variable on the admin's machine):
- `env` (`prod`), `location` (`centralindia`), `swaLocation` (`eastasia`)
- `webHost`, `apiHost`
- `monthlyBudget`, `alertEmails`
- `adminGroupObjectId`
- `apiImage`, `bootstrap`, `deployOnly`
- `mysqlHa` (`false`)

None is committed with a real value.

**First build of production (runbook, `infra/azure/README.md`), run by an HCM admin from the IDE:**
1. `az group create -n rg-sn-prod -l centralindia --tags …`. The resource group is created by hand once, so the templates stay resource-group scoped.
2. Deploy with `deployOnly=keyvault` (creates `kv-sn-prod` and the admin group's role on it).
3. `scripts/seed-secrets.sh` creates the six secrets of rule 16. It is idempotent.
   3a. `scripts/shared-roles.sh` prints the three role assignments outside `rg-sn-prod` (rule 21: AcrPull and AcrPush on `crinfinevo`, Log Analytics Reader on `law-infinevo-shared`); a subscription *User Access Administrator* runs them. Idempotent.
4. Deploy with `deployOnly=all`, `bootstrap=true` and `apiImage` = a public placeholder (`mcr.microsoft.com/k8se/quickstart:latest`), with the probes switched off. This creates everything else; MySQL reads its admin password with `getSecret`.
5. `db-firewall.sh open primary` → `scripts/create-db-users.sh` → `db-firewall.sh close`.
6. `scripts/first-image.sh`, then deploy with `apiImage=crinfinevo.azurecr.io/shreenidhi/sn-api:<sha>` and `bootstrap=false`. The container starts, Flyway builds the three schemas as `sn_migrate`, and readiness turns UP.
7. `db-firewall.sh open primary` → run T-07's grant file (rule 14) → `close`. Once T-07 is merged, this step is part of every first build.
8. DNS at the domain provider: the validation TXT records and the CNAMEs `<apiHost>` → Container App and `<webHost>` → Static Web App. The managed certificates are issued. Then set `CORS_ALLOWED_ORIGINS` (deploy again).
9. Build the frontend with `VITE_API_BASE_URL=https://<apiHost>/api SWA_CONFIG=1 SWA_API_ORIGIN=https://<apiHost>`. Deploy it once with `swa deploy`, reading the token at run time with `az staticwebapp secrets list`. T-30 automates this.
10. Run the manual checks M1–M9 (section 11). Run the first restore test. Record the results in the README run log: dates and pass/fail only.

**Releases** (image per merge, approval, backup first, swap, rollback) are T-30. Until then a release is steps 6 and 9 run by an HCM admin.

**Cost** (indicative, list prices, before tax; the README keeps the table so the owner can re-check it in the Azure calculator):

| Item | ≈ USD/month |
|---|---|
| Container App (1 vCPU, 2 GiB, always on) | 70 |
| MySQL GP D2ads_v5 primary + replica, 2 × 64 GiB | 300 |
| Geo-redundant backup storage | 10–20 |
| Static Web App Standard | 9 |
| Log Analytics + Application Insights (~5 GB/month) | 15 |
| Key Vault, storage (registry shared, billed to `rg-infinevo-shared`) | 5 |
| **Total** | **≈ 415–425** |

Front Door Standard would add about 40, a virtual network with private endpoints about 25, and zone-redundant HA about 140.

## 9. Screens

**N/A — no screen.** The only frontend change is the hosting configuration (rule 18):

| Item | Detail |
|---|---|
| Files | `frontend/swa/staticwebapp.config.template.json`, `frontend/scripts/swa-config.mjs`; `package.json` script `build:swa` = `vite build && node scripts/swa-config.mjs` |
| Route + required action | — |
| Menu entry | — |
| Replaces legacy screens | — (legacy serves built files from the company server) |

## 10. Edge cases

- **Admin forgets to close the firewall** (or the laptop dies mid-session). The `EXIT` trap closes it in most cases. `alert-sn-db-firewall-open` e-mails the admins after 12 h, and `db-firewall.sh status` shows what is open.
- **Admin's IP changes during the session** (mobile hotspot, VPN). Their connection drops. Run `close` then `open` again.
- **Two admins at once.** Rule names are per minute. `close` removes all `admin-` rules, so the second admin re-opens. The README says to agree in chat first.
- **Chicken and egg at first build.** MySQL needs its admin password from the vault: `deployOnly=keyvault`, seed, then `all` (section 8).
- **First deploy has no image** in the registry. `bootstrap=true` with the public placeholder, then the real image.
- **Two replicas start at once.** Flyway's lock table serialises migrations, and T-00's `JobRunner` unique key stops jobs running twice (legacy jobs ran every minute).
- **Database down or failing over.** Readiness includes `db`, so replicas go not-ready, the ingress returns 503, and `alert-sn-api-down` fires. Liveness does not include `db`, so containers are not restart-looped.
- **Replica behind.** Reports may lag; `alert-sn-db-replica-lag` fires above 300 s. Reports show their "as of" time (T-26).
- **Secret rotated in Key Vault.** Container Apps reads Key Vault references when a revision starts: update the secret, then restart the revision. For a database password the order is `ALTER USER` (firewall open), then the secret, then the restart.
- **Call from an origin not in the list.** The browser blocks it. Non-browser clients are not stopped by CORS; they still need a token.
- **Lost Key Vault secret.** Soft delete and purge protection allow recovery for 90 days.
- **Accidental delete** of the database, vault or storage is blocked by the locks (rule 22).
- **Clock.** The server `time_zone`, container `TZ`, JVM zone, Jackson and JDBC are all IST (check M6).
- **Shared subscription.** A what-if that lists any resource outside `rg-sn-prod` means a template bug. Stop and do not deploy.
- **Region capacity.** If `Standard_D2ads_v5` or MySQL 8.4 is not offered in Central India on the day, stop and ask the owner. Do not fall back to another region (A6).
- **Customer files before T-29.** `FILE_STORE_DIR` is container-local and lost on restart. No upload feature goes live until T-29 is merged (open question 7).

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `CorsConfigTest` (MockMvc, standalone) | origins `https://app.example.test`: pre-flight `OPTIONS` from that origin with `Authorization, X-Request-Id` → 200 with `Access-Control-Allow-Origin` = origin, `Access-Control-Expose-Headers` contains `X-Request-Id`, `Max-Age 3600`, no `Allow-Credentials` |
| U2 | `CorsConfigTest` | pre-flight from `https://evil.example.test` → 403, no `Access-Control-Allow-Origin` |
| U3 | `CorsConfigTest` | empty list → pre-flight from any origin gets no CORS headers |
| U4 | `ProdStartupCheckTest` (`ApplicationContextRunner`, profile `prod`) | empty `CORS_ALLOWED_ORIGINS` → fails, message names `CORS_ALLOWED_ORIGINS`; `http://app.example.test` → fails; `https://app.example.test` → starts |
| U5 | `RequestIdSpanAttributeTest` (OpenTelemetry SDK testing, in-memory exporter) | request with `X-Request-Id: req-123` inside an active span → span attribute `sn.request_id = req-123` |

**Backend integration (Testcontainers MySQL 8.4)**: no new endpoint, so no 403-per-endpoint rows.
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Start the app with profile `prod` (`DB_SSL_MODE=REQUIRED`, users from `db-users.sql`, `CORS_ALLOWED_ORIGINS=https://app.example.test`, the T-00/T-01 secrets as test values) | — | Context starts; Flyway history in `sn_core` written by `sn_migrate`; `GET /actuator/health/readiness` = 200 `{"status":"UP"}` with no `components` |
| I2 | Run `infra/azure/sql/db-users.sql` as root with test passwords, then connect as each user | — | `sn_report`: `SELECT` ok, `INSERT` and `CREATE TABLE` denied. `sn_app`: `INSERT`/`UPDATE` ok on a test table, `CREATE TABLE` and `DROP` denied. `sn_migrate`: `CREATE TABLE` ok in all three schemas, `CREATE DATABASE other` denied. A connection without TLS is refused. Running the script twice gives no error |
| I3 | Pre-flight and a real `GET` on a T-00 test endpoint from `Origin: https://app.example.test`, with a token | user with the action | pre-flight 200 without a token; `GET` 200 with `Access-Control-Allow-Origin`; same call without a token → 401 problem body (CORS headers present, so the browser can read the error) |
| I4 | Profile `prod` context | — | No bean of type `AbstractRequestLoggingFilter`. Log captured during a `POST` with a body containing `9876543210` has no body text |

**CI checks (`.github/workflows/pr-checks.yml`, new jobs)**
| ID | Job | Expected |
|---|---|---|
| C1 | `bicep` (on changes to `infra/azure/**`): `az bicep build` every `.bicep`, `bicep lint` with `bicepconfig.json` | zero errors; warnings fail too |
| C2 | `bicep`: grep `infra/azure/` for e-mail addresses, `password\s*=` literals, and GUIDs outside the built-in role-definition constants in `modules/rbac.bicep` | none found |
| C3 | `bicep`: `shellcheck infra/azure/scripts/*.sh`; `db-firewall.sh` contains `trap` for `EXIT` and `INT` | passes |
| C4 | `docker-image` (on changes to `backend/**`): `docker build backend` | succeeds; agent checksum verified |
| C5 | `docker-image`: `docker run --entrypoint id` / `date +%Z` / `java -version` | uid 10001, `IST`, Java 21 |
| C6 | `docker-image`: run the image with a MySQL 8.4 service, profile `prod`, `DB_SSL_MODE=REQUIRED`, test users and secrets | `/actuator/health/readiness` UP within 180 s |
| C7 | `docker-image`: file listing | no `.env`, no `src/test`, no `*.pem`/`*.key` in the image |

**Playwright (`frontend/e2e/T-28-static-hosting.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | — | Run `swa-config.mjs` with `SWA_API_ORIGIN=https://api.example.test` into a temp `dist/` | `staticwebapp.config.json` has `navigationFallback.rewrite = /index.html` excluding `/assets/*`; the caching rules; the 4 global headers; CSP `connect-src 'self' https://api.example.test` |
| P2 | — | Run it with `SWA_CONFIG=1` and `SWA_API_ORIGIN` unset | exits non-zero with a message naming the variable; no file written |
| P3 | — | `vite preview` of the built `dist/` with the template's CSP as preview headers; open `/` | app shell loads with no CSP violation in the console |

**Manual (production, after the first build; HCM admin + developer; results recorded in the README run log)**
| ID | Steps | Expected |
|---|---|---|
| M1 | Re-run `what-if` with the same parameters | no changes; nothing outside `rg-sn-prod` |
| M2 | Browse `https://<webHost>/`, a deep link such as `/loans/123`, and log in | the app loads, the deep link serves `index.html`, API calls to `<apiHost>` succeed (CORS ok); `http://<apiHost>` is refused |
| M3 | From a laptop without `open`: `mysql -h mysql-sn-prod…` | connection refused by the firewall |
| M4 | `db-firewall.sh open replica` → `mysql` as `sn_report` → `SELECT` works, `INSERT` denied → `close` → `status` | works while open; `status` exits 0 after close; Activity Log shows the write and delete |
| M5 | `db-firewall.sh open`, then kill the terminal | rule removed by the trap; if not, `alert-sn-db-firewall-open` after 12 h (test once with a 1-hour threshold) |
| M6 | `SELECT NOW(), @@time_zone`; a log line in `ContainerAppConsoleLogs` | IST / `+05:30`; log time in IST |
| M7 | Restore test per `docs/runbooks/restore-test.md` | restored server comes up; `flyway_schema_history` row count equals the primary's; server deleted; result logged |
| M8 | Set Container App max replicas to 0 for 10 minutes, then restore | `alert-sn-api-down` e-mail within 10 min; recovery clears it |
| M9 | Send `X-Request-Id: t28-check-1` with a query string; search App Insights | request has `sn.request_id = t28-check-1`; no `url.query` stored |

## 12. Rollback

- **Code:** revert the PR. `CorsConfig` with an empty list and no `prod` profile changes nothing locally.
- **Infrastructure before go-live** (no real data): delete the locks, then the resource group `rg-sn-prod`, then purge `kv-sn-prod` after its retention. Nothing else in the HCM subscription is touched.
- **Infrastructure after go-live:** never delete. Revert the template change, run what-if, then apply. A bad container revision is rolled back by re-activating the previous image (T-30 automates this).
- **Database:** no Flyway file, nothing to undo. Users can be dropped with `DROP USER` by `snadmin`.
- **Data impact:** none before go-live.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: the three database users and what each may do; server parameters; the firewall routine
- [ ] `docs/base/api.md`: two addresses, CORS allow-list from `CORS_ALLOWED_ORIGINS`
- [ ] `docs/base/screens.md`: N/A, no screen
- [ ] `docs/architecture.md` §11: diagram without Front Door, virtual network, private endpoints and jump box; two addresses; HCM subscription and `rg-sn-prod`; infra applied by an admin with what-if; "adding the network later"; §12 N7 route = admin firewall routine
- [ ] T-01 spec assumption 10 is superseded by this spec (same origin → CORS allow-list); note it in T-01's docs-sync
- [ ] `docs/developer-setup.md`: build and run the Docker image locally; `infra/azure/README.md` pointer; new env vars `CORS_ALLOWED_ORIGINS`, `REPORT_DB_*`, `DB_SSL_MODE`
- [ ] `docs/order-of-work.md` D4: "temporary test environment" moved to T-31a (Q9, 2026-12-07)
- [ ] `docs/KNOWN_GAPS.md`: rows 3–5 added with this spec; remove them when fixed
- [ ] `CHANGELOG`

## 14. Assumptions

1. The HCM Suite admins already hold Owner or Contributor on the shared subscription, which lets them open and close the MySQL firewall. T-28 adds role assignments only at resource scope (rule 21).
2. The HCM Suite admins and release approvers are an Entra group whose object id is passed at deploy time (`adminGroupObjectId`). The GitHub environment `production` gets the same people as required reviewers; T-30 uses it.
3. Central India offers MySQL Flexible Server 8.4 General Purpose with geo-redundant backup to South India, and Container Apps with workload profiles.
4. Starting sizes are from the review page (1 vCPU / 2 GiB, D2ads_v5, 64 GiB), to be adjusted after a month of real use.
5. Production holds no real data until go-live (T-31). The first admin (`APP_BOOTSTRAP_ADMIN_*`, T-01) is created at go-live, not in T-28.
6. The Application Insights Java agent (codeless, in the Dockerfile) is used rather than an OpenTelemetry exporter in code.
7. T-07's local grant file is the single source of the A2 grants. Azure runs it after the first Flyway run.
8. T-26 reads `REPORT_DB_HOST/USER/PASSWORD` for the `reports` datasource.
9. Simple set-up as InvoiceLLM: no Front Door, no virtual network (owner, 2026-12-07). Joining the shared platform network and Front Door is ticket T-51 (section 4; decisions P-1 to P-8, 2026-12-14).
10. `/deliver T-28` starts only after T-00 is merged (owner, 2026-12-07). The Azure steps of section 8 need an HCM admin. The developer prepares the files and the admin runs the deploys.
11. The shared registry `crinfinevo` (Standard, `rg-infinevo-shared`) and the shared workspace `law-infinevo-shared` exist (they do, live) and the subscription's Activity Log is exported to that workspace by the platform work (P-8) before the first production deploy. Renaming the subscription and tenant display names (P-1) changes nothing here: Bicep, scripts and GitHub variables use ids only.

## 15. Open questions

All answered by the owner on 2026-12-07:

| # | Question | Answer |
|---|---|---|
| 1 | Front Door Standard or Premium | **Neither for now.** No Front Door, as InvoiceLLM; add later if required (section 4) |
| 2 | Zone-redundant standby database | **Off for now** (`mysqlHa=false`). Recovery is point-in-time restore |
| 3 | Production web addresses and DNS | **Decide later.** `webHost` and `apiHost` stay deploy parameters, settled before the first production build (section 8, step 8) |
| 4 | Country filter | **Not applicable**: it was a Front Door firewall rule, and there is no Front Door. It comes back with Front Door (India only) |
| 5 | Route to the private network | **No private network.** Admins open the MySQL firewall for their own IP from the IDE, do the work, and close it (rule 5) |
| 6 | Monthly budget amount | **Set at deploy time** (`monthlyBudget`, no default) |
| 7 | Customer files before T-29 | **T-29 first.** No upload feature goes live in production before T-29 is merged |
| 8 | Share HCM Suite resources | 2026-12-07: separate. **Changed 2026-12-14 (P-4, P-8):** shared registry `crinfinevo`; own workspace `log-sn-prod` for app telemetry, subscription Activity Log in the shared `law-infinevo-shared`. Databases, Key Vault, storage and identities stay Shreenidhi's own |
