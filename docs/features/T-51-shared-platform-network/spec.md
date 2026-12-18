# T-51 — Join the shared platform network

| Field | Value |
|---|---|
| Status | APPROVED |
| Phase | D. Migration and Azure (D7 in `docs/order-of-work.md`) |
| Loan type | Core (infrastructure; serves both loan types) |
| Branch | `feature/T-51-shared-platform-network` (from `develop`) |
| PR | #… |
| Depends on | **T-28** (Azure production) and **T-30** (release pipeline): both APPROVED, **not yet MERGED** on 2026-12-14. This spec is written against their approved specs, as T-47 was against T-07/T-03. **`/deliver T-51` waits until both are MERGED and the shared production network exists** (T-28 section 4). Decisions **P-3, P-3b, P-4** (DECIDED 2026-12-14); P-6, P-8 for context |
| Approved by / date | Owner, 2026-12-15 (owner OK to approve against the APPROVED, unmerged T-28/T-30 specs, as T-47 was against T-07/T-03) |

## 1. Requirement

T-28 put the new app on Azure the simple way: every resource on its own public address, each closed by its own
firewall and Entra roles, no virtual network, no Front Door (T-28 section 1, owner 2026-12-07). The owner decided on
2026-12-14 that the three Infinevo apps share one production network and one Front Door (P-3, P-3b, P-4). T-51 moves
Shreenidhi's production into it, so that:

- the database, Key Vault and customer-file storage answer **only inside the network**: no `AllowAzureServices` rule,
  no public endpoints at rest (closes the trade-offs T-28 section 4 accepted);
- the backend runs in Shreenidhi's **own subnet `snet-sn-cae`** of the shared network `vnet-platform-prod`;
- users reach the screens and the API through the **shared Front Door `afd-infinevo-shared`** with Shreenidhi's own
  web firewall rules (rate limit, and the India-only filter that T-28 open question 4 deferred to Front Door);
- the screens and the API share **one address** (`/api` on `<webHost>`), so browser CORS goes away (T-28 section 4,
  "Adding the network later");
- the admin's "open firewall, work, close" routine (T-28 rule 5) keeps working with public access normally off.

**Who uses it:** HCM Suite admins (deploy, cut over, operate); the platform admin who owns `rg-infinevo-shared` (Front
Door routes, one-time); T-30's pipeline (same jobs, two script changes); every user, invisibly.

**Not in T-51:**
- The shared network itself: `vnet-platform-prod`, its subnets, the shared private DNS zones, the Front Door profile
  and `snet-shrd-ops`. They are platform work and must exist before the first step (assumption 1).
- Private access to the shared registry `crinfinevo` (P-4). Image pulls stay on the registry's public endpoint, as for
  the other two apps (Known gap, section 13).
- A standing ops container or jump machine in `snet-shrd-ops` (platform decision, HCM plan §8c: declined).
- Front Door Premium features (managed OWASP rule sets, Private Link origins): the shared profile is Standard
  (assumption 2).
- Go-live (T-31). T-51 can run before or after go-live; the cutover runbook says what differs (section 8).

## 2. Business rules

Naming as T-28: `<env>` = `prod`; `<webHost>`, `<apiHost>` are the deploy parameters settled in T-28 step 8.
Shared names come from P-3b and the platform plan (`D:\Infinevoclouds\.claude\outputs\2026-09-19-plan-W-51-networking-rev3.md`,
cited below as `W-51 plan §n`): resource group `rg-infinevo-shared`, network `vnet-platform-prod` `10.30.0.0/16`,
Shreenidhi's subnet `snet-sn-cae` `10.30.6.0/23`, private-endpoint subnet `snet-shrd-pe` `10.30.3.0/24`, ops subnet
`snet-shrd-ops`, Front Door profile `afd-infinevo-shared` (Standard), workspace `law-infinevo-shared`.

**Placement**
1. T-28 rule 1 stays: every Shreenidhi resource is in `rg-sn-prod`, and `infra/azure/main.bicep` deploys only there.
   Two bounded exceptions, both new:
   - `main.bicep` **reads** (`existing`) the shared network, its two subnets and the three private DNS zones in
     `rg-infinevo-shared`, by name, through parameters (rule 3). The private endpoints it creates in `rg-sn-prod`
     register their A records in those shared zones (that is what the zones are for, P-3).
   - Shreenidhi's Front Door pieces (endpoint, origin groups, routes, rule set, WAF policy, security policy, custom
     domains) are **children of the shared profile**, so they must live in `rg-infinevo-shared`. They are in a separate
     template **`infra/azure/shared/frontdoor-sn.bicep`**, deployed to `rg-infinevo-shared` by the platform admin
     (T-28 rule 24 applies: what-if, read, create). `main.bicep` never includes it. Every resource in it carries the
     T-28 tags plus `ticket=T-51`, and its names start with `sn-` or end in `-sn-prod`, so the three apps' pieces on the
     one profile never collide.
2. Tags: T-28 rule 2, with `ticket=T-51` on the resources this ticket adds (private endpoints, NICs, Front Door
   pieces); the recreated environment and app keep `ticket=T-28`.
3. New parameters in `main.bicep` / `main.bicepparam` (all read from environment variables, none committed with a value):

   | Parameter | Env var | Default | Meaning |
   |---|---|---|---|
   | `joinSharedNetwork` | `SN_JOIN_SHARED_NETWORK` | `true` | `false` reproduces the T-28 shape (public endpoints, no Front Door header check). Only for a T-31a temporary copy that has no subnet. Production is always `true` |
   | `sharedResourceGroup` | `SN_SHARED_RG` | `rg-infinevo-shared` | where the network, zones and Front Door profile live |
   | `platformVnetName` | `SN_PLATFORM_VNET` | `vnet-platform-prod` | P-3b |
   | `caeSubnetName` | `SN_CAE_SUBNET` | `snet-sn-cae` | P-3b |
   | `peSubnetName` | `SN_PE_SUBNET` | `snet-shrd-pe` | P-3 |
   | `frontDoorId` | `FRONT_DOOR_ID` | `''` | the shared profile's `frontDoorId` GUID (an identifier, not a secret); rule 12 |
   | `frontDoorBackendPrefixes` | `AFD_BACKEND_PREFIXES` (JSON array) | `[]` | `AzureFrontDoor.Backend` prefixes resolved by `scripts/afd-prefixes.sh`; rule 11 |

   `frontdoor-sn.bicep` / `frontdoor-sn.bicepparam` take `webHost`, `apiHost`, `apiOriginHost` (the Container App's
   default FQDN, a `main.bicep` output), `webOriginHost` (the Static Web App default hostname, a `main.bicep` output),
   `actionGroupId` (rule 17), `wafGeoRestrict` (`SN_WAF_GEO_RESTRICT`, default `true`, rule 16),
   `wafRateLimitPerMinute` (`SN_WAF_RATE_LIMIT`, default `600`, rule 16) and `tags`.

**Private endpoints and public access off** (P-3)
4. Four private endpoints in `rg-sn-prod`, NIC in `snet-shrd-pe`, each with a private DNS zone group on the shared
   zone (the zones already exist and are linked to the network, assumption 1):

   | Private endpoint | Target | Sub-resource | Shared zone |
   |---|---|---|---|
   | `pe-mysql-sn-prod` | `mysql-sn-prod` | `mysqlServer` | `privatelink.mysql.database.azure.com` |
   | `pe-mysql-sn-prod-replica` | `mysql-sn-prod-replica` | `mysqlServer` | `privatelink.mysql.database.azure.com` |
   | `pe-kv-sn-prod` | `kv-sn-prod` | `vault` | `privatelink.vaultcore.azure.net` |
   | `pe-stsndocsprod-blob` | `stsndocsprod` | `blob` | `privatelink.blob.core.windows.net` |

   The servers keep their public names (`mysql-sn-prod.mysql.database.azure.com` and so on): inside the network the
   shared zone resolves them to `10.30.3.x`, so **no connection string, env var or Bicep output changes** (T-28
   section 6 env vars untouched). The MySQL servers were created in public-access mode (T-28 rule 4), which is the mode
   that accepts a private endpoint without a rebuild (T-28 section 4; W-51 plan §2.2 table). A replica accepts its own
   private endpoint (assumption 4).
5. **MySQL** primary and replica, after the endpoints resolve (cutover step 5): `network.publicNetworkAccess: Disabled`
   and the `AllowAzureServices` rule **removed** from the templates. The three users, TLS, parameters, diagnostics,
   backups, replica and locks are unchanged (T-28 rules 11–15, 22).
6. **Key Vault** `kv-sn-prod`: `publicNetworkAccess` stays `Enabled` **with `networkAcls.defaultAction: 'Deny'` and
   `bypass: 'AzureServices'`**, no `ipRules` and no `virtualNetworkRules` at rest, plus the private endpoint. Public
   access is not set to `Disabled` because (a) `main.bicep` reads `mysql-admin-password` with `getSecret` through
   Resource Manager, a trusted service, and (b) the admin and the pipeline make data-plane calls from outside the
   network (rules 19, 21). Same pattern as HCM (W-51 plan §2.3, finding F-3). The vault has no open public endpoint at
   rest; it opens for one address at a time (rule 19).
7. **Storage** `stsndocsprod`: `publicNetworkAccess: 'Disabled'`, `networkAcls.defaultAction: 'Deny'`, `bypass:
   'AzureServices'` (for diagnostics and backup services), plus the blob private endpoint. The app reaches it through
   `id-sn-app-prod` from inside the network (T-29). Nobody needs the storage data plane from a laptop; if that changes,
   the route is `snet-shrd-ops` (platform), not a public rule.

**Container Apps in the shared network** (P-3b)
8. A Container Apps environment **cannot join a network after creation** (T-28 section 4). `cae-sn-prod` is
   **deleted and recreated with the same name** in a maintenance window (section 8), with
   `vnetConfiguration.infrastructureSubnetId` = `snet-sn-cae`, `internal: false`, workload profile Consumption, logs to
   `log-sn-prod` as before. `ca-sn-api-prod` (T-28 rule 17, T-30 rule 27) and `caj-flyway-prod` (T-30 rule 26) are
   recreated in it by the same modules with the same names, env vars and identities. Because the names are unchanged,
   T-30's workflows, `live-image.sh` and the alert rules keep working; only the app's **default FQDN changes** (it
   carries the environment's unique domain), and that FQDN is a Front Door origin, not a user address (rule 13).
9. Ingress stays **external** (`external: true`, HTTPS only, TLS 1.2): the shared Front Door is Standard and has no
   Private Link origin (W-51 plan §3d), and the T-30 release jobs talk to the app's control plane only. The Container
   App's **custom domain binding for `<apiHost>` is removed**: the domain now terminates on Front Door (rule 13). The
   Static Web App's custom domain `<webHost>` is removed for the same reason.
10. The Flyway job `caj-flyway-prod` runs inside `snet-sn-cae`, so it reaches MySQL over the private endpoint. Nothing
    else changes in T-30 rules 10 and 19.

**Origin protection** (W-51 plan §2.5, finding F-2; HCM deferred the header check to W-57, Shreenidhi does both now)
11. `ca-sn-api-prod` ingress gets `ipSecurityRestrictions` with one `Allow` rule per prefix in `frontDoorBackendPrefixes`
    (rule 3); when any allow rule exists, the ingress refuses everything else with 403. The prefixes are the
    `AzureFrontDoor.Backend` service tag for `centralindia`, resolved by `infra/azure/scripts/afd-prefixes.sh` (`az
    network list-service-tags --location centralindia`, prints a JSON array, fails if the tag is missing or the array is
    empty). The README says to re-run it before **every** infra deploy; a what-if that shows prefix changes is normal and
    must be applied (the tag changes over time). Container Apps health probes come from inside the environment and are
    not affected. With `joinSharedNetwork=false` the list is empty and nothing is restricted.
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
    2. both MySQL servers `publicNetworkAccess = Disabled` and no firewall rule at all; storage
       `publicNetworkAccess = Disabled`; Key Vault `networkAcls.defaultAction = Deny` with zero `ipRules`;
    3. the four private endpoints are `Approved` and each shared zone holds an A record for the resource in `10.30.3.0/24`;
    4. `https://<webHost>/` → 200 with `X-Infinevo-Origin: sn-web`; `https://<webHost>/api/actuator/health/readiness`
       and `https://<apiHost>/actuator/health/readiness` → 200 with `X-Infinevo-Origin: sn-api`;
    5. `https://<apiHost>/?wafcanary=block` → 403;
    6. direct origin access refused: `https://<apiOriginHost>/` → 403 (ingress IP restriction) and
       `https://<webOriginHost>/` → 403 (forwarding gateway);
    7. `db-firewall.sh status` and `kv-firewall.sh status` exit 0.

    `--pre` runs only the platform preconditions of section 8 step 0; `--step n` runs the checks that apply after
    cutover step `n`.

**Admin routine** (T-28 rule 5 changed; HCM break-glass pattern, W-51 plan §8c)
19. `infra/azure/scripts/db-firewall.sh`:

    | Command | What it does now |
    |---|---|
    | `open [primary\|replica\|both]` | for each target: set `publicNetworkAccess=Enabled` (`az mysql flexible-server update --public-access Enabled`; waits until the server state is `Ready`), then add rule `admin-<yyyyMMddHHmm>` for the caller's `/32` as before. Prints only the rule name |
    | `close` | remove every `admin-` rule on both servers, then set `publicNetworkAccess=Disabled` on both |
    | `status` | lists rules and `publicNetworkAccess` per server. Exits 1 if any `admin-` rule exists **or** public access is `Enabled` on either server |

    The `EXIT`/`INT`/`TERM` traps now run the full `close` for the servers the session opened. Default target stays
    `replica`. The nightly `alert-sn-db-firewall-open` (T-28 rule 5) still catches a leftover `admin-` rule; because
    `open` always creates one, a forgotten session is still caught even though the real exposure is the access
    switch. New `infra/azure/scripts/kv-firewall.sh open|close|status` does the same for the vault with an
    `ipRules` entry `admin-<yyyyMMddHHmm>` for the caller's `/32` (`az keyvault network-rule add/remove`);
    `seed-secrets.sh`, `create-db-users.sh` and T-30's `seed-android-keystore.sh` call `kv-firewall.sh open`
    themselves and `close` on exit, so an admin runs them exactly as before. Working from `snet-shrd-ops` (platform)
    needs none of this; the README names it as the preferred route once the platform provides it.
20. `docs/runbooks/production-access.md` (T-28, O5): the approved support check is unchanged in who approves and what
    is read (`sn_report` on the replica); only the mechanics are `db-firewall.sh open replica` as rule 19.

**Pipeline changes** (T-30; names, jobs and approvals unchanged)
21. `publish` job (T-30 rule 17.1): before reading the keystore secrets, `scripts/ci/kv-ip.sh open` adds the runner's
    egress address (`https://api.ipify.org`, as `db-firewall.sh`) to the vault's `ipRules` as `ci-<run id>`; an
    `always()` step runs `kv-ip.sh close`, which removes every `ci-` rule. `id-sn-github-prod` gets **Key Vault
    Contributor** on `kv-sn-prod` (control plane: it may edit the vault's network rules, not read secrets; secret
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

Differences from the legacy hosting and from the **approved T-28 / T-30 specs** this ticket amends.

| # | Legacy / T-28 / T-30 | New | Why (issue / decision) |
|---|---|---|---|
| 1 | T-28 section 1: no virtual network, no private endpoints, no Front Door | Shared network, four private endpoints, shared Front Door | P-3, P-3b (owner, 2026-12-14); T-28 section 4 "later: T-51" |
| 2 | T-28 rule 4: MySQL public access with `AllowAzureServices` | Public access `Disabled`, no standing rule; private endpoints | P-3; removes the "any Azure IP" trade-off |
| 3 | T-28 rule 6: Key Vault and storage on public endpoints, Entra roles only | Key Vault ACL `Deny` + private endpoint; storage public access `Disabled` + private endpoint | P-3; HCM pattern F-3 for the vault |
| 4 | T-28 rule 7: `<apiHost>` bound on the Container App; T-28 rule 18: `<webHost>` on the Static Web App | Both domains on Front Door; origins reached by their default hosts only | Rule 13; Front Door terminates TLS |
| 5 | T-28 rule 8 / T-30 rule 27: CORS list `https://<webHost>,https://localhost` | `https://localhost` only; web is same-origin via the `/api` route | T-28 section 4 "CORS dropped"; one less cross-origin surface |
| 6 | T-28 rule 9: no web firewall; open question 4 "country filter comes back with Front Door" | WAF: rate limit, canary, India-only with health/version/download exemptions | Rule 16; open questions 1–2 |
| 7 | T-28 rule 1: Bicep never reads another resource group | Reads the shared network and zones; Front Door pieces in their own template deployed to `rg-infinevo-shared` | Rule 1; children of a shared profile cannot live elsewhere |
| 8 | T-28 rule 5: `open` adds a firewall rule | `open` also switches public access on; `close` switches it off; `status` fails on either | Rule 19; HCM break-glass §8c |
| 9 | T-30 rule 12: health job calls the revision FQDN directly | Control-plane health states only; `verify` keeps the Front Door path | Rule 22; the ingress refuses non-Front Door addresses |
| 10 | T-30 rule 17.1: keystore read from the runner against an open vault | Runner opens a one-address rule first, closes it always | Rule 21; vault ACL is `Deny` |
| 11 | T-28 rule 18 / T-30 rule 25: `SWA_API_ORIGIN` required when `SWA_CONFIG=1` | Optional; `forwardingGateway` from `SWA_FRONT_DOOR_ID` + `SWA_WEB_HOST` | Rule 15 |
| 12 | HCM W-51 plan: `X-Azure-FDID` check deferred to W-57 | Done here in `FrontDoorIdFilter` | App code is in scope for this repo; cheap defence in depth |
| 13 | T-28 cost table ≈ 415–425 USD/month | + ≈ 45–50: four private endpoints ≈ 30, WAF policy and rules ≈ 6, Front Door routes and egress share ≈ 10–15 (the profile's base fee is the platform's) | Section 8 cost |

**What this trades away** (for the owner to accept):
- **Standard Front Door only**: no managed OWASP rules, no Private Link origin; the origin boundary is an IP list plus
  a header check (W-51 plan §7 risk). The upgrade path is Premium on the shared profile, a platform decision.
- **A maintenance window** for the environment recreation (about 20 minutes, section 8 step 5). Before go-live it is
  invisible; after go-live it is announced like a release.
- **Public image pulls** from `crinfinevo` stay (P-4, Known gap).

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
  main.bicep                       # params of rule 3; module network; passes subnet/prefix/FD id to the modules below
  main.bicepparam                  # new readEnvironmentVariable() rows (rule 3)
  modules/network.bicep            # NEW: existing vnet/subnets/zones (scope sharedResourceGroup); 4 private endpoints + zone groups (rule 4)
  modules/mysql.bicep              # publicNetworkAccess Disabled; AllowAzureServices removed (rule 5)
  modules/keyvault.bicep           # networkAcls Deny/AzureServices (rule 6)
  modules/storage.bicep            # publicNetworkAccess Disabled, networkAcls Deny (rule 7)
  modules/containerapps.bicep      # vnetConfiguration (rule 8); no custom domain (rule 9); ipSecurityRestrictions (rule 11);
                                   #   FRONT_DOOR_ID; CORS value (rule 14); output apiOriginHost
  modules/flyway-job.bicep         # unchanged content; recreated in the new environment (rule 10)
  modules/staticweb.bicep          # no custom domain (rule 9); output webOriginHost
  modules/rbac.bicep               # + Key Vault Contributor for id-sn-github-prod on kv-sn-prod (rule 21)
  shared/frontdoor-sn.bicep        # NEW: rules 13, 16, 17; deployed to rg-infinevo-shared by the platform admin
  shared/frontdoor-sn.bicepparam   # NEW: webHost, apiHost, apiOriginHost, webOriginHost, actionGroupId, waf params from env
  scripts/afd-prefixes.sh          # NEW: rule 11
  scripts/db-firewall.sh           # rule 19
  scripts/kv-firewall.sh           # NEW: rule 19
  scripts/seed-secrets.sh, create-db-users.sh, seed-android-keystore.sh   # call kv-firewall.sh open/close (rule 19)
  scripts/verify-network.sh        # NEW: rule 18
  README.md                        # cutover runbook pointer; new parameters; what-if noise (rule 24); cost; ops-subnet note
scripts/ci/wait-revision.sh        # rule 22
scripts/ci/kv-ip.sh                # NEW: rule 21
.github/workflows/deploy.yml       # publish job: kv-ip open / always close (rule 21)
.github/workflows/pr-checks.yml    # bicep job covers shared/*.bicep (rule 25)
frontend/scripts/swa-config.mjs, frontend/swa/staticwebapp.config.template.json   # rule 15
backend/src/main/java/.../common/web/FrontDoorIdFilter.java, FrontDoorProperties.java  # rule 12
docs/runbooks/network-cutover.md   # NEW: the sequence below, with the checks after each step
docs/runbooks/production-access.md # rule 20
docs/runbooks/release.md           # T-30: note on rule 22 and the vault rule in publish
docs/runbooks/restore-test.md      # T-28: the restored server is public and temporary (section 10)
```

**Cutover (`docs/runbooks/network-cutover.md`), HCM admin plus the platform admin for step 2; each step ends with its
check and is safe to stop after:**

0. **Preconditions** (platform): `vnet-platform-prod` with `snet-sn-cae` (/23, no delegation, no NSG rule that blocks
   `10.30.6.0/23` → `10.30.3.0/24` on 3306/443) and `snet-shrd-pe`; the three private DNS zones exist and are linked to
   the network; `afd-infinevo-shared` exists and the admin has its `frontDoorId`. `verify-network.sh --pre` checks
   these and stops otherwise. The deploying admin needs `Microsoft.Network/virtualNetworks/subnets/join/action` on
   both subnets and *Private DNS Zone Contributor* on the three zones (HCM admins hold Contributor on the subscription,
   T-28 assumption 1).
1. **Merge and image**: T-51 merged to `main`; a normal T-30 release puts the image with `FrontDoorIdFilter` live
   (`FRONT_DOOR_ID` still empty, so the check is off and the WARN is logged). The release also ships the new
   `swa-config.mjs`, still in the `SWA_API_ORIGIN` mode because `FRONT_DOOR_ID` is not yet a repository variable.
2. **Front Door in front of the current origins** (platform admin, `frontdoor-sn.bicep` with `apiOriginHost` =
   current app FQDN and `webOriginHost` = Static Web App default host). Add the `_dnsauth` TXT records; wait until the
   custom domains show `Approved` and the certificates are issued. Check: `https://sn-prod-<hash>.z01.azurefd.net/`
   serves the app shell with `X-Infinevo-Origin: sn-web` (host-header test with `curl --resolve`).
3. **DNS move**: change the CNAMEs `<webHost>` and `<apiHost>` from the Container App / Static Web App to the Front
   Door endpoint host. Users now pass through Front Door; the old bindings still work for stragglers until step 5.
   Set repository variable `FRONT_DOOR_ID`. Check: `verify-network.sh --step 3` (routes, canary, `X-Infinevo-Origin`).
4. **Private endpoints** (first `main.bicep` deploy with `joinSharedNetwork=true` and `deployOnly=network`, a new
   `deployOnly` value that deploys only `modules/network.bicep` and the Key Vault ACL change). Check: the four
   endpoints `Approved`, A records present in the shared zones. Nothing is closed yet; the app still runs in the old
   environment over public endpoints.
5. **Maintenance window, environment recreation** (~20 min; announce as a release if after go-live):
   1. `live-image.sh` → export `API_IMAGE`, `APP_MIN_VERSION_CODE` (T-30 rule 27) so the recreated app runs the same
      image;
   2. `az containerapp delete ca-sn-api-prod`, `az containerapp job delete caj-flyway-prod`,
      `az containerapp env delete cae-sn-prod` (the delete locks of T-28 rule 22 do not cover these);
   3. `afd-prefixes.sh` → export `AFD_BACKEND_PREFIXES`; `export FRONT_DOOR_ID`; full deploy (`deployOnly=all`,
      `bootstrap=false`). This recreates the environment in `snet-sn-cae`, the app and the job, with the ingress
      restriction, `FRONT_DOOR_ID` and the reduced CORS list; it also switches MySQL and storage public access off and
      removes `AllowAzureServices`, because the app now reaches them privately. The Container App's custom domain and
      the Static Web App's are removed by the same deploy;
   4. the app's default FQDN has changed: the platform admin re-runs `frontdoor-sn.bicep` with the new `apiOriginHost`
      (what-if shows exactly one origin change). Front Door marks the origin healthy within a minute;
   5. check: `GET https://<apiHost>/actuator/health/readiness` = 200 three times (T-30 rule 14 shape); log in on
      `https://<webHost>/`; `verify-network.sh --step 5`.
6. **Close the web origin**: build and deploy the frontend once with `SWA_FRONT_DOOR_ID`, `SWA_WEB_HOST` set and
   `SWA_API_ORIGIN` unset (a normal T-30 release does this once the variables exist). Check: `verify-network.sh`
   full run passes (rule 18), including the direct-origin 403s.
7. Record dates and pass/fail in the README run log. Run the manual checks M1–M8 (section 11).

**Rollback at any step** is in section 12. **If T-51 runs before go-live**, steps 5 and 6 need no announcement; the
database is untouched throughout (private endpoints are additive).

**Cost delta** (indicative, list prices, before tax; the README table gains these rows):

| Item | ≈ USD/month |
|---|---|
| 4 private endpoints (≈ 7.3 each) | 30 |
| WAF policy (Standard) with 3 custom rules | 6 |
| Front Door routes, requests and egress for Shreenidhi's traffic (profile base fee is the platform's) | 10–15 |
| **Delta** | **≈ 45–50** |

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
- **Environment recreation fails half-way** (step 5.3): the old environment is gone, the new one failed. Re-run the
  deploy (idempotent); if the subnet is the problem, redeploy with `joinSharedNetwork=false` to get a public
  environment back in minutes, re-point Front Door's origin, then fix the subnet and repeat step 5. The database is
  untouched throughout.
- **MySQL public access switch is slow** (a minute or more per server): `open` waits for state `Ready` before adding
  the rule; `close` does not wait.
- **Restore test creates a new server** (T-28 rule 12): it starts in public-access mode with no private endpoint.
  `docs/runbooks/restore-test.md` gains one line: the restored server is temporary and public; open it with a firewall
  rule for the admin as before and delete it after. No private endpoint for a throw-away server.
- **Users behind a corporate proxy outside India** with `wafGeoRestrict=true`: blocked. Owner's call (open question
  1); the temporary fix is `SN_WAF_GEO_RESTRICT=false` and a redeploy of `frontdoor-sn.bicep`.
- **Static Web App `forwardingGateway` without the matching route**: a `<webHost>` request that reaches the Static
  Web App without `X-Azure-FDID` (none should) gets 403 from the Static Web App itself.
- **Same-origin `/api` and the SPA fallback**: `rt-sn-prod-web-api` matches before `rt-sn-prod-web` (longest path
  wins on Front Door), so `/api/*` never reaches the Static Web App's fallback. The template adds `/api/*` to
  `navigationFallback.exclude` anyway, so a misrouted call fails loudly (404) instead of serving `index.html`.
- **Android app after cutover**: unchanged address `https://<apiHost>/api`, now via Front Door; CORS origin
  `https://localhost` kept. Installed apps need no update.
- **T-31a temporary copy**: `joinSharedNetwork=false` gives the T-28 shape in another resource group, no Front Door
  (test URLs on default hosts, CORS list with the copy's web host via `webHost`).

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
| M3 | From a laptop: `mysql -h mysql-sn-prod…`; `nslookup mysql-sn-prod.mysql.database.azure.com` | refused (public access disabled); the name resolves to a public address outside the network and to `10.30.3.x` from inside (`caj-flyway-prod` log line added by T-30's `MigrationRunner`: the resolved DB address) |
| M4 | `curl https://<apiOriginHost>/api/auth/login` from the laptop; then the same with the real `X-Azure-FDID` | 403 both times (ingress IP restriction first); `https://<apiHost>/api/auth/login` without a body → 400 from the app (Front Door stamps the real id) |
| M5 | `https://<apiHost>/?wafcanary=block`; 700 requests in one minute to `https://<webHost>/` from one address | 403; 403s after the threshold, cleared a minute later |
| M6 | With `wafGeoRestrict=true`, a request from outside India via a VPN to `/` and to `/actuator/health/readiness` | `/` → 403; health → 200 |
| M7 | `db-firewall.sh open replica` → `mysql` as `sn_report` → `close` → `status` | works while open; `status` exits 0 and shows `Disabled` after; Activity Log shows the rule write/delete and two server updates |
| M8 | One full T-30 release after cutover, then one rollback | release green (publish opened and closed the vault rule: `kv-firewall.sh status` exits 0 after); rollback green |

## 12. Rollback

- **Code:** revert the PR. `FrontDoorIdFilter` with an empty id and the old `swa-config.mjs` mode change nothing.
- **Steps 2–3 (Front Door, DNS):** point the CNAMEs back at the Container App and Static Web App (their bindings still
  exist until step 5); leave or delete the Front Door pieces (`frontdoor-sn.bicep` resources only; the shared profile
  is never deleted).
- **Step 4 (private endpoints):** additive; delete them with the `network` module or leave them.
- **Step 5 (environment):** redeploy `main.bicep` with `joinSharedNetwork=false`: public environment and app with the
  T-28 shape, `AllowAzureServices` back, public access on, custom domain back on the app. The database is untouched
  (no data impact, before or after go-live); the previous image is reused through `API_IMAGE`.
- **Step 6 (Static Web App):** redeploy the frontend once with `SWA_API_ORIGIN` set and the Front Door vars unset.
- **Database:** no Flyway file; nothing to undo.

## 13. Docs to update (docs-sync)
- [ ] `docs/base/database.md`: private endpoints; public access off; the admin routine with the access switch; the
      vault routine
- [ ] `docs/base/api.md`: one address for the web (`/api` on `<webHost>`); CORS list `https://localhost`; 403
      `ORIGIN_NOT_ALLOWED`; `X-Azure-FDID`
- [ ] `docs/base/screens.md`: N/A, no screen
- [ ] `docs/architecture.md` §11: diagram with the shared network, Front Door, private endpoints (the review-page
      shape, now real); environment in `snet-sn-cae`; `rg-infinevo-shared` pieces; §12 N7 route
- [ ] T-28 spec cross-refs: rules 4–9, 17, 18, 21 (Key Vault Contributor), section 4 "later" → done in T-51; open
      question 4 answered. T-30 spec cross-refs: rules 12, 17.1, 20, 25, 27
- [ ] `docs/order-of-work.md` D7 and `docs/tracker.md`
- [ ] `docs/KNOWN_GAPS.md`: new row "Image pulls from `crinfinevo` stay on its public endpoint (P-4); a private
      endpoint for the shared registry is platform work"; new row "Origin protection is an IP boundary plus a header
      check, not Private Link (Front Door Standard)"
- [ ] `docs/decisions.md`: P-3, P-3b "Blocks" → done; new rows for open questions 1–3 once answered
- [ ] `CHANGELOG`

## 14. Assumptions

1. **The shared production network exists before the first step**: `vnet-platform-prod` with `snet-sn-cae` (/23,
   undelegated, free for a Container Apps environment) and `snet-shrd-pe`; the three private DNS zones of rule 4 exist
   in `rg-infinevo-shared` and are linked to the network; `afd-infinevo-shared` exists. `verify-network.sh --pre`
   checks all of it. If a zone is missing, the platform creates it; this repo never creates shared zones.
2. **`afd-infinevo-shared` is Front Door Standard** (W-51 plan §2.4, §3d: Standard, one profile). If the platform has
   since moved to Premium, rule 11's IP boundary can be replaced by a Private Link origin in a later ticket; nothing
   here breaks.
3. The HCM admins' subscription Contributor (T-28 assumption 1) covers subnet join and private DNS zone writes in
   `rg-infinevo-shared`; the platform admin deploys `frontdoor-sn.bicep`. No new subscription-scope role.
4. MySQL Flexible Server read replicas accept a private endpoint of their own, and a server created in public-access
   mode can later be switched to `publicNetworkAccess: Disabled` with the endpoint in place (T-28 section 4; W-51 plan
   §2.2, which proved the same for PostgreSQL). If the replica turns out to need recreation, it is recreated from the
   primary in the maintenance window (no data of its own).
5. Container Apps supports `ipSecurityRestrictions` with the full `AzureFrontDoor.Backend` list (HCM does this,
   W-51 plan §2.5). If a size limit appears, the fallback is Premium Private Link (assumption 2).
6. Front Door overwrites any client-sent `X-Azure-FDID` with the profile's id, so the header check cannot be spoofed
   through Front Door; the IP boundary stops direct calls.
7. `FRONT_DOOR_ID` is an identifier (it appears in every forwarded request header), so it may be a repository variable
   and a plain env var; it is still never committed.
8. T-51 is built and cut over like T-28/T-30: a developer prepares the files; the Azure steps are run by an HCM admin
   (`main.bicep`) and the platform admin (`frontdoor-sn.bicep`).
9. Specced against the APPROVED T-28 and T-30 specs (both unmerged on 2026-12-14). Any change to those specs at review
   or merge that touches the pieces listed in section 4 rows 2–5 and 9–11 is reflected here before `/deliver T-51`.
10. The Front Door custom-domain hosts are subdomains (as T-28's examples `app.<domain>`, `api.<domain>`), so a
    CNAME suffices; an apex host would need an alias record at the DNS provider.

## 15. Open questions

| # | Question | Suggested answer |
|---|---|---|
| 1 | **India-only at the Front Door** (T-28 open question 4 said "comes back with Front Door, India only"): on from day one (`wafGeoRestrict=true`) with the three path exemptions of rule 16, or off until someone asks? | **On.** Staff and customers are in Karnataka; the exemptions keep monitoring and the pipeline working. The owner can switch it off with one parameter |
| 2 | **Rate limit threshold** per client address per minute | **600** (10 requests a second). A branch office on one address with 20 agents collecting at once is well under it; a scripted attack is not |
| 3 | **Retire `<apiHost>` later?** It is kept for the Android app and the availability tests | **Keep it** until every installed app is on a build whose `VITE_API_BASE_URL` is `https://<webHost>/api` (a T-30 release can switch the app build too, raising the minimum version). Retire in a later ticket; nothing in T-51 depends on it |
| 4 | **Maintenance window** for the environment recreation if T-51 runs after go-live | **Sunday 03:00–04:00 IST**, the MySQL maintenance window of T-28 rule 11, announced like a release |
| 5 | Who is **the platform admin** for `frontdoor-sn.bicep` and the pre-checks of step 0: one of the HCM admins, or Mohit (mbirla, P-6)? | Name one person in the tracker row at `/approve`; no name goes in the repo |
