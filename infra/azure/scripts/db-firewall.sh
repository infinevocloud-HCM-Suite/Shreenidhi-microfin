#!/usr/bin/env bash
set -euo pipefail

RESOURCE_GROUP="${SN_RESOURCE_GROUP:-rg-sn-prod}"
PRIMARY_SERVER="${SN_MYSQL_PRIMARY:-mysql-sn-prod}"
REPLICA_SERVER="${SN_MYSQL_REPLICA:-mysql-sn-prod-replica}"

RULE_CREATED=""
CREATED_SERVERS=()
LIFTED_LOCKS=()
FAILED=0
TARGET_SERVERS=()
SLEEP_PID=""

server_exists() {
  local server="$1"
  az mysql flexible-server show \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --query name \
    -o tsv >/dev/null 2>&1
}

wait_server_ready() {
  local server="$1"
  local state
  for _ in $(seq 1 30); do
    state=$(az mysql flexible-server show \
      --resource-group "$RESOURCE_GROUP" \
      --name "$server" \
      --query state \
      -o tsv 2>/dev/null || true)
    if [[ "$state" == "Ready" ]]; then
      return 0
    fi
    sleep 5
  done
  printf 'Timed out waiting for %s to reach Ready state\n' "$server" >&2
  return 1
}

ensure_public_access() {
  local server="$1"
  local access
  access=$(az mysql flexible-server show \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --query network.publicNetworkAccess \
    -o tsv)
  if [[ "$access" != "Enabled" ]]; then
    az mysql flexible-server update \
      --resource-group "$RESOURCE_GROUP" \
      --name "$server" \
      --public-access Enabled \
      --output none
    wait_server_ready "$server"
  fi
}

disable_public_access() {
  local server="$1"
  if ! server_exists "$server"; then
    return 0
  fi
  local access
  access=$(az mysql flexible-server show \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --query network.publicNetworkAccess \
    -o tsv 2>/dev/null || true)
  if [[ "$access" == "Enabled" ]]; then
    az mysql flexible-server update \
      --resource-group "$RESOURCE_GROUP" \
      --name "$server" \
      --public-access Disabled \
      --output none >/dev/null 2>&1 || true
  fi
}

# lock-<server> (CanNotDelete, rbac.bicep) inherits to firewallRules/*, so a rule delete is refused while it
# exists. Lift it for the delete and put it back afterwards. Needs Microsoft.Authorization/locks/* (Owner or
# User Access Administrator on rg-sn-prod); a Contributor-only admin gets a clear error and a non-zero exit.
lock_args() {
  printf '%s\n' --resource-group "$RESOURCE_GROUP" --resource-type Microsoft.DBforMySQL/flexibleServers \
    --resource "$1" --name "lock-$1"
}

lift_lock() {
  local server="$1"
  local -a args
  mapfile -t args < <(lock_args "$server")
  if az lock show "${args[@]}" --output none >/dev/null 2>&1; then
    if az lock delete "${args[@]}" --output none >/dev/null 2>&1; then
      LIFTED_LOCKS+=("$server")
    else
      printf 'Cannot lift lock-%s (needs Owner or User Access Administrator)\n' "$server" >&2
      return 1
    fi
  fi
}

restore_locks() {
  local server
  local -a args
  for server in "${LIFTED_LOCKS[@]}"; do
    mapfile -t args < <(lock_args "$server")
    if ! az lock create "${args[@]}" --lock-type CanNotDelete \
      --notes 'Prevent accidental deletion of production MySQL' --output none >/dev/null 2>&1; then
      printf 'Warning: failed to restore lock-%s; re-add it by hand\n' "$server" >&2
      FAILED=1
    fi
  done
  LIFTED_LOCKS=()
}

delete_rule() {
  local server="$1" rule="$2"
  if ! az mysql flexible-server firewall-rule delete \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --rule-name "$rule" \
    --yes \
    --output none >/dev/null 2>&1; then
    printf 'Warning: failed to delete firewall rule %s on %s\n' "$rule" "$server" >&2
    FAILED=1
  fi
}

delete_admin_rules() {
  local server="$1"
  if ! server_exists "$server"; then
    return 0
  fi
  local rules
  rules=$(az mysql flexible-server firewall-rule list \
    --resource-group "$RESOURCE_GROUP" \
    --name "$server" \
    --query "[?starts_with(name, 'admin-')].name" \
    -o tsv 2>/dev/null || true)
  if [[ -z "$rules" ]]; then
    return 0
  fi
  lift_lock "$server" || FAILED=1
  for rule in $rules; do
    delete_rule "$server" "$rule"
  done
}

# Public access is switched off even when a rule delete failed, so the server never stays reachable.
close_all() {
  delete_admin_rules "$PRIMARY_SERVER"
  disable_public_access "$PRIMARY_SERVER"
  delete_admin_rules "$REPLICA_SERVER"
  disable_public_access "$REPLICA_SERVER"
  restore_locks
  return "$FAILED"
}

cleanup_session_rule() {
  if [[ -n "$SLEEP_PID" ]]; then
    kill "$SLEEP_PID" 2>/dev/null || true
    SLEEP_PID=""
  fi
  if [[ -n "$RULE_CREATED" ]]; then
    local rule="$RULE_CREATED"
    RULE_CREATED=""
    for s in "${CREATED_SERVERS[@]}"; do
      lift_lock "$s" || FAILED=1
      delete_rule "$s" "$rule"
      disable_public_access "$s"
    done
    CREATED_SERVERS=()
    restore_locks
    if [[ "$FAILED" -ne 0 ]]; then
      printf 'Close incomplete: run "%s close" as an Owner, then "%s status"\n' "$0" "$0" >&2
    fi
  fi
}

on_exit() {
  local rc=$?
  cleanup_session_rule
  if [[ "$rc" -eq 0 && "$FAILED" -ne 0 ]]; then
    exit 1
  fi
}

on_int() {
  cleanup_session_rule
  exit 130
}

on_term() {
  cleanup_session_rule
  exit 143
}

trap on_exit EXIT
trap on_int INT
trap on_term TERM HUP

cmd="${1:-}"
case "$cmd" in
  open)
    if [[ -n "${2:-}" ]]; then
      target="$2"
    elif server_exists "$REPLICA_SERVER"; then
      target="replica"
    else
      target="primary"
    fi

    case "$target" in
      primary) TARGET_SERVERS=("$PRIMARY_SERVER") ;;
      replica)
        if ! server_exists "$REPLICA_SERVER"; then
          printf 'Replica %s does not exist (deployReplica=false); run "%s open primary"\n' "$REPLICA_SERVER" "$0" >&2
          exit 2
        fi
        TARGET_SERVERS=("$REPLICA_SERVER")
        ;;
      both)
        TARGET_SERVERS=("$PRIMARY_SERVER")
        if server_exists "$REPLICA_SERVER"; then
          TARGET_SERVERS+=("$REPLICA_SERVER")
        fi
        ;;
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
      # Recorded before public access is switched on, so the trap closes it even if the create fails.
      CREATED_SERVERS+=("$s")
      ensure_public_access "$s"
      az mysql flexible-server firewall-rule create \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --rule-name "$rule_name" \
        --start-ip-address "$my_ip" \
        --end-ip-address "$my_ip" \
        --output none
    done

    printf '%s\n' "$rule_name"
    printf 'Firewall rule %s open (%s). Keep this terminal open; press Enter or Ctrl+C to close.\n' "$rule_name" "$target" >&2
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
    if ! close_all; then
      printf 'Close incomplete: see warnings above, then run "%s status"\n' "$0" >&2
      exit 1
    fi
    ;;
  status)
    found=0
    for s in "$PRIMARY_SERVER" "$REPLICA_SERVER"; do
      if ! server_exists "$s"; then
        continue
      fi
      printf '=== %s ===\n' "$s"
      access=$(az mysql flexible-server show \
        --resource-group "$RESOURCE_GROUP" \
        --name "$s" \
        --query network.publicNetworkAccess \
        -o tsv)
      printf 'publicNetworkAccess=%s\n' "$access"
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
      if [[ -n "$admin_rules" || "$access" == "Enabled" ]]; then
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
