# Azure production (`rg-sn-prod`)

Production infrastructure for **Shreenidhi Microfinance** (new platform only; legacy does not move to Azure).
Hosted inside the shared **Infinevo platform** subscription (`InvoiceLLM` → target rename `Infinevo-Platform`) under resource group `rg-sn-prod` in `centralindia` (Static Web App in `eastasia` because Azure Static Web Apps is unavailable in Indian regions).

## Topology (separate Hybrid VNet + shared ACR)

- **Separate VNet (`vnet-sn-prod`, `10.40.0.0/16`):**
  - `snet-sn-cae` (`10.40.0.0/23`, delegated `Microsoft.App/environments`, Service Endpoints `Microsoft.Storage` + `Microsoft.KeyVault`)
  - `snet-sn-pe` (`10.40.3.0/24`) hosting `pe-mysql-sn-prod` + in-RG Private DNS Zone `privatelink.mysql.database.azure.com`
- **Shared Container Registry (`crinfinevo` in `rg-infinevo-shared`):** Standard tier (`rbac-abac`), pulled from `shreenidhi/sn-api:<tag>` using `id-sn-app-<env>` (*Container Registry Repository Reader* scoped to `shreenidhi/*`).
- **Container Apps (`cae-sn-<env>` / `ca-sn-api-<env>`):** VNet-injected into `snet-sn-cae`, 1 vCPU, 2 GiB, `min=1, max=2` (Consumption workload profile), port 8080, HTTPS-only (`allowInsecure: false`, Azure ingress redirects HTTP → HTTPS), Application Insights Java agent 3.x (log capture off, `url.query` stripped). Also runs the 4 nightly `@Scheduled` IST cron jobs.
- **MySQL 8.4 Flexible Server (`mysql-sn-<env>`):** Production default `Standard_D2ads_v5` (`GeneralPurpose`, overridable to `Standard_B2s`/`Burstable` pre-go-live), 64 GiB, HA off, IST (`+05:30`), `lower_case_table_names=1`, 35-day daily backups, geo-redundant backup in South India, `require_secure_transport=ON`, connected via `pe-mysql-sn-<env>`. Read replica `mysql-sn-<env>-replica` is deferred (`SN_DEPLOY_REPLICA=false`) until `T-26` Reports launches. After schema/grant bootstrap, set `SN_MYSQL_PUBLIC_ACCESS=false` (`AllowAzureServices` removed, `publicNetworkAccess=Disabled`).
- **Key Vault (`kv-sn-<env>`):** RBAC mode, purge protection, 90-day soft delete; ACL `Deny` locked to `snet-sn-cae` Service Endpoint (with optional `SN_KV_PE=true` fallback if Container Apps `secretRef` hits 403). Holds `mysql-admin-password`, `db-migrate-password`, `db-app-password`, `db-report-password`, `app-jwt-secret`, `file-store-signing-key`.
- **Storage (`stsndocs<env>`):** `Standard_GRS`, private `loan-docs` container, shared keys & public blobs disabled, ACL `Deny` locked to `snet-sn-cae` free `Microsoft.Storage` Service Endpoint (used from `T-29`).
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
| `SN_ACR_LOGIN_SERVER` | `acrLoginServer` | Optional override; defaults to shared `crinfinevo` |
| `SN_API_IMAGE` | `apiImage` | `mcr.microsoft.com/k8se/quickstart:latest` during bootstrap, then `crinfinevo.azurecr.io/shreenidhi/sn-api:<sha>` |
| `SN_BOOTSTRAP` | `bootstrap` | `true` for bootstrap deploy, `false` once real API image is pushed |
| `SN_DEPLOY_ONLY` | `deployOnly` | `keyvault` (step 2) or `all` (step 4+) |
| `SN_MYSQL_HA` | `mysqlHa` | `false` |
| `SN_DEPLOY_REPLICA` | `deployReplica` | `false` (keep `false` until `T-26` Reports launches) |
| `SN_MYSQL_SKU` | `mysqlPrimarySku` | `Standard_D2ads_v5` (`Standard_B2s` optional pre-go-live) |
| `SN_MYSQL_TIER` | `mysqlPrimaryTier` | `GeneralPurpose` (`Burstable` when using `Standard_B2s`) |
| `SN_MYSQL_PUBLIC_ACCESS` | `mysqlPublicAccess` | `true` during step 4–8 bootstrap only, then set to `false` |
| `SN_MYSQL_ENTRA_ADMIN` | `enableEntraAdmin` | `false` (`true` only after `Directory Readers` is granted to `id-sn-mysql-dir-prod`, never `id-sn-app-prod`) |
| `SN_KV_PE` | `deployKvPrivateEndpoint` | `false` (`true` only if `secretRef` spike fails under Service Endpoint) |
| `SN_JOIN_FRONTDOOR` | `joinFrontDoor` | `false` in T-28 (`true` in T-51 Front Door cutover) |
| `FRONT_DOOR_ID` | `frontDoorId` | `''` until T-51 |
| `AFD_BACKEND_PREFIXES` | `frontDoorBackendPrefixes` | `[]` until T-51 |
| `SN_SHARED_LAW_ID` | `sharedLogAnalyticsId` | Resource id of `law-infinevo-shared` in `rg-infinevo-shared` (`P-8`) |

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
3. Seed the six random secrets into `kv-sn-prod` (idempotent, prints nothing):
   ```bash
   ./infra/azure/scripts/seed-secrets.sh
   ```
   3a. Verify the Subscription Activity Log diagnostic setting routes `Administrative` events to `law-infinevo-shared` (`P-8`), once at subscription scope:
   ```bash
   az monitor diagnostic-settings subscription create \
     --name diag-activity-to-shared \
     --workspace "$(az monitor log-analytics workspace show -g rg-infinevo-shared -n law-infinevo-shared --query id -o tsv)" \
     --logs '[{"category":"Administrative","enabled":true}]'
   ```
4. Deploy core infrastructure (`SN_DEPLOY_ONLY=all`, `SN_BOOTSTRAP=true`, `SN_DEPLOY_REPLICA=false`, `SN_MYSQL_PUBLIC_ACCESS=true`, placeholder `SN_API_IMAGE`, and `SN_SHARED_LAW_ID` set to `law-infinevo-shared` resource id; optionally set `SN_MYSQL_SKU=Standard_B2s SN_MYSQL_TIER=Burstable` pre-go-live):
   ```bash
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   *(Verify Key Vault `secretRef` resolves cleanly via the `snet-sn-cae` Service Endpoint; set `SN_KV_PE=true` only if startup hits 403. Runtime identity `id-sn-app-prod` must never hold Entra `Directory Readers`.)*

   4a. Grant shared cross-RG ABAC roles on `crinfinevo` (`shreenidhi/*`) and `Log Analytics Reader` on `law-infinevo-shared` (requires *User Access Administrator* on subscription):
   ```bash
   ./infra/azure/scripts/shared-roles.sh
   ```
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
6. Build the first backend image to shared `crinfinevo` and switch Container Apps off bootstrap mode (`SN_BOOTSTRAP=false`, `SN_API_IMAGE=crinfinevo.azurecr.io/shreenidhi/sn-api:<sha>`):
   ```bash
   ./infra/azure/scripts/first-image.sh
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   Flyway runs as `sn_migrate` on startup over `pe-mysql-sn-prod` and readiness probes report `UP`.
7. Once schemas exist, open primary briefly in Terminal 1 and run `T-07`'s immutability grant SQL file (`A2`) from Terminal 2, then close Terminal 1. Afterwards re-deploy with **`SN_MYSQL_PUBLIC_ACCESS=false`** so `AllowAzureServices` is removed and `publicNetworkAccess` stays `Disabled`.
8. Configure DNS TXT validation and CNAME records (or proceed straight to `T-51` Front Door) for `<apiHost>` and `<webHost>`, then set `CORS_ALLOWED_ORIGINS` (deploy again).
9. Build and publish the frontend once (`T-30` automates subsequent releases):
   ```bash
   cd frontend
   VITE_API_BASE_URL="https://${SN_API_HOST}/api" SWA_CONFIG=1 SWA_API_ORIGIN="https://${SN_API_HOST}" npm run build:swa
   SWA_TOKEN=$(az staticwebapp secrets list -g rg-sn-prod -n swa-sn-web-prod --query properties.apiKey -o tsv)
   swa deploy dist --deployment-token "$SWA_TOKEN" --env production
   unset SWA_TOKEN
   ```
10. Run manual production verification (`M1`–`M9` in `docs/features/T-28-azure-production/spec.md`) and the first restore test (`docs/runbooks/restore-test.md`), then record results below.

## Changing infrastructure later

- Always run `az deployment group what-if` first, inspect every resource change (stop immediately if anything outside `rg-sn-prod` appears), and then run `az deployment group create`.
- Ignorable `what-if` noise: `Microsoft.Web/staticSites` may report unchanged defaults (`stagingEnvironmentPolicy` / `allowConfigFileUpdates`) as `Modify` across re-deployments.
- Temporary `admin-*` MySQL/Key Vault firewall rules are outside the templates; close/status scripts clean them up.

## Adding Front Door later (`T-51`)

- Because `cae-sn-prod` already runs inside `vnet-sn-prod` (`snet-sn-cae`), adding shared Front Door (`afd-infinevo-shared`) in `T-51` updates origins and `SN_JOIN_FRONTDOOR=true` in place **with zero Container App recreation**.

## Cost estimate (indicative, list prices before tax)

| Item | Approx USD / month |
|---|---|
| Container App (`1 vCPU`, `2 GiB`, always on) + VNet LB IP | 74 |
| MySQL GP `Standard_D2ads_v5` primary only (`64 GiB`; `deployReplica=false`; `B2s` pre-go-live ≈ 35–45) | 150 |
| Geo-redundant backup storage | 10–20 |
| `pe-mysql-sn-prod` + `privatelink.mysql` DNS zone (`Storage`/`KV` on free Service Endpoints) | 8 |
| Static Web App Standard | 9 |
| Log Analytics + Application Insights (~5 GB/month) + Alerts | 17 |
| Key Vault, Storage GRS (`crinfinevo` shared in `rg-infinevo-shared`) | 5 |
| **Total (Production Optimized)** | **~295–315** |

## Production verification run log (dates and pass/fail only)

| Date | Check / Action | Result | Notes |
|---|---|---|---|
| — | Initial provisioning (`M1`–`M9`) | Pending | Run after `T-28` merge by HCM admin |
