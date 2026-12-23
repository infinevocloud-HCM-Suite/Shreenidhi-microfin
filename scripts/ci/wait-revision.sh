#!/usr/bin/env bash
set -euo pipefail

# Polls an Azure Container App revision by name until Healthy+Running, then checks /actuator/health/readiness.
# Usage: wait-revision.sh <resource_group> <container_app> <revision_name>

if [ "$#" -ne 3 ]; then
  echo "Usage: $0 <resource_group> <container_app> <revision_name>" >&2
  exit 2
fi

RG="$1"
APP="$2"
REV="$3"

max_attempts=40 # 40 * 15s = 10 minutes
fqdn=""

for ((i = 1; i <= max_attempts; i++)); do
  info=$(az containerapp revision show -g "$RG" -n "$APP" --revision "$REV" \
    --query "{health:properties.healthState,running:properties.runningState,fqdn:properties.fqdn}" \
    -o tsv 2>/dev/null || true)

  health=$(echo "$info" | awk '{print $1}')
  running=$(echo "$info" | awk '{print $2}')
  fqdn=$(echo "$info" | awk '{print $3}')

  echo "Attempt ${i}/${max_attempts}: revision=${REV} health=${health:-unknown} running=${running:-unknown}"

  if [ "$health" = "Healthy" ] && [ "$running" = "Running" ] && [ -n "$fqdn" ]; then
    break
  fi

  if [ "$i" -eq "$max_attempts" ]; then
    echo "::error::Revision $REV did not become Healthy and Running within 10 minutes." >&2
    exit 1
  fi
  sleep 15
done

echo "Probing readiness at https://${fqdn}/actuator/health/readiness"
for ((j = 1; j <= 6; j++)); do
  if curl -fsS "https://${fqdn}/actuator/health/readiness" >/dev/null; then
    echo "Revision $REV readiness check passed."
    exit 0
  fi
  sleep 10
done

echo "::error::Revision $REV failed /actuator/health/readiness probe." >&2
exit 1
