#!/usr/bin/env bash
set -euo pipefail

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prodd}"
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
  # Only a definite SecretNotFound means "missing". Any other failure (403 while the ACL propagates, network)
  # stops the script, so an existing production secret is never overwritten (rule 16).
  local err
  if err=$(az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name "$name" --query id -o tsv 2>&1 >/dev/null); then
    return 0
  fi
  if [[ "$err" != *SecretNotFound* ]]; then
    printf 'Cannot read secret %s (not a SecretNotFound error); nothing written. Retry in a minute.\n' "$name" >&2
    exit 1
  fi

  local value
  if [[ "$kind" == "jwt" ]]; then
    value=$(generate_jwt_secret)
  else
    value=$(generate_alnum_48)
  fi

  # The value goes through a private temp file, never on the az command line (visible in the process list).
  local tmp
  tmp=$(umask 077 && mktemp)
  printf '%s' "$value" >"$tmp"
  unset value
  if ! az keyvault secret set \
    --vault-name "$KEY_VAULT_NAME" \
    --name "$name" \
    --file "$tmp" \
    --encoding utf-8 \
    --output none; then
    rm -f "$tmp"
    exit 1
  fi
  rm -f "$tmp"
}

ensure_kv_access

seed_if_missing "mysql-admin-password" "alnum"
seed_if_missing "db-migrate-password" "alnum"
seed_if_missing "db-app-password" "alnum"
seed_if_missing "db-report-password" "alnum"
seed_if_missing "app-jwt-secret" "jwt"
seed_if_missing "file-store-signing-key" "alnum"
