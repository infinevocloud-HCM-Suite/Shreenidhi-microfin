#!/usr/bin/env bash
set -euo pipefail

WORKLOAD_RG="${SN_RESOURCE_GROUP:-rg-sn-prod}"
SHARED_RG="${SN_SHARED_RG:-rg-infinevo-shared}"
ENV_NAME="${SN_ENV:-prod}"
ACR_NAME="${SN_ACR_NAME:-crinfinevo}"
LAW_NAME="${SN_SHARED_LAW_NAME:-law-infinevo-shared}"
ALERT_NAME="alert-sn-db-firewall-open"

APP_MI_PRINCIPAL_ID=$(az identity show -g "$WORKLOAD_RG" -n "id-sn-app-${ENV_NAME}" --query principalId -o tsv)
GITHUB_MI_PRINCIPAL_ID=$(az identity show -g "$WORKLOAD_RG" -n "id-sn-github-${ENV_NAME}" --query principalId -o tsv)
ACR_ID=$(az acr show -g "$SHARED_RG" -n "$ACR_NAME" --query id -o tsv)
LAW_ID=$(az monitor log-analytics workspace show -g "$SHARED_RG" -n "$LAW_NAME" --query id -o tsv)
ADMIN_GROUP_ID="${SN_ADMIN_GROUP_OBJECT_ID:-}"

READ_CONDITION=$(cat <<'EOF' | tr -d '\n'
((!(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/content/read'}) AND !(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/metadata/read'})) OR (@Request[Microsoft.ContainerRegistry/registries/repositories:name] StringStartsWithIgnoreCase 'shreenidhi/'))
EOF
)

WRITE_CONDITION=$(cat <<'EOF' | tr -d '\n'
((!(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/content/read'}) AND !(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/metadata/read'}) AND !(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/content/write'}) AND !(ActionMatches{'Microsoft.ContainerRegistry/registries/repositories/metadata/write'})) OR (@Request[Microsoft.ContainerRegistry/registries/repositories:name] StringStartsWithIgnoreCase 'shreenidhi/'))
EOF
)

ensure_role() {
  local scope="$1"
  local principal="$2"
  local principal_type="$3"
  local role="$4"
  local condition="${5:-}"

  local existing
  existing=$(az role assignment list --scope "$scope" --assignee "$principal" \
    --query "[?roleDefinitionName=='${role}'].id" -o tsv 2>/dev/null || true)
  if [[ -n "$existing" ]]; then
    return 0
  fi

  if [[ -n "$condition" ]]; then
    az role assignment create \
      --scope "$scope" \
      --assignee-object-id "$principal" \
      --assignee-principal-type "$principal_type" \
      --role "$role" \
      --condition "$condition" \
      --condition-version "2.0" \
      --output none
  else
    az role assignment create \
      --scope "$scope" \
      --assignee-object-id "$principal" \
      --assignee-principal-type "$principal_type" \
      --role "$role" \
      --output none
  fi
}

ensure_role "$ACR_ID" "$APP_MI_PRINCIPAL_ID" "ServicePrincipal" "Container Registry Repository Reader" "$READ_CONDITION"
ensure_role "$ACR_ID" "$GITHUB_MI_PRINCIPAL_ID" "ServicePrincipal" "Container Registry Repository Writer" "$WRITE_CONDITION"
ensure_role "$ACR_ID" "$GITHUB_MI_PRINCIPAL_ID" "ServicePrincipal" "Infinevo ACR Build Queue"

# Required in T-30 for az acr repository update --write-enabled false (immutable release tag lock).
ensure_role "$ACR_ID" "$GITHUB_MI_PRINCIPAL_ID" "ServicePrincipal" "Contributor"

if [[ -n "$ADMIN_GROUP_ID" ]]; then
  ensure_role "$LAW_ID" "$ADMIN_GROUP_ID" "Group" "Log Analytics Reader"
fi

if az resource show -g "$WORKLOAD_RG" -n "$ALERT_NAME" --resource-type "Microsoft.Insights/scheduledQueryRules" >/dev/null 2>&1; then
  ALERT_PRINCIPAL_ID=$(az resource show -g "$WORKLOAD_RG" -n "$ALERT_NAME" \
    --resource-type "Microsoft.Insights/scheduledQueryRules" --query identity.principalId -o tsv 2>/dev/null || true)
  if [[ -n "$ALERT_PRINCIPAL_ID" ]]; then
    ensure_role "$LAW_ID" "$ALERT_PRINCIPAL_ID" "ServicePrincipal" "Log Analytics Reader"
  fi
fi

printf 'Shared platform role assignments ensured on %s and %s.\n' "$ACR_NAME" "$LAW_NAME"
