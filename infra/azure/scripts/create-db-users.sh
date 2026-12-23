#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SQL_FILE="${SCRIPT_DIR}/../sql/db-users.sql"

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prodd}"
MYSQL_HOST="${SN_MYSQL_HOST:-mysql-sn-prod.mysql.database.azure.com}"
MYSQL_ADMIN_USER="${SN_MYSQL_ADMIN_USER:-snadmin}"
ADDED_KV_IP=""

cleanup_kv_rule() {
  if [[ -n "$ADDED_KV_IP" ]]; then
    local cidr="$ADDED_KV_IP"
    ADDED_KV_IP=""
    az keyvault network-rule remove \
      --name "$KEY_VAULT_NAME" \
      --ip-address "$cidr" \
      --output none >/dev/null 2>&1 || true
  fi
}

trap cleanup_kv_rule EXIT INT TERM

ensure_kv_access() {
  local default_action
  default_action=$(az keyvault show --name "$KEY_VAULT_NAME" \
    --query "properties.networkAcls.defaultAction" -o tsv 2>/dev/null || echo "Allow")
  if [[ "$default_action" != "Deny" ]]; then
    return 0
  fi
  local my_ip
  my_ip=$(curl -fsSL --max-time 15 https://api.ipify.org | tr -d '[:space:]')
  if [[ ! "$my_ip" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]]; then
    printf 'Failed to resolve a valid IPv4 address from api.ipify.org\n' >&2
    return 1
  fi
  local cidr="${my_ip}/32"
  az keyvault network-rule add \
    --name "$KEY_VAULT_NAME" \
    --ip-address "$cidr" \
    --output none
  ADDED_KV_IP="$cidr"
}

ensure_kv_access

admin_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name mysql-admin-password --query value -o tsv)
migrate_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-migrate-password --query value -o tsv)
app_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-app-password --query value -o tsv)
report_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-report-password --query value -o tsv)

cleanup_kv_rule

{
  printf "SET @migrate_pw = '%s';\n" "$migrate_pw"
  printf "SET @app_pw = '%s';\n" "$app_pw"
  printf "SET @report_pw = '%s';\n" "$report_pw"
  cat "$SQL_FILE"
} | MYSQL_PWD="$admin_pw" mysql \
  --host="$MYSQL_HOST" \
  --port=3306 \
  --user="$MYSQL_ADMIN_USER" \
  --ssl-mode=REQUIRED

unset admin_pw migrate_pw app_pw report_pw
printf 'Database schemas and users ensured on %s.\n' "$MYSQL_HOST"
