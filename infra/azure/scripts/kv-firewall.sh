#!/usr/bin/env bash
set -euo pipefail

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prodd}"
ADDED_IP=""
SLEEP_PID=""

delete_all_admin_ips() {
  local ips
  ips=$(az keyvault show --name "$KEY_VAULT_NAME" \
    --query "properties.networkAcls.ipRules[].value" -o tsv 2>/dev/null || true)
  for ip in $ips; do
    az keyvault network-rule remove \
      --name "$KEY_VAULT_NAME" \
      --ip-address "$ip" \
      --output none >/dev/null 2>&1 || true
  done
}

cleanup_session_ip() {
  if [[ -n "$SLEEP_PID" ]]; then
    kill "$SLEEP_PID" 2>/dev/null || true
    SLEEP_PID=""
  fi
  if [[ -n "$ADDED_IP" ]]; then
    local ip="$ADDED_IP"
    ADDED_IP=""
    if ! az keyvault network-rule remove \
      --name "$KEY_VAULT_NAME" \
      --ip-address "$ip" \
      --output none >/dev/null 2>&1; then
      printf 'Warning: failed to remove Key Vault IP rule %s; run "%s close"\n' "$ip" "$0" >&2
    fi
  fi
}

on_exit() {
  cleanup_session_ip
}

on_int() {
  cleanup_session_ip
  exit 130
}

on_term() {
  cleanup_session_ip
  exit 143
}

trap on_exit EXIT
trap on_int INT
trap on_term TERM HUP

cmd="${1:-}"
case "$cmd" in
  open)
    my_ip=$(curl -fsSL --max-time 15 https://api.ipify.org | tr -d '[:space:]')
    if [[ ! "$my_ip" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]]; then
      printf 'Failed to resolve a valid IPv4 address from api.ipify.org\n' >&2
      exit 1
    fi

    cidr="${my_ip}/32"
    az keyvault network-rule add \
      --name "$KEY_VAULT_NAME" \
      --ip-address "$cidr" \
      --output none
    ADDED_IP="$cidr"

    printf 'admin-kv-%s\n' "$my_ip"
    printf 'Key Vault IP rule %s open on %s. Keep this terminal open; press Enter or Ctrl+C to close.\n' "$cidr" "$KEY_VAULT_NAME" >&2
    if [[ -t 0 ]]; then
      read -r _ || true
    else
      while :; do
        sleep 30 &
        SLEEP_PID=$!
        wait "$SLEEP_PID" || break
        SLEEP_PID=""
      done
    fi
    ;;
  close)
    delete_all_admin_ips
    ;;
  status)
    default_action=$(az keyvault show --name "$KEY_VAULT_NAME" \
      --query "properties.networkAcls.defaultAction" -o tsv)
    ip_rules=$(az keyvault show --name "$KEY_VAULT_NAME" \
      --query "properties.networkAcls.ipRules[].value" -o tsv)
    printf 'defaultAction=%s\n' "$default_action"
    if [[ -n "$ip_rules" ]]; then
      printf '%s\n' "$ip_rules"
      exit 1
    fi
    if [[ "$default_action" != "Deny" ]]; then
      exit 1
    fi
    ;;
  *)
    printf 'Usage: %s {open|close|status}\n' "$0" >&2
    exit 2
    ;;
esac
