#!/usr/bin/env bash
set -euo pipefail

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prod}"

generate_alnum_48() {
  local out="" chunk
  while [[ "${#out}" -lt 48 ]]; do
    # Read a finite chunk first so tr exits cleanly on EOF instead of SIGPIPE under pipefail.
    chunk=$(head -c 512 /dev/urandom | LC_ALL=C tr -dc 'A-Za-z0-9')
    out="${out}${chunk}"
  done
  out="${out:0:48}"
  if [[ "${#out}" -ne 48 ]]; then
    printf 'Failed to generate 48-character secret\n' >&2
    return 1
  fi
  printf '%s' "$out"
}

generate_jwt_secret() {
  openssl rand -base64 48 | tr -d '\n'
}

seed_if_missing() {
  local name="$1"
  local kind="$2"
  if az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name "$name" --query id -o tsv >/dev/null 2>&1; then
    return 0
  fi

  local value
  if [[ "$kind" == "jwt" ]]; then
    value=$(generate_jwt_secret)
  else
    value=$(generate_alnum_48)
  fi

  az keyvault secret set \
    --vault-name "$KEY_VAULT_NAME" \
    --name "$name" \
    --value "$value" \
    --output none
  unset value
}

seed_if_missing "mysql-admin-password" "alnum"
seed_if_missing "db-migrate-password" "alnum"
seed_if_missing "db-app-password" "alnum"
seed_if_missing "db-report-password" "alnum"
seed_if_missing "app-jwt-secret" "jwt"
seed_if_missing "file-store-signing-key" "alnum"
