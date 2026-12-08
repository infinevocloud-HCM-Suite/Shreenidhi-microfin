# Azure production (`rg-sn-prod`)

Production infrastructure for **Shreenidhi Microfinance** (new platform only; legacy does not move to Azure).
Hosted inside the shared **HCM Suite (`InvoiceLLM`)** subscription under resource group `rg-sn-prod` in `centralindia`
(Static Web App in `eastasia` because Azure Static Web Apps is unavailable in Indian regions).

## Topology (simple setup)

- **No Front Door, no VNet, no private endpoints, no jump box** in this release.
- **Static Web App (`swa-sn-web-<env>`):** serves compiled frontend assets only; API requests go directly from the browser to `<apiHost>` using `CORS_ALLOWED_ORIGINS`.
- **Container Apps (`cae-sn-<env>` / `ca-sn-api-<env>`):** 1 vCPU, 2 GiB, 1–2 replicas (Consumption profile), port 8080, HTTPS-only, Application Insights Java agent 3.x (log capture off, `url.query` stripped).
- **Container Registry (`acrsn<env>`):** Basic SKU, admin user disabled; pulled via `id-sn-app-<env>` (`AcrPull`).
- **MySQL 8.4 Flexible Server (`mysql-sn-<env>` + `mysql-sn-<env>-replica`):** `Standard_D2ads_v5`, 64 GiB, HA off, IST (`+05:30`), `lower_case_table_names=1`, 35-day daily backups, geo-redundant backup in South India, `require_secure_transport=ON`, `AllowAzureServices` rule only at rest.
- **Key Vault (`kv-sn-<env>`):** RBAC mode, purge protection, 90-day soft delete; holds `mysql-admin-password`, `db-migrate-password`, `db-app-password`, `db-report-password`, `app-jwt-secret`, `file-store-signing-key`.
- **Storage (`stsndocs<env>`):** `Standard_GRS`, private `loan-docs` container, shared keys & public blobs disabled (used from `T-29`).

## Parameters (`main.bicepparam`)

Every deployment value is read from environment variables on the HCM admin's machine via `readEnvironmentVariable()` — never commit real IDs, emails, domains, or secrets.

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

## First build of production (run by HCM admin)

> Note: Coordinate in team chat before opening the MySQL firewall if two admins are working at the same time — `db-firewall.sh close` deletes all `admin-*` rules.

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
4. Pre-create `id-sn-app-prod` and grant Entra **Directory Readers** in the tenant (one-off prerequisite — requires an Entra **Privileged Role Administrator** or **Global Administrator**; Bicep cannot assign tenant directory roles from resource-group scope, and without this role MySQL `ActiveDirectory` admin fails in Step 5):
   ```bash
   az identity create -g rg-sn-prod -n id-sn-app-prod -l centralindia \
     --tags app=shreenidhi-microfin env=prod owner=shreenidhi ticket=T-28
   APP_MI_SP_ID=$(az identity show -g rg-sn-prod -n id-sn-app-prod --query principalId -o tsv)
   DIR_READERS_ROLE_ID=$(az rest --method GET \
     --url "https://graph.microsoft.com/v1.0/roleManagement/directory/roleDefinitions?\$filter=displayName eq 'Directory Readers'&\$select=id" \
     --query "value[0].id" -o tsv)
   az rest --method POST \
     --url "https://graph.microsoft.com/v1.0/roleManagement/directory/roleAssignments" \
     --body "{\"principalId\":\"${APP_MI_SP_ID}\",\"roleDefinitionId\":\"${DIR_READERS_ROLE_ID}\",\"directoryScopeId\":\"/\"}"
   ```
   *(Or in Azure Portal: **Microsoft Entra ID → Roles and administrators → Directory Readers → Add assignments → `id-sn-app-prod`**.)*
5. Deploy the remaining resources (`SN_DEPLOY_ONLY=all`, `SN_BOOTSTRAP=true`, placeholder `SN_API_IMAGE`):
   ```bash
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   Then run this one-off subscription-scope command once so Activity Log administrative events stream into `log-sn-prod` for `alert-sn-db-firewall-open` (Bicep stays resource-group scoped and cannot create subscription diagnostic settings):
   ```bash
   az monitor diagnostic-settings subscription create \
     --name diag-activity-to-sn-prod \
     --workspace "$(az monitor log-analytics workspace show -g rg-sn-prod -n log-sn-prod --query id -o tsv)" \
     --logs '[{"category":"Administrative","enabled":true}]'
   ```
6. Create the schemas and three TLS-only DB users (`sn_migrate`, `sn_app`, `sn_report`):
   Open Terminal 1 and keep it running until Terminal 2 finishes (closing Terminal 1 / pressing Enter or `Ctrl+C` automatically deletes the rule):
   ```bash
   # Terminal 1 (stays open until Enter or Ctrl+C):
   ./infra/azure/scripts/db-firewall.sh open primary

   # Terminal 2:
   ./infra/azure/scripts/create-db-users.sh
   # Then press Enter or Ctrl+C in Terminal 1; confirm closed:
   ./infra/azure/scripts/db-firewall.sh status
   ```
7. Build the first backend image and switch Container Apps off bootstrap mode (`SN_BOOTSTRAP=false`, `SN_API_IMAGE=acrsnprod.azurecr.io/sn-api:<sha>`):
   ```bash
   ./infra/azure/scripts/first-image.sh
   az deployment group what-if -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   az deployment group create -g rg-sn-prod -f infra/azure/main.bicep -p infra/azure/main.bicepparam
   ```
   Flyway runs as `sn_migrate` on startup and readiness probes report `UP`.
8. Once `T-07` merges, open primary briefly in Terminal 1 and run `T-07`'s immutability grant SQL file (`A2`) from Terminal 2, then press Enter or `Ctrl+C` in Terminal 1:
   ```bash
   # Terminal 1:
   ./infra/azure/scripts/db-firewall.sh open primary
   # Terminal 2: run T-07 A2 grant SQL against mysql-sn-prod as snadmin, then close Terminal 1
   ./infra/azure/scripts/db-firewall.sh status
   ```
9. Configure DNS TXT validation and CNAME records for `<apiHost>` → Container App FQDN and `<webHost>` → Static Web App default hostname, then re-deploy with `SN_WEB_HOST` and `SN_API_HOST` set so managed certificates and `CORS_ALLOWED_ORIGINS` apply.
10. Build and publish the frontend once (`T-30` automates subsequent releases):
   ```bash
   cd frontend
   VITE_API_BASE_URL="https://${SN_API_HOST}/api" SWA_CONFIG=1 SWA_API_ORIGIN="https://${SN_API_HOST}" npm run build:swa
   SWA_TOKEN=$(az staticwebapp secrets list -g rg-sn-prod -n swa-sn-web-prod --query properties.apiKey -o tsv)
   swa deploy dist --deployment-token "$SWA_TOKEN" --env production
   unset SWA_TOKEN
   ```
11. Run manual production verification (`M1`–`M9` in `docs/features/T-28-azure-production/spec.md`) and the first restore test (`docs/runbooks/restore-test.md`), then record the results below.

## Changing infrastructure later

- Always run `az deployment group what-if` first, inspect every resource change (stop immediately if anything outside `rg-sn-prod` appears), and then run `az deployment group create`.
- Ignorable `what-if` noise: `Microsoft.Web/staticSites` may report unchanged defaults (`stagingEnvironmentPolicy` / `allowConfigFileUpdates`) as `Modify` across re-deployments.
- Temporary `admin-*` MySQL firewall rules are outside the templates; `what-if` ignores them and `db-firewall.sh close` cleans them up.

## Adding the network later (future migration to shared HCM VNet + Front Door)

- **MySQL (`mysql-sn-prod`, replica):** can attach Private Endpoints without rebuilding; remove `AllowAzureServices` once private.
- **Key Vault & Storage:** can add Private Endpoints and set `publicNetworkAccess: Disabled` in place.
- **Container Apps:** an existing Container Apps Environment cannot join a VNet after creation — stand up a new VNet-integrated environment in HCM's VNet subnet and redeploy the stateless app in minutes.
- **Front Door:** route `<webHost>` and `/api` via shared Front Door with WAF; once same-origin, CORS can be removed.

## Cost estimate (indicative, list prices before tax)

| Item | Approx USD / month |
|---|---|
| Container App (`1 vCPU`, `2 GiB`, always on) | 70 |
| MySQL GP `Standard_D2ads_v5` primary + replica (`2 × 64 GiB`) | 300 |
| Geo-redundant backup storage | 10–20 |
| Static Web App Standard | 9 |
| Log Analytics + Application Insights (~5 GB/month) | 15 |
| Key Vault, ACR Basic, Storage | 10 |
| **Total** | **~415–425** |

## Production verification run log (dates and pass/fail only)

| Date | Check / Action | Result | Notes |
|---|---|---|---|
| — | Initial provisioning (`M1`–`M9`) | Pending | Run after `T-28` merge by HCM admin |
