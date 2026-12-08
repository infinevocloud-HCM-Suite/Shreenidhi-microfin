#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SQL_FILE="${SCRIPT_DIR}/../sql/db-users.sql"

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prod}"
MYSQL_HOST="${SN_MYSQL_HOST:-mysql-sn-prod.mysql.database.azure.com}"
MYSQL_ADMIN_USER="${SN_MYSQL_ADMIN_USER:-snadmin}"

TMP_CNF="$(mktemp)"
cleanup() {
  rm -f "$TMP_CNF"
}
trap cleanup EXIT INT

chmod 600 "$TMP_CNF"

admin_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name mysql-admin-password --query value -o tsv)
migrate_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-migrate-password --query value -o tsv)
app_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-app-password --query value -o tsv)
report_pw=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name db-report-password --query value -o tsv)

cat >"$TMP_CNF" <<EOF
[client]
host=${MYSQL_HOST}
user=${MYSQL_ADMIN_USER}
password=${admin_pw}
ssl-mode=REQUIRED
EOF
unset admin_pw

{
  printf "SET @migrate_pw = '%s';\n" "$migrate_pw"
  printf "SET @app_pw = '%s';\n" "$app_pw"
  printf "SET @report_pw = '%s';\n" "$report_pw"
  cat "$SQL_FILE"
} | mysql --defaults-extra-file="$TMP_CNF"

unset migrate_pw app_pw report_pw
printf 'Database schemas and users ensured on %s.\n' "$MYSQL_HOST"
