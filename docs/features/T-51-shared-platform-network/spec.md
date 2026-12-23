# T-51 — Shared Front Door and origin lockdown

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D7 in `docs/order-of-work.md`) |
| Loan type | Core (infrastructure; serves both loan types) |
| Branch | `feature/T-51-shared-platform-network` (from `develop`) |
| PR | #… |
| Depends on | **T-28** (Azure production with separate `vnet-sn-prod` and MySQL Private Endpoint) and **T-30** (release pipeline): both APPROVED. **`/deliver T-51` waits until both are MERGED and `afd-infinevo-shared` / `CUSTOM_DOMAIN` preconditions hold** (decisions **P-3, P-3b, P-4** amended 2026-12-18) |
| Approved by / date | Owner, 2026-12-15 |
| Amended | **2026-12-18 (separate VNet + shared Front Door alignment):** Decisions P-3/P-3b updated. Because T-28 now creates `vnet-sn-prod` (`10.40.0.0/16`), `snet-sn-cae`, `snet-sn-pe`, in-RG DNS, `pe-mysql-sn-prod`, and Storage/KV Service Endpoints from day one, T-51 drops shared VNet (`vnet-platform-prod`) reads and `cae-sn-prod` recreation, focusing purely on shared Front Door `afd-infinevo-shared`, `FrontDoorIdFilter`, ingress IP restriction, same-origin `/api`, SWA `forwardingGateway`, and `wafsnprod`. Rules 1–13, 18, 21, sections 1, 4, 8, 10–15 |

## 1. Requirement

T-28 puts Shreenidhi's backend, MySQL (`pe-mysql-sn-prod`), Storage, Key Vault, registry (`acrsnprod`), and logs (`log-sn-prod`) inside Shreenidhi's own private network and resource group (`vnet-sn-prod`, `10.40.0.0/16` in `rg-sn-prod`), leaving the app API and Static Web App reachable directly on their default/custom HTTPS hosts until edge security is attached. Following the shared-edge decision (**Front Door `afd-infinevo-shared` is the only shared Azure resource** across HCM, Shreenidhi, and InvoiceLLM; VNets, registries, vaults, and logs stay isolated per app), T-51 attaches Shreenidhi to **`afd-infinevo-shared`**, so that:

- users and APK traffic reach the screens and API through **`afd-infinevo-shared`** with Shreenidhi's own WAF (`wafsnprod`: rate limit, canary rule, India-only geo-filter);
- both origins (`ca-sn-api-prod` and `swa-sn-web-prod`) refuse direct internet calls (403 via `AzureFrontDoor.Backend` IP filter + `FrontDoorIdFilter` / `X-Azure-FDID` and SWA `forwardingGateway`);
- the screens and API share **one web address** (`/api` on `<webHost>`), eliminating browser CORS (`https://localhost` only for the APK);
- `cae-sn-prod` already resides inside `vnet-sn-prod` (`snet-sn-cae`), so **zero environment delete/recreation window is required**.

**Who uses it:** HCM Suite admins (Bicep parameters/IP filter updates); the platform admin who owns `rg-infinevo-shared` (Front Door routes, one-time); T-30's pipeline; every user, invisibly.

**Not in T-51:**
- Any shared VNet or shared Private DNS zone (`vnet-platform-prod` and cross-app `snet-shrd-pe` are retired; Shreenidhi creates its own `vnet-sn-prod` and DNS zone inside `rg-sn-prod` in T-28).
- Changing `acrsnprod` or `log-sn-prod` (they stay isolated in `rg-sn-prod`; `afd-infinevo-shared` is the only shared resource).
- A standing ops container or jump machine (admins use `db-firewall.sh` / `kv-firewall.sh`).
- Front Door Premium features (managed OWASP rules, Private Link origins): `afd-infinevo-shared` is Standard (assumption 2).
- Go-live (`T-31a`).

## 2. Business rules

Naming as T-28: `<env>` = `prod`; `<webHost>`, `<apiHost>` are the deploy parameters settled in T-28 step 8. Shared `rg-infinevo-shared` holds Front Door profile `afd-infinevo-shared` (Standard), which is the only shared resource used by Shreenidhi.

**Placement**
1. Every Shreenidhi workload, VNet, subnet, Private Endpoint, and Private DNS resource stays inside `rg-sn-prod`, and `infra/azure/main.bicep` never reads or writes network/DNS resources in `rg-infinevo-shared`.
   The **single** shared-resource-group deployment is:
   - Shreenidhi's Front Door child resources (endpoint `sn-prod`, origin groups, routes, rule set, `wafsnprod`, `sp-sn-prod`, `alert-sn-afd-origin-unhealthy`) live in **`infra/azure/shared/frontdoor-sn.bicep`**, deployed to **`rg-infinevo-shared`** by the platform admin (T-28 rule 24 applies). Every resource carries the T-28 tags plus `ticket=T-51` and starts with `sn-`, `cd-sn-`, `og-sn-`, `rt-sn-`, `sp-sn-`, or `wafsnprod`, so HCM/InvoiceLLM pieces never collide.
2. Tags: T-28 rule 2, with `ticket=T-51` on the Front Door resources added here.
3. New parameters in `main.bicep` / `main.bicepparam` (read from environment variables, none committed with a value):

   | Parameter | Env var | Default | Meaning |
   |---|---|---|---|
   | `joinFrontDoor` | `SN_JOIN_FRONTDOOR` | `false` (`true` after T-51 step 4) | When `false`, ingress stays unrestricted (`T-28` pre-AFD shape); when `true`, enables `ipSecurityRestrictions`, `FRONT_DOOR_ID`, and removes custom domain bindings from origins |
   | `frontDoorId` | `FRONT_DOOR_ID` | `''` | `afd-infinevo-shared`'s `frontDoorId` GUID (an identifier, not a secret); rule 12 |
   | `frontDoorBackendPrefixes` | `AFD_BACKEND_PREFIXES` (JSON array) | `[]` | `AzureFrontDoor.Backend` prefixes resolved by `scripts/afd-prefixes.sh`; rule 11 |

   `frontdoor-sn.bicep` / `frontdoor-sn.bicepparam` take `webHost`, `apiHost`, `apiOriginHost` (`ca-sn-api-prod` default FQDN from `main.bicep`), `webOriginHost` (`swa-sn-web-prod` default hostname from `main.bicep`), `actionGroupId` (rule 17), `wafGeoRestrict` (`SN_WAF_GEO_RESTRICT`, default `true`, rule 16), `wafRateLimitPerMinute` (`SN_WAF_RATE_LIMIT`, default `600`, rule 16), and `tags`.

**Private network baseline (created by T-28; verified and locked here)**
4. `vnet-sn-prod` (`10.40.0.0/16`), `snet-sn-cae` (`10.40.0.0/23`), `snet-sn-pe` (`10.40.3.0/24`), `pe-mysql-sn-prod` (plus `pe-mysql-sn-prod-replica` once `deployReplica=true` in T-26), and in-RG zone `privatelink.mysql.database.azure.com` are already provisioned in `rg-sn-prod` by **T-28**.
5. **MySQL** (`mysql-sn-prod`, plus replica if `deployReplica=true`): `mysqlPublicAccess=false` (`network.publicNetworkAccess: Disabled`, `AllowAzureServices` removed).
6. **Key Vault** `kv-sn-prodd`: `publicNetworkAccess: Enabled`, `networkAcls.defaultAction: 'Deny'`, `bypass: 'AzureServices'`, `virtualNetworkRules: [snet-sn-cae]`, no standing `ipRules` (optional `deployKvPrivateEndpoint=true` fallback if `secretRef` spike failed in T-28).
7. **Storage** `stsndocsprod`: `publicNetworkAccess: Enabled` (required for Service Endpoints), `networkAcls.defaultAction: 'Deny'`, `bypass: 'AzureServices'`, `virtualNetworkRules: [snet-sn-cae]` (`Microsoft.Storage` Service Endpoint in `rg-sn-prod`, saving 1 PE).

**Container Apps in Front Door mode (no environment recreation)**
8. Because `cae-sn-prod` was created inside `snet-sn-cae` in **T-28**, **`cae-sn-prod`, `ca-sn-api-prod`, and `caj-flyway-prod` stay in place with zero delete/recreation window** and zero default-FQDN change! Re-running `main.bicep` with `joinFrontDoor=true` only updates ingress restrictions and env vars in-place.
9. Ingress stays **external** (`external: true`, HTTPS only, TLS 1.2): shared `afd-infinevo-shared` is Standard (`Private Link` origin unavailable), and `T-30` controls revisions via ARM. Once `joinFrontDoor=true`, Container App custom domain `<apiHost>` and Static Web App custom domain `<webHost>` bindings are removed (domains terminate on Front Door, rule 13).
10. `caj-flyway-prod` already runs inside `snet-sn-cae` and reaches `mysql-sn-prod` via `pe-mysql-sn-prod` (`10.40.3.x`); unchanged.

**Origin protection** (W-51 plan §2.5, finding F-2; HCM deferred the header check to W-57, Shreenidhi does both now)
11. `ca-sn-api-prod` ingress gets `ipSecurityRestrictions` with one `Allow` rule per prefix in `frontDoorBackendPrefixes`
    (rule 3); when any allow rule exists, the ingress refuses everything else with 403. The prefixes are the
    resolved by `infra/azure/scripts/afd-prefixes.sh` (`az network list-service-tags --location centralindia`, prints a JSON array, fails if the tag is missing or empty). Re-run before **every** infra deploy. Container Apps health probes come from inside the environment and are not affected. With `joinFrontDoor=false` the list is empty and ingress stays unrestricted.
12. **`X-Azure-FDID` check in the app** (defence in depth: the IP boundary admits anything that egresses from a Front
    Door backend address, W-51 plan §7). New `FrontDoorIdFilter` (`common.web`, `OncePerRequestFilter`), registered in
    `SecurityConfig` **before** `AppVersionFilter` (T-30 rule 23) and before token authentication:
    - `app.front-door.id` (env `FRONT_DOOR_ID`) empty → the filter passes everything and logs **one** WARN at start-up
      in profile `prod`: "FRONT_DOOR_ID not set: Front Door origin check is off" (so a T-31a copy and local runs work);
    - path starts with `/actuator/health/` → pass (Container Apps probes and Front Door health probes call the
      container directly);
    - otherwise header `X-Azure-FDID` must equal the configured id (exact, case-sensitive); anything else → **403**
      problem body (T-00 rule 3) `code=ORIGIN_NOT_ALLOWED`, no further processing, and the response carries no CORS
      headers. The id is compared with `MessageDigest.isEqual` on the bytes (constant time; cheap and avoids an obvious
      oracle).
    The Static Web App gets the same check from its own config (rule 15).

**Front Door** (`infra/azure/shared/frontdoor-sn.bicep`, in `rg-infinevo-shared`; names after the HCM profile's
conventions, W-51 plan §3a, §5 step 4)
13. On profile `afd-infinevo-shared`:

    | Resource | Name | Detail |
    |---|---|---|
    | Endpoint | `sn-prod` | Azure-assigned host `sn-prod-<hash>.z01.azurefd.net` |
    | Custom domains | `cd-sn-prod-web` (`<webHost>`), `cd-sn-prod-api` (`<apiHost>`) | Front Door-managed certificate, TLS 1.2 minimum; validation by `_dnsauth` TXT; DNS CNAME to the endpoint host (section 8 step 3) |
    | Origin group `og-sn-prod-api` | origin `ca-sn-api-prod` = `apiOriginHost`, HTTPS 443, `originHostHeader` = `apiOriginHost`, priority 1, weight 1000 | health probe `GET /actuator/health/readiness`, HTTPS, every 30 s; `sampleSize 4`, `successfulSamplesRequired 3` |
    | Origin group `og-sn-prod-web` | origin `swa-sn-web-prod` = `webOriginHost`, HTTPS 443, `originHostHeader` = `webOriginHost` | health probe `HEAD /`, every 30 s |
    | Route `rt-sn-prod-api` | domain `cd-sn-prod-api`, pattern `/*` → `og-sn-prod-api` | HTTPS only, HTTP→HTTPS redirect, **caching off**, forwarding protocol HTTPS only, rule set `rssnprodorigin` |
    | Route `rt-sn-prod-web-api` | domain `cd-sn-prod-web`, pattern `/api/*` → `og-sn-prod-api` | same, rule set `rssnprodorigin` |
    | Route `rt-sn-prod-web` | domain `cd-sn-prod-web`, pattern `/*` → `og-sn-prod-web` | same; caching off (the Static Web App already sets `Cache-Control`, T-28 rule 18) |
    | Rule set `rssnprodorigin` | rule `tagorigin`: on route match, response header `X-Infinevo-Origin` = `sn-api` or `sn-web` | so the verification script can prove each route reached the right origin (W-51 plan §2.4, §5 step 4b) |
    | WAF policy `wafsnprod` | `Standard_AzureFrontDoor`, mode **Prevention**, custom rules of rule 16 | Shreenidhi's own policy, so its rules never touch HCM or InvoiceLLM traffic |
    | Security policy `sp-sn-prod` | `wafsnprod` on both custom domains, pattern `/*` | |

    `<apiHost>` is kept (the Android app of T-30 and the T-28 availability tests use it); the web build moves to
    same-origin (rule 14). Retiring `<apiHost>` later is open question 3.
14. **Same origin, CORS reduced** (T-28 section 4 "Adding the network later"; changes T-28 rule 8 and T-30 rules 20,
    27):
    - web build: `VITE_API_BASE_URL=https://<webHost>/api`; the browser calls its own origin through route
      `rt-sn-prod-web-api`. `SWA_API_ORIGIN` is left **unset** for the web build;
    - app build (T-30 rule 20): unchanged, `https://<apiHost>/api`;
    - `CORS_ALLOWED_ORIGINS` on `ca-sn-api-prod` = **`https://localhost`** only (the Android app, T-30 rule 21).
      `https://<webHost>` is no longer in the list. `CorsConfig`, `ProdStartupCheck` and the CORS headers (T-30 rule 30)
      are unchanged; only the value is.
15. **Static Web App config** (`frontend/swa/staticwebapp.config.template.json`, `frontend/scripts/swa-config.mjs`;
    changes T-28 rule 18 and T-30 rule 25):
    - `SWA_API_ORIGIN` becomes **optional**: when empty, the CSP `connect-src` is `'self'` alone; when set it is
      `'self' <SWA_API_ORIGIN>` as before;
    - new `SWA_FRONT_DOOR_ID` and `SWA_WEB_HOST`: when both are set the script writes
      `"forwardingGateway": { "requiredHeaders": { "X-Azure-FDID": "<id>" }, "allowedForwardedHosts": ["<webHost>"] }`,
      so the Static Web App answers only requests that came through Front Door for `<webHost>` and refuses its own
      `*.azurestaticapps.net` address (403);
    - with `SWA_CONFIG=1` the script fails, naming the variables, unless **either** `SWA_API_ORIGIN` **or** both
      `SWA_FRONT_DOOR_ID` and `SWA_WEB_HOST` are set; `SWA_FRONT_DOOR_ID` must be a GUID, `SWA_WEB_HOST` a bare host
      (no scheme, no path). Production values come from repository variables `FRONT_DOOR_ID` and `WEB_HOST` (T-30
      section 8 step 3 already holds `WEB_HOST`).
16. **WAF custom rules** on `wafsnprod` (Standard has no managed rule set, W-51 plan §3d):

    | Priority | Rule | Match | Action |
    |---|---|---|---|
    | 10 | `RateLimit` | rate limit per client address, threshold `wafRateLimitPerMinute` per 1-minute window, any request | Block (403) |
    | 20 | `Canary` | query string contains `wafcanary=block` | Block (403): lets the verification script prove the policy is enforced (W-51 plan §2.4) |
    | 30 | `GeoIndiaOnly` (only when `wafGeoRestrict`) | `RemoteAddr` geo **not** `IN` **and** request path does not begin with `/actuator/health/`, `/version.json`, `/downloads/` | Block (403). The exemptions keep the T-28 availability tests and the T-30 `verify` and `publish` smoke steps (run from GitHub-hosted runners outside India) working. Answers T-28 open question 4 (open question 1 below) |

    Rate-limit threshold: 600 per minute per address is ten requests a second from one office address; branch offices
    share one address, so the figure is a parameter (open question 2).

**Alerts and verification**
17. T-28's alerts are unchanged in signal: the availability tests on `https://<apiHost>/actuator/health/readiness` and
    `https://<webHost>/` now pass through Front Door, which is what users do too. One alert added:

    | Alert | Signal | Condition | Severity |
    |---|---|---|---|
    | `alert-sn-afd-origin-unhealthy` | Front Door metric `OriginHealthPercentage` on profile `afd-infinevo-shared`, dimension `Origin` = `ca-sn-api-prod` or `swa-sn-web-prod` | < 100 for 5 min | 1 |

    It is in `frontdoor-sn.bicep` (the metric belongs to the shared profile), wired to `ag-sn-prod` by resource id
    (parameter `actionGroupId`).
18. `infra/azure/scripts/verify-network.sh` (admin, `az` logged in; copies the W-51 plan §5 shape): fails on the first
    broken item, prints `PASS n` otherwise:
    1. `cae-sn-prod` `infrastructureSubnetId` ends with `/subnets/snet-sn-cae`;
    2. `mysql-sn-prod` (and replica if deployed) `publicNetworkAccess = Disabled` and zero firewall rules; Storage & Key Vault `networkAcls.defaultAction = Deny` allowing `snet-sn-cae` (and zero `ipRules` on Key Vault);
    3. `pe-mysql-sn-prod` (and replica PE if deployed) is `Approved` and `privatelink.mysql.database.azure.com` in `rg-sn-prod` holds an A record in `10.40.3.0/24`;
    4. `https://<webHost>/` → 200 with `X-Infinevo-Origin: sn-web`; `https://<webHost>/api/actuator/health/readiness`
       and `https://<apiHost>/actuator/health/readiness` → 200 with `X-Infinevo-Origin: sn-api`;
    5. `https://<apiHost>/?wafcanary=block` → 403;
    6. direct origin access refused: `https://<apiOriginHost>/` → 403 (ingress IP restriction) and
       `https://<webOriginHost>/` → 403 (forwarding gateway);
    7. `db-firewall.sh status` and `kv-firewall.sh status` exit 0.

    `--pre` verifies HCM `CUSTOM_DOMAIN` / `afd-infinevo-shared` / `rg-sn-prod` VNet preconditions of section 8 step 0; `--step n` runs the checks after step `n`.

**Admin routine** (T-28 rules 5–6):
19. `infra/azure/scripts/db-firewall.sh` (T-28 rule 5) and `kv-firewall.sh` (T-28 rule 6) keep working seamlessly; `db-firewall.sh` skips missing `replica` when `deployReplica=false`.
20. `docs/runbooks/production-access.md` (T-28, O5): support checks via `db-firewall.sh open [replica|primary]` as `sn_report`.

**Pipeline changes** (T-30; names, jobs and approvals unchanged)
21. `publish` job (T-30 rule 17.1): before reading the keystore secrets, `scripts/ci/kv-ip.sh open` adds the runner's
    egress address (`https://api.ipify.org`, as `db-firewall.sh`) to the vault's `ipRules` as `ci-<run id>`; an
    `always()` step runs `kv-ip.sh close`, which removes every `ci-` rule. `id-sn-github-prod` gets **Key Vault
    Contributor** on `kv-sn-prodd` (control plane: it may edit the vault's network rules, not read secrets; secret
    reads keep the per-secret roles of T-30 rule 28). The runner's address is a GitHub range, never committed.
22. `health` job (T-30 rule 12): the direct `GET https://<revision FQDN>/actuator/health/readiness` is **dropped**: the
    ingress now refuses the runner (rule 11). `scripts/ci/wait-revision.sh` polls `healthState=Healthy` and
    `runningState=Running` only; those states come from the same readiness probe (T-28 rule 17). `verify` (T-30 rule 14)
    keeps the three `GET https://<apiHost>/actuator/health/readiness` through Front Door, which is the user path.
23. `migrate`, `release`, `shift`, `rollback`: unchanged. `caj-flyway-prod` is addressed by name (rule 8).

**Idempotency and CI**
24. T-28 rule 25 holds for `main.bicep` and for `frontdoor-sn.bicep`. Known what-if noise to document in the README:
    the private endpoint NIC names (Azure-generated, ignore) and the `ipSecurityRestrictions` list whenever
    `AzureFrontDoor.Backend` changed (apply it).
25. The `bicep` CI job (T-28 test C1) also builds and lints `infra/azure/shared/*.bicep`, and `build-params` runs with
    `AFD_BACKEND_PREFIXES='["0.0.0.0/32"]'` and `FRONT_DOOR_ID` set to the nil GUID so the parameter files compile.
    C2's grep for GUIDs allows the nil GUID in the workflow file only; no real id is in the repo.

## 3. Legacy behaviour (reference)

The legacy app runs on a company server, not on Azure; there is no network design to copy. Rows that bear on this
ticket:

| # | Rule as the legacy app does it | Legacy code (`file:line`) | Kept? |
|---|---|---|---|
| 1 | Backend jar started by hand on a server; the database is on the same network, reachable by anyone on it | `be-main/deploy/nonprod-2026-10-22/RUNBOOK.md:49` | No → container in a private subnet; database reachable only through a private endpoint (rules 4–8) |
| 2 | CORS origins hard-coded in code, including `http://` and localhost origins, because screens and API are on different addresses | `be-main/src/main/java/sreenidhi/microfinanceSystem/config/SecurityConfig.java:83`; `be-main/src/main/java/sreenidhi/microfinanceSystem/config/WebConfig.java:18` | Mostly no: web screens become same-origin (rule 14); the only remaining origin is the Android app's `https://localhost`, from env |
| 3 | Frontend takes the API address at build time from `VITE_API_BASE_URL` | `fe-main/src/api/axiosInstance.js:11-20` | Yes (T-00 rule 14); production web value becomes `https://<webHost>/api` |
| 4 | No web firewall, no rate limit, no geo rule | absence in `be-main/` and `fe-main/` | No → WAF rule 16 |

## 4. Differs from legacy

Differences from the legacy hosting and from **T-28 / T-30** this ticket extends:

| # | Legacy / T-28 / T-30 | New | Why (issue / decision) |
|---|---|---|---|
| 1 | T-28 (amended 2026-12-18): separate `vnet-sn-prod`, `pe-mysql-sn-prod`, Storage/KV SEs, `acrsnprod`, no Front Door yet | Shared Front Door `afd-infinevo-shared` (`sn-prod` endpoint, routes, `wafsnprod`) added — the only shared item | P-3/P-3b/P-4 amended 2026-12-18: separate VNets & isolated `acrsnprod`; Front Door only shared |
| 2 | T-28 rule 7 / 18: `<apiHost>` bound on Container App; `<webHost>` on Static Web App | Both domains terminate on Front Door (`joinFrontDoor=true`); origins keep default hosts only | Rule 13; `cae-sn-prod` stays in place without recreation |
| 3 | T-28 rule 8 / T-30 rule 27: CORS list `https://<webHost>,https://localhost` | `https://localhost` only; web is same-origin via `/api` route | One less cross-origin surface |
| 4 | T-28 rule 9: no web firewall; open question 4 | WAF `wafsnprod`: rate limit 600/min, canary, India-only with health/version/download exemptions | Rule 16; open questions 1–2 |
| 5 | T-30 rule 12: health job calls revision FQDN directly | Control-plane health states only; `verify` keeps Front Door path | Rule 22; ingress refuses non-Front Door callers |
| 6 | T-30 rule 17.1: keystore read from runner | Runner opens temporary `/32` `ipRule` via `kv-ip.sh` before read and closes in `always()` | Rule 21; vault ACL is `Deny` |
| 7 | T-28 rule 18 / T-30 rule 25: `SWA_API_ORIGIN` required when `SWA_CONFIG=1` | Optional; `forwardingGateway` from `SWA_FRONT_DOOR_ID` + `SWA_WEB_HOST` | Rule 15 |
| 8 | HCM W-51 plan: `X-Azure-FDID` check deferred to D-155/W-57 | Done here in `FrontDoorIdFilter` | Defence in depth on shared Front Door ID |
| 9 | T-28 cost table ≈ 295–315 USD/month (separate VNet + 1 MySQL PE already included) | **+ ≈ 16–21**: WAF policy (`wafsnprod`) ≈ 6, Front Door routes/egress ≈ 10–15 (profile base fee is platform's) | Section 8 cost |

**What this trades away** (for the owner to accept):
- **Standard Front Door only**: no managed OWASP rules, no Private Link origin; origin protection is `AzureFrontDoor.Backend` IP filter + `X-Azure-FDID` header check.
- **Public image pulls** from `acrsnprod` stay over managed identity `AcrPull` (isolated in `rg-sn-prod`, Basic tier).

## 5. Database

**N/A — no Flyway migration, no table, no action seed.** T-51 changes no schema and no endpoint, so there is no
`V<n>__T-51_*.sql`, no `sn_core.actions` row and no `role_action_mapping` row. (Next free number on `develop` at
spec time: `V10`, for whoever needs it.)

Data from legacy: N/A — infrastructure only.

## 6. Domain / DTOs

No domain classes. Backend files and configuration:

| Class / file | Package / path | New/Changed | Content |
|---|---|---|---|
| `FrontDoorProperties` | `common.web` | New | `@ConfigurationProperties("app.front-door")`: `String id` |
| `FrontDoorIdFilter` | `common.web` | New | Rule 12 |
| `SecurityConfig` | `common.security` | Changed (T-00/T-28/T-30 class) | registers `FrontDoorIdFilter` before `AppVersionFilter` |
| `application-prod.yml` | `backend/src/main/resources/` | Changed | `app.front-door.id: ${FRONT_DOOR_ID:}` |
| `application.yml` | same | Changed | `app.front-door.id:` empty default (local: check off) |

Container App env (T-28 section 6 table) adds one row and changes one value:

| Env var | Value | Source |
|---|---|---|
| `FRONT_DOOR_ID` | `frontDoorId` parameter | plain (an identifier) |
| `CORS_ALLOWED_ORIGINS` | `https://localhost` | plain (was `https://<webHost>,https://localhost`) |

Frontend files: `frontend/scripts/swa-config.mjs`, `frontend/swa/staticwebapp.config.template.json` (rule 15);
no React code changes.

## 7. Endpoints

**N/A — no new endpoint and no new action code.** Behaviour change on every existing endpoint in `prod` when
`FRONT_DOOR_ID` is set: a request without the matching `X-Azure-FDID` header gets 403 `ORIGIN_NOT_ALLOWED` (rule 12),
except `/actuator/health/**`. The acting user is unaffected (the filter runs before authentication and never reads
the body).

## 8. Service logic

**Repository layout (new / changed):**

```
infra/azure/
  main.bicep                       # joinFrontDoor, frontDoorId, frontDoorBackendPrefixes params (VNet/PE already in T-28)
  main.bicepparam                  # readEnvironmentVariable() rows for SN_JOIN_FRONTDOOR, FRONT_DOOR_ID, AFD_BACKEND_PREFIXES
  modules/containerapps.bicep      # no custom domain & ipSecurityRestrictions + FRONT_DOOR_ID when joinFrontDoor=true;
                                   #   CORS = https://localhost; output apiOriginHost
  modules/staticweb.bicep          # no custom domain when joinFrontDoor=true; output webOriginHost
  modules/rbac.bicep               # + Key Vault Contributor for id-sn-github-prod on kv-sn-prodd (rule 21)
  shared/frontdoor-sn.bicep        # NEW: rules 13, 16, 17; deployed to rg-infinevo-shared by platform admin
  shared/frontdoor-sn.bicepparam   # NEW: webHost, apiHost, apiOriginHost, webOriginHost, actionGroupId, waf params from env
  scripts/afd-prefixes.sh          # NEW: rule 11
  scripts/verify-network.sh        # NEW: rule 18
  README.md                        # Front Door onboarding steps; what-if noise; cost delta
scripts/ci/wait-revision.sh        # rule 22
scripts/ci/kv-ip.sh                # NEW: rule 21
.github/workflows/deploy.yml       # publish job: kv-ip open / always close (rule 21)
.github/workflows/pr-checks.yml    # bicep job covers shared/*.bicep (rule 25)
frontend/scripts/swa-config.mjs, frontend/swa/staticwebapp.config.template.json   # rule 15
backend/src/main/java/.../common/web/FrontDoorIdFilter.java, FrontDoorProperties.java  # rule 12
docs/runbooks/network-cutover.md   # NEW: zero-recreate Front Door onboarding steps below
docs/runbooks/release.md           # T-30: note on rule 22 and vault rule in publish
```

**Front Door onboarding (`docs/runbooks/network-cutover.md`), zero container recreation needed; each step safe to stop after:**

0. **Preconditions** (platform + T-28): `afd-infinevo-shared` exists in `rg-infinevo-shared`, HCM deploy scripts explicitly pin `CUSTOM_DOMAIN` so adding Shreenidhi domains cannot affect HCM, and T-28 (`vnet-sn-prod`, `snet-sn-cae`, `pe-mysql-sn-prod`, Service Endpoints) is already deployed. `verify-network.sh --pre` confirms these.
1. **Merge and image**: T-51 merged to `main`; T-30 deploys the image containing `FrontDoorIdFilter` (`FRONT_DOOR_ID` still empty, WARN logged).
2. **Front Door in front of existing origins** (platform admin runs `shared/frontdoor-sn.bicep` with `apiOriginHost` = `ca-sn-api-prod` default FQDN and `webOriginHost` = `swa-sn-web-prod` default host). Add `_dnsauth` TXT records; confirm custom domains `Approved` and certificates issued. Check: `https://sn-prod-<hash>.z01.azurefd.net/` serves the app with `X-Infinevo-Origin: sn-web`.
3. **DNS move**: point `<webHost>` and `<apiHost>` CNAMEs to the Front Door endpoint host. Set repository variable `FRONT_DOOR_ID` and update `SN_MYSQL_PUBLIC_ACCESS=false`. Check: `verify-network.sh --step 3`.
4. **Lock origins in place (NO recreate window!)**: Run `afd-prefixes.sh` → export `AFD_BACKEND_PREFIXES`, `FRONT_DOOR_ID`, `SN_JOIN_FRONTDOOR=true`, then run `what-if` → `deploy`. Container App and Static Web App custom domains are removed in-place, `ipSecurityRestrictions` + `FRONT_DOOR_ID` apply, and CORS restricts to `https://localhost` (`cae-sn-prod` and `apiOriginHost` never change!).
5. **Close web origin**: T-30 (or manual build) deploys frontend with `SWA_FRONT_DOOR_ID` and `SWA_WEB_HOST` set (`SWA_API_ORIGIN` unset), enabling `forwardingGateway` and `/api` same-origin routing. Check: full `verify-network.sh` + M1–M8 pass; record results in README.

**Cost delta** (above T-28's `~$295–315/mo`, because `vnet-sn-prod` and `pe-mysql-sn-prod` are already included in T-28):

| Item | ≈ USD/month |
|---|---|
| WAF policy `wafsnprod` (Standard) with 3 custom rules | 6 |
| Front Door routes, requests and egress share (`afd-infinevo-shared` base fee is platform's) | 10–15 |
| **Delta** | **≈ 16–21** |

## 9. Screens

**N/A — no screen.** The frontend change is hosting configuration only (rule 15):

| Item | Detail |
|---|---|
| Files | `frontend/scripts/swa-config.mjs`, `frontend/swa/staticwebapp.config.template.json` |
| Route + required action | — |
| Menu entry | — |
| Replaces legacy screens | — |

## 10. Edge cases

- **`AzureFrontDoor.Backend` prefixes change** (they do, a few times a year): a request from a new Front Door
  backend address is refused at the ingress until the next infra deploy re-resolves the tag. Symptom: Front Door origin
  health drops and `alert-sn-afd-origin-unhealthy` fires. Fix: `afd-prefixes.sh`, what-if, deploy. The README puts
  this first in "when an alert fires".
- **Front Door health probe vs `FrontDoorIdFilter`**: probes hit `/actuator/health/readiness`, which the filter
  exempts; Container Apps' own probes hit the container directly and are exempt too. Nothing else is exempt.
- **Forgotten `FRONT_DOOR_ID`** on the app: the check is off, one WARN at start-up, and manual check M4 fails. Not
  fatal by design (T-31a copies, step 1 of the cutover).
- **Admin leaves public access on** (laptop dies): the trap closes it; if not, `open` always created an `admin-` rule,
  so the nightly alert still fires after 12 h; `status` exits 1 either way.
- **Admin's vault rule left behind**: `kv-firewall.sh status` exits 1; `close` removes every `admin-` rule; the
  pipeline's `kv-ip.sh close` removes every `ci-` rule in `always()`.
- **Pipeline runner address changes between `open` and the secret read**: the read fails with 403; the job fails; the
  `always()` step still closes. Re-run the job.
- **MySQL public access switch is slow** (a minute or more per server): `open` waits for state `Ready` before adding
  the rule; `close` does not wait.
- **Restore test creates a new server** (T-28 rule 12): it starts in public-access mode with no private endpoint.
  `docs/runbooks/restore-test.md` covers opening a temporary `/32` rule and deleting the restored server after.
- **Users behind a corporate proxy outside India** with `wafGeoRestrict=true`: blocked. Owner's call (open question
  1); the temporary fix is `SN_WAF_GEO_RESTRICT=false` and a redeploy of `frontdoor-sn.bicep`.
- **Static Web App `forwardingGateway` without the matching route**: a `<webHost>` request that reaches the Static
  Web App without `X-Azure-FDID` (none should) gets 403 from the Static Web App itself.
- **Same-origin `/api` and the SPA fallback**: `rt-sn-prod-web-api` matches before `rt-sn-prod-web` (longest path
  wins on Front Door), so `/api/*` never reaches the Static Web App's fallback. The template adds `/api/*` to
  `navigationFallback.exclude` anyway, so a misrouted call fails loudly (404) instead of serving `index.html`.
- **Android app after cutover**: unchanged address `https://<apiHost>/api`, now via Front Door; CORS origin
  `https://localhost` kept. Installed apps need no update.
- **T-31a temporary copy**: `joinFrontDoor=false` keeps the T-28 shape in another resource group, no Front Door.

## 11. Tests

**Backend unit**
| ID | Class/method | Given / When / Then |
|---|---|---|
| U1 | `FrontDoorIdFilterTest` (MockMvc, standalone) | id configured; request with the matching `X-Azure-FDID` → chain continues (200 from a stub) |
| U2 | `FrontDoorIdFilterTest` | id configured; header missing → 403 problem body `code=ORIGIN_NOT_ALLOWED`; wrong case / wrong value → 403 |
| U3 | `FrontDoorIdFilterTest` | id configured; `GET /actuator/health/readiness` without header → passes |
| U4 | `FrontDoorIdFilterTest` | id empty → any request passes; with profile `prod` the start-up log has exactly one WARN naming `FRONT_DOOR_ID` |
| U5 | `SecurityConfigOrderTest` | filter chain order: `FrontDoorIdFilter` before `AppVersionFilter` before the token filter |

**Backend integration (Testcontainers MySQL 8.4)**: no new endpoint, so no 403-per-endpoint rows beyond I2.
| ID | Call | User/action | Expected |
|---|---|---|---|
| I1 | Profile `prod` with `FRONT_DOOR_ID=<guid>`, `CORS_ALLOWED_ORIGINS=https://localhost`; pre-flight and `GET` on a T-00 test endpoint from `Origin: https://localhost` with the header and a token | user with the action | 200 with `Access-Control-Allow-Origin: https://localhost` |
| I2 | Same context; `POST /api/auth/login` without `X-Azure-FDID` | — | 403 `ORIGIN_NOT_ALLOWED`, no CORS headers; the login attempt is **not** counted toward T-01's lockout (the filter runs first) |
| I3 | Same context; `GET /actuator/health/readiness` without the header | — | 200 |
| I4 | Profile `prod` without `FRONT_DOOR_ID` | — | context starts; requests pass without the header; WARN logged once |

**CI checks (`pr-checks.yml`)**
| ID | Job | Expected |
|---|---|---|
| C1 | `bicep`: build and lint `infra/azure/main.bicep`, `modules/*.bicep`, **`shared/*.bicep`**; `build-params` for both `.bicepparam` files with the CI dummy values of rule 25 | zero errors or warnings |
| C2 | `bicep`: T-28 C2 grep (no e-mails, password literals, GUIDs outside `rbac.bicep`) now also over `shared/` and `scripts/` | none found |
| C3 | `bicep`: `shellcheck` all scripts; `db-firewall.sh`, `kv-firewall.sh`, `scripts/ci/kv-ip.sh` contain `trap` for `EXIT` and `INT`; `afd-prefixes.sh` exits non-zero on an empty array (unit run with a stub `az` on `PATH`) | passes |
| C4 | `release-scripts` (T-30 rule 31): `wait-revision.sh` contains no `curl` to a revision FQDN | passes |

**Playwright (`frontend/e2e/T-51-front-door-config.spec.ts`)**
| ID | User | Steps | Expected |
|---|---|---|---|
| P1 | — | Run `swa-config.mjs` with `SWA_CONFIG=1 SWA_FRONT_DOOR_ID=<guid> SWA_WEB_HOST=app.example.test`, `SWA_API_ORIGIN` unset, into a temp `dist/` | `forwardingGateway.requiredHeaders["X-Azure-FDID"]` = the guid, `allowedForwardedHosts` = `["app.example.test"]`; CSP `connect-src 'self'` with nothing after it; `/api/*` in `navigationFallback.exclude`; T-28 and T-30 headers, routes and `mimeTypes` unchanged |
| P2 | — | Run with `SWA_CONFIG=1` and `SWA_API_ORIGIN=https://api.example.test`, no Front Door vars | T-28 P1 output: `connect-src 'self' https://api.example.test`, no `forwardingGateway` |
| P3 | — | Run with `SWA_CONFIG=1` and nothing else; then with `SWA_FRONT_DOOR_ID=not-a-guid`; then `SWA_WEB_HOST=https://x` | each exits non-zero naming the variable; no file written |
| P4 | — | `vite preview` of a build made with `VITE_API_BASE_URL=https://app.example.test/api` and the P1 config's CSP as preview headers; open `/` | app shell loads; no CSP violation in the console (`connect-src 'self'` covers same-origin `/api`) |

**Manual (production, during and after the cutover; HCM admin + platform admin; results in the README run log)**
| ID | Steps | Expected |
|---|---|---|
| M1 | Re-run `what-if` for `main.bicep` and `frontdoor-sn.bicep` with the same parameters | no changes except rule 24 noise; nothing outside `rg-sn-prod` from `main.bicep` |
| M2 | `verify-network.sh` full run | all `PASS` |
| M3 | From a laptop: `mysql -h mysql-sn-prod…`; `nslookup mysql-sn-prod.mysql.database.azure.com` | refused (public access disabled); resolves to a public address outside the network and to `10.40.3.x` inside (`caj-flyway-prod` log line) |
| M4 | `curl https://<apiOriginHost>/api/auth/login` from the laptop; then the same with the real `X-Azure-FDID` | 403 both times (ingress IP restriction first); `https://<apiHost>/api/auth/login` without a body → 400 from the app (Front Door stamps the real id) |
| M5 | `https://<apiHost>/?wafcanary=block`; 700 requests in one minute to `https://<webHost>/` from one address | 403; 403s after the threshold, cleared a minute later |
| M6 | With `wafGeoRestrict=true`, a request from outside India via a VPN to `/` and to `/actuator/health/readiness` | `/` → 403; health → 200 |
| M7 | `db-firewall.sh open primary` (or `replica` if `deployReplica=true`) → `mysql` as `sn_report` → `close` → `status` | works while open; `status` exits 0 and shows `Disabled` after; Activity Log shows the rule write/delete and server updates |
| M8 | One full T-30 release after cutover, then one rollback | release green (publish opened and closed the vault rule: `kv-firewall.sh status` exits 0 after); rollback green |

## 12. Rollback

- **Code:** revert the PR. `FrontDoorIdFilter` with an empty id and the old `swa-config.mjs` mode change nothing.
- **Steps 2–3 (Front Door, DNS):** point the CNAMEs back at the Container App and Static Web App (their bindings still
  exist until step 4); leave or delete the Front Door pieces (`frontdoor-sn.bicep` resources only; the shared profile
  is never deleted).
- **Step 4 (`joinFrontDoor=true`):** redeploy `main.bicep` with `joinFrontDoor=false`: removes `ipSecurityRestrictions` and `FRONT_DOOR_ID` check and restores direct origin bindings without rebuilding `cae-sn-prod` or touching MySQL.
- **Step 5 (Static Web App):** redeploy the frontend once with `SWA_API_ORIGIN` set and the Front Door vars unset.
- **Database:** no Flyway file; nothing to undo.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: `pe-mysql-sn-prod`, `publicNetworkAccess` off, `db-firewall.sh` toggle, `kv-firewall.sh`
- [ ] `docs/base/api.md`: one address for the web (`/api` on `<webHost>`); CORS list `https://localhost`; 403
      `ORIGIN_NOT_ALLOWED`; `X-Azure-FDID`
- [ ] `docs/base/screens.md`: N/A, no screen
- [ ] `docs/architecture.md` §11: diagram with own `vnet-sn-prod` (`10.40.0.0/16`), own `acrsnprod`, shared `afd-infinevo-shared`; `rg-infinevo-shared` Front Door pieces; §12 N7 route
- [ ] T-28 spec cross-refs: rules 7–9, 17, 18, 21 (`Key Vault Contributor`) updated for Front Door cutover
- [ ] `docs/order-of-work.md` D7 and `docs/tracker.md`
- [ ] `docs/KNOWN_GAPS.md`: row "Origin protection is an IP boundary plus a header check, not Private Link (Front Door Standard)"
- [ ] `docs/decisions.md`: P-3, P-3b "Blocks" → done; new rows for open questions 1–3 once answered
- [ ] `CHANGELOG`

## 14. Assumptions

1. **`afd-infinevo-shared` is Front Door Standard** in `rg-infinevo-shared`, and HCM deploy scripts pin `CUSTOM_DOMAIN` before Shreenidhi attaches its custom domains (`verify-network.sh --pre` verifies preconditions).
2. **`vnet-sn-prod` (`10.40.0.0/16`), `snet-sn-cae`, `snet-sn-pe`, and `pe-mysql-sn-prod`** already live in `rg-sn-prod` from T-28 (Zero cross-RG VNet or DNS zone access required).
3. If `afd-infinevo-shared` is later upgraded to Premium (or `originResponseTimeoutSeconds` is adjusted from `60` to `120` across the shared profile), the IP boundary can move to Private Link in a future ticket.
4. Container Apps supports `ipSecurityRestrictions` with the full `AzureFrontDoor.Backend` list (HCM does this,
   W-51 plan §2.5). If a size limit appears, the fallback is Premium Private Link (assumption 3).
5. Front Door overwrites any client-sent `X-Azure-FDID` with the profile's id, so the header check cannot be spoofed
   through Front Door; the IP boundary stops direct calls.
6. `FRONT_DOOR_ID` is an identifier (it appears in every forwarded request header), so it may be a repository variable
   and a plain env var; it is still never committed.
7. T-51 is built and cut over like T-28/T-30: a developer prepares the files; the Azure steps are run by an HCM admin
   (`main.bicep`) and the platform admin (`frontdoor-sn.bicep`).
8. The Front Door custom-domain hosts are subdomains (as T-28's examples `app.<domain>`, `api.<domain>`), so a
   CNAME suffices; an apex host would need an alias record at the DNS provider.

## 15. Open questions

| # | Question | Suggested answer |
|---|---|---|
| 1 | **India-only at the Front Door** (T-28 open question 4 said "comes back with Front Door, India only"): on from day one (`wafGeoRestrict=true`) with the three path exemptions of rule 16, or off until someone asks? | **On.** Staff and customers are in Karnataka; the exemptions keep monitoring and the pipeline working. The owner can switch it off with one parameter |
| 2 | **Rate limit threshold** per client address per minute | **600** (10 requests a second). A branch office on one address with 20 agents collecting at once is well under it; a scripted attack is not |
| 3 | **Retire `<apiHost>` later?** It is kept for the Android app and the availability tests | **Keep it** until every installed app is on a build whose `VITE_API_BASE_URL` is `https://<webHost>/api` (a T-30 release can switch the app build too, raising the minimum version). Retire in a later ticket; nothing in T-51 depends on it |
| 4 | **Maintenance window** | **None needed** — `cae-sn-prod` is already inside `vnet-sn-prod` (`snet-sn-cae`) from T-28; enabling `joinFrontDoor=true` updates ingress in place |
| 5 | Who is **the platform admin** for `frontdoor-sn.bicep` and the pre-checks of step 0: one of the HCM admins, or Mohit (mbirla, P-6)? | Name one person in the tracker row at `/approve`; no name goes in the repo |
