#!/usr/bin/env bash
set -euo pipefail

RESOURCE_GROUP="${SN_RESOURCE_GROUP:-rg-sn-prod}"
PRIMARY_SERVER="${SN_MYSQL_PRIMARY:-mysql-sn-prod}"
REPLICA_SERVER="${SN_MYSQL_REPLICA:-mysql-sn-prod-replica}"

RULE_CREATED=""
OPEN_DONE=0
TARGET_SERVERS=()

delete_admin_rules() {
  local server="$1"
  local rules
  rules=$(az mysql flexible-server firewall-rule list \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --query "[?starts_with(name, 'admin-')].name" \
    -o tsv 2>/dev/null || true)
  for rule in $rules; do
    az mysql flexible-server firewall-rule delete \
      --resource-group "$RESOURCE_GROUP" \
      --name "$server" \
      --rule-name "$rule" \
      --yes \
      --output none
  done
}

close_all() {
  delete_admin_rules "$PRIMARY_SERVER"
  delete_admin_rules "$REPLICA_SERVER"
}

on_exit() {
  local rc=$?
  if [[ "$rc" -ne 0 && "$OPEN_DONE" -eq 0 && -n "$RULE_CREATED" ]]; then
    for s in "${TARGET_SERVERS[@]}"; do
      az mysql flexible-server firewall-rule delete \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --rule-name "$RULE_CREATED" \
        --yes \
        --output none >/dev/null 2>&1 || true
    done
  fi
}

on_int() {
  close_all || true
  exit 130
}

trap on_exit EXIT
trap on_int INT

cmd="${1:-}"
case "$cmd" in
  open)
    target="${2:-replica}"
    case "$target" in
      primary) TARGET_SERVERS=("$PRIMARY_SERVER") ;;
      replica) TARGET_SERVERS=("$REPLICA_SERVER") ;;
      both)    TARGET_SERVERS=("$PRIMARY_SERVER" "$REPLICA_SERVER") ;;
      *)
        printf 'Usage: %s open [primary|replica|both]\n' "$0" >&2
        exit 2
        ;;
    esac

    my_ip=$(curl -fsSL --max-time 15 https://api.ipify.org | tr -d '[:space:]')
    if [[ ! "$my_ip" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]]; then
      printf 'Failed to resolve a valid IPv4 address from api.ipify.org\n' >&2
      exit 1
    fi

    rule_name="admin-$(TZ=Asia/Kolkata date +%Y%m%d%H%M)"
    RULE_CREATED="$rule_name"

    for s in "${TARGET_SERVERS[@]}"; do
      az mysql flexible-server firewall-rule create \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --rule-name "$rule_name" \
        --start-ip-address "$my_ip" \
        --end-ip-address "$my_ip" \
        --output none
    done

    OPEN_DONE=1
    printf '%s\n' "$rule_name"
    ;;
  close)
    close_all
    ;;
  status)
    found=0
    for s in "$PRIMARY_SERVER" "$REPLICA_SERVER"; do
      printf '=== %s ===\n' "$s"
      az mysql flexible-server firewall-rule list \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --query "[].{name:name,startIp:startIpAddress,endIp:endIpAddress}" \
        -o table
      admin_rules=$(az mysql flexible-server firewall-rule list \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --query "[?starts_with(name, 'admin-')].name" \
        -o tsv)
      if [[ -n "$admin_rules" ]]; then
        found=1
      fi
    done
    exit "$found"
    ;;
  *)
    printf 'Usage: %s {open [primary|replica|both]|close|status}\n' "$0" >&2
    exit 2
    ;;
esac
