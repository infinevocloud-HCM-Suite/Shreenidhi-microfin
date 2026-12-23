# Azure production (`rg-sn-prod`)

Production infrastructure for **Shreenidhi Microfinance** (new platform only; legacy does not move to Azure).
Hosted inside the shared **Infinevo platform** subscription (`InvoiceLLM` → target rename `Infinevo-Platform`) under resource group `rg-sn-prod` in `centralindia` (Static Web App in `eastasia` because Azure Static Web Apps is unavailable in Indian regions).

## Topology (separate Hybrid VNet + isolated T-28 inside `rg-sn-prod`)

- **Separate VNet (`vnet-sn-prod`, `10.40.0.0/16`):**
  - `snet-sn-cae` (`10.40.0.0/23`, NSG `nsg-sn-cae` platform defaults, delegated `Microsoft.App/environments`, Service Endpoints `Microsoft.Storage` + `Microsoft.KeyVault`)
  - `snet-sn-pe` (`10.40.3.0/24`, NSG `nsg-sn-pe` allowing TCP `3306` only from `snet-sn-cae`, `NetworkSecurityGroupEnabled`) hosting `pe-mysql-sn-prod` + in-RG Private DNS Zone `privatelink.mysql.database.azure.com` (delete locks on both VNet & DNS zone)
- **Container Registry (`acrsnprod` in `rg-sn-prod`):** Basic tier, admin user disabled, pulled/pushed via `id-sn-app-<env>` (`AcrPull`) and `id-sn-github-<env>` (`AcrPush`). (`afd-infinevo-shared` in `T-51` is the only shared resource.)
- **Container Apps (`cae-sn-<env>` / `ca-sn-api-<env>`):** VNet-injected into `snet-sn-cae`, managed infra group named `rg-sn-<env>-cae-infra`, 0.5 vCPU / 1 GiB until go-live (`SN_API_CPU` / `SN_API_MEMORY`; 1 vCPU / 2 GiB from `T-31a`), revision mode Multiple, probes HTTP on 8080, `min=1, max=2` (Consumption workload profile), port 8080, HTTPS-only (`allowInsecure: false`, Azure ingress redirects HTTP → HTTPS), Application Insights Java agent 3.x (log capture off, `url.query` stripped). Also runs the 4 nightly `@Scheduled` IST cron jobs.
- **MySQL 8.4 Flexible Server (`mysql-sn-<env>`):** `Standard_B2s` (`Burstable`, system-managed maintenance) until go-live, `Standard_D2ads_v5` (`GeneralPurpose`, Sunday 03:00 IST window) from `T-31a`, 64 GiB, HA off, IST (`+05:30`), `lower_case_table_names=1`, 35-day daily backups, geo-redundant backup in South India, `require_secure_transport=ON`, connected via `pe-mysql-sn-<env>`. Read replica `mysql-sn-<env>-replica` is deferred (`SN_DEPLOY_REPLICA=false`) until `T-26` Reports launches. After bootstrap: delete the `AllowAzureServices` rule by command (a redeploy does not remove it), set `SN_MYSQL_PUBLIC_ACCESS=false` (`publicNetworkAccess=Disabled`), which also attaches `lock-mysql-sn-<env>`.
- **Key Vault (`kv-sn-prodd`, `SN_KEYVAULT_NAME`; `kv-sn-prod` is globally taken):** RBAC mode, purge protection, 90-day soft delete, `AuditEvent` diagnostic logs sent to `log-sn-<env>`; ACL `Deny` locked to `snet-sn-cae` Service Endpoint (with optional `SN_KV_PE=true` fallback if Container Apps `secretRef` hits 403). Holds `mysql-admin-password`, `db-migrate-password`, `db-app-password`, `db-report-password`, `app-jwt-secret`, `file-store-signing-key`.
- **Storage (`stsndocs<env>`):** `Standard_GRS`, private `loan-docs` container, shared keys & public blobs disabled, ACL `Deny` locked to `snet-sn-cae` free `Microsoft.Storage` Service Endpoint (used from `T-29`).
- **Monitoring & Alerts:** `log-sn-<env>` (90 days), `appi-sn-<env>`, `ag-sn-<env>`, metric/availability alerts (`wt-sn-api-<env>` / `wt-sn-web-<env>` also check TLS cert validity & 7-day expiry at zero extra cost once custom domains are set), `budget-sn-<env>`, and in-RG `Microsoft.Insights/activityLogAlerts` (`alert-sn-db-firewall-open` scoped to `rg-sn-<env>`, **no shared workspace**).
- **Static Web App (`swa-sn-web-<env>`):** Standard plan (`eastasia`), serves compiled frontend assets only. (`T-51` attaches shared Front Door `afd-infinevo-shared` in front of SWA and Container App without recreating `cae-sn-prod`.)

## Parameters (`main.bicepparam`)

Every deployment value is read from environment variables on the admin's machine via `readEnvironmentVariable()` — never commit real IDs, emails, domains, or secrets.

| Env var | Bicep param | Default / notes |
|---|---|---|
| `SN_ENV` | `env` | `prod` |
| `SN_LOCATION` | `location` | `centralindia` |
| `SN_SWA_LOCATION` | `swaLocation` | `eastasia` |
| `SN_WEB_HOST` | `webHost` | e.g. `app.<domain>` (empty before DNS step) |
| `SN_API_HOST` | `apiHost` | e.g. `api.<domain>` (empty before DNS step) |
| `SN_MONTHLY_BUDGET` | `monthlyBudget` | **Required** monthly budget limit (no default; export before every `what-if` / `create`) |
| `SN_ALERT_EMAILS` | `alertEmails` | Comma-separated notification addresses |
| `SN_ADMIN_GROUP_OBJECT_ID` | `adminGroupObjectId` | Entra ID object id of the HCM Suite admins group |
| `SN_API_IMAGE` | `apiImage` | `mcr.microsoft.com/k8se/quickstart:latest` during bootstrap, then `acrsnprod.azurecr.io/sn-api:<sha>` |
| `SN_BOOTSTRAP` | `bootstrap` | `true` for bootstrap deploy, `false` once real API image is pushed |
| `SN_DEPLOY_ONLY` | `deployOnly` | `keyvault` (step 2) or `all` (step 4+) |
| `SN_MYSQL_HA` | `mysqlHa` | `false` |
| `SN_DEPLOY_REPLICA` | `deployReplica` | `false` (keep `false` until `T-26` Reports launches) |
| `SN_MYSQL_SKU` | `mysqlPrimarySku` | `Standard_B2s` until go-live, `Standard_D2ads_v5` from `T-31a` |
| `SN_MYSQL_TIER` | `mysqlPrimaryTier` | `Burstable` until go-live, `GeneralPurpose` with `D2ads_v5` |
| `SN_MYSQL_PUBLIC_ACCESS` | `mysqlPublicAccess` | `true` during step 4–8 bootstrap only, then set to `false` |
| `SN_KV_PE` | `deployKvPrivateEndpoint` | `false` (`true` only if `secretRef` spike fails under Service Endpoint) |
| `SN_KEYVAULT_NAME` | `keyVaultName` | `kv-sn-prodd` |
| `SN_API_CPU` / `SN_API_MEMORY` | `apiCpu` / `apiMemory` | `0.5` / `1Gi` until go-live, `1.0` / `2Gi` from `T-31a` |

## First build of production (run by HCM admin)

> Note: Coordinate in team chat before opening the MySQL firewall if two admins are working at the same time — `db-firewall.sh close` deletes all `admin-*` rules and disables public access.

1. Create the resource group once:
   ```bash
   az group create -n rg-sn-prod -l centralindia --tags app=shreenidhi-microfin env=prod owner=shreenidhi ticket=T-28
   ```
2. Deploy Key Vault first (`SN_DEPLOY_ONLY=keyvault`):
   ```bash
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
3. Seed the six random secrets into `kv-sn-prodd` (idempotent, never overwrites, prints nothing):
   ```bash
   ./infra/azure/scripts/seed-secrets.sh
   ```
4. Deploy core infrastructure (`SN_DEPLOY_ONLY=all`, `SN_BOOTSTRAP=true`, `SN_DEPLOY_REPLICA=false`, `SN_MYSQL_PUBLIC_ACCESS=true`, placeholder `SN_API_IMAGE`; MySQL defaults to `Standard_B2s` / `Burstable`):
   ```bash
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   *(Verify Key Vault `secretRef` resolves cleanly via the `snet-sn-cae` Service Endpoint; set `SN_KV_PE=true` only if startup hits 403. Runtime identity `id-sn-app-prod` must never hold Entra `Directory Readers`. Everything stays inside `rg-sn-prod` — zero cross-RG roles required.)*
5. Create the schemas and three TLS-only DB users (`sn_migrate`, `sn_app`, `sn_report`):
   Open Terminal 1 and keep it running until Terminal 2 finishes (pressing Enter or `Ctrl+C` deletes the rule and disables public access):
   ```bash
   # Terminal 1 (stays open until Enter or Ctrl+C):
   ./infra/azure/scripts/db-firewall.sh open primary

   # Terminal 2:
   ./infra/azure/scripts/create-db-users.sh
   # Then press Enter or Ctrl+C in Terminal 1; confirm closed:
   ./infra/azure/scripts/db-firewall.sh status
   ```
6. Build the first backend image to `acrsnprod` and switch Container Apps off bootstrap mode (`SN_BOOTSTRAP=false`, `SN_API_IMAGE=acrsnprod.azurecr.io/sn-api:<sha>`):
   ```bash
   ./infra/azure/scripts/first-image.sh
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   Flyway runs as `sn_migrate` on startup over `pe-mysql-sn-prod` and readiness probes report `UP`.
7. Check `ContainerAppConsoleLogs` for `AppGrantsFlywayCallback`'s "Applied allowlisted table grants" line (the A2 grants are applied by the app's Flyway run; no manual grant file). Then delete the bootstrap rule (`az mysql flexible-server firewall-rule delete -g rg-sn-prod -n mysql-sn-prod --rule-name AllowAzureServices --yes`; a portal-made rule is named `AllowAllAzureServicesAndResourcesWithinAzureIps_*`) and re-deploy with **`SN_MYSQL_PUBLIC_ACCESS=false`**: `publicNetworkAccess` becomes `Disabled` and `lock-mysql-sn-prod` is attached. From then on `db-firewall.sh` lifts and restores that lock around its rule deletes, which needs Owner or User Access Administrator.
8. When the domain is decided: DNS TXT validation and CNAME records for `<apiHost>` and `<webHost>`, then deploy again with `SN_API_HOST` / `SN_WEB_HOST`. Until then the default `*.azurecontainerapps.io` / `*.azurestaticapps.net` hosts are used for CORS (`https://<web>,https://localhost`) and the availability tests.
9. Build and publish the frontend once (`T-30` automates subsequent releases):
   ```bash
   cd frontend
   VITE_API_BASE_URL="https://${SN_API_HOST}/api" SWA_CONFIG=1 SWA_API_ORIGIN="https://${SN_API_HOST}" npm run build:swa
   SWA_TOKEN=$(az staticwebapp secrets list -g rg-sn-prod -n swa-sn-web-prod --query properties.apiKey -o tsv)
   swa deploy dist --deployment-token "$SWA_TOKEN" --env production
   unset SWA_TOKEN
   ```
10. Run manual production verification (`M1`–`M9` in `docs/features/T-28-azure-production/spec.md`) and the first restore test (`docs/runbooks/restore-test.md`), then record results below.

## Release pipeline set-up (T-30, one time; HCM admin + repo admin)

1. **Android signing key**: `ANDROID_KEY_ALIAS=<alias> ./scripts/seed-android-keystore.sh` — generates an RSA-4096
   PKCS12 key (30 years) and stores `android-keystore`, `android-keystore-password`, `android-key-password` in
   `kv-sn-prodd`; it refuses to overwrite. Put the printed certificate SHA-256 in repository variable
   `ANDROID_CERT_SHA256`. **Losing this key means every agent uninstalls and reinstalls the app** (Key Vault soft
   delete and purge protection keep it).
2. **Infra deploy with the live version pinned** so the deploy never changes what is running:
   `eval "$(./scripts/live-image.sh)"`, then what-if/deploy with `SN_API_IMAGE="$SN_API_IMAGE"`,
   `SN_APP_MIN_VERSION_CODE="$SN_APP_MIN_VERSION_CODE"` and, once step 1 ran, `SN_ANDROID_SECRETS_SEEDED=true`
   (adds the per-secret Key Vault roles for `id-sn-github-prod`; rules 26–28: `caj-flyway-prod`, rule-27 env, roles).
3. **Repo settings** (identifiers only, no GitHub secrets): environment `production` with required reviewer = the
   owner and deployment branches `main`; repository variables `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`,
   `AZURE_SUBSCRIPTION_ID`, `API_HOST`, `WEB_HOST`, `ANDROID_KEY_ALIAS`, `ANDROID_CERT_SHA256`.
4. First release by `workflow_dispatch` of `deploy.yml`. Never start `caj-flyway-prod` by hand: the pipeline pins its
   image and reads its log verdict (`docs/runbooks/release.md`).

## Changing infrastructure later

- Always run `az deployment group what-if` first, inspect every resource change (stop immediately if anything outside `rg-sn-prod` appears), and then run `az deployment group create`.
- Export the live version first (step 2 above), so the image, `APP_MIN_VERSION_CODE` and traffic stay untouched.
- Ignorable `what-if` noise: `Microsoft.Web/staticSites` may report unchanged defaults (`stagingEnvironmentPolicy` / `allowConfigFileUpdates`) as `Modify` across re-deployments.
- Temporary `admin-*` MySQL/Key Vault firewall rules are outside the templates; close/status scripts clean them up.

## Adding Front Door later (`T-51`)

- Because `cae-sn-prod` already runs inside `vnet-sn-prod` (`snet-sn-cae`), adding shared Front Door (`afd-infinevo-shared`) in `T-51` updates origins in place **with zero Container App recreation**. The Front Door parameters and origin lock-down are added by `T-51`, not here.

## Cost estimate (indicative, list prices before tax)

| Item | Approx USD / month |
|---|---|
| Container App (`0.5 vCPU`, `1 GiB` now, always on; `1 vCPU`/`2 GiB` from go-live ≈ 74) + VNet LB IP | 40 |
| MySQL `Standard_B2s` primary only until go-live (`64 GiB`; `deployReplica=false`; `D2ads_v5` from `T-31a` ≈ 150) | 50 |
| Geo-redundant backup storage | 10–20 |
| `pe-mysql-sn-prod` + `privatelink.mysql` DNS zone (`Storage`/`KV` on free Service Endpoints) | 8 |
| Static Web App Standard | 9 |
| Log Analytics + Application Insights (~5 GB/month) + Alerts | 17 |
| Key Vault, Storage GRS, Container Registry (`acrsnprod` Basic) | 10 |
| **Total (Production Optimized)** | **~300–320** |

## Production verification run log (dates and pass/fail only)

| Date | Check / Action | Result | Notes |
|---|---|---|---|
| — | Initial provisioning (`M1`–`M9`) | Pending | Run after `T-28` merge by HCM admin |
