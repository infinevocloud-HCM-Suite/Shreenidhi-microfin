#!/usr/bin/env bash
# Prints the live container image and minimum app version of ca-sn-api-prod (T-30 rule 27), so an
# admin's infra deploy never changes the running version:
#   eval "$(infra/azure/scripts/live-image.sh)"   # exports SN_API_IMAGE and SN_APP_MIN_VERSION_CODE
set -euo pipefail

RESOURCE_GROUP="${SN_RESOURCE_GROUP:-rg-sn-prod}"
APP_NAME="${SN_API_APP_NAME:-ca-sn-api-prod}"

image=$(az containerapp show -g "$RESOURCE_GROUP" -n "$APP_NAME" \
  --query 'properties.template.containers[0].image' -o tsv | tr -d '\r')
min_version=$(az containerapp show -g "$RESOURCE_GROUP" -n "$APP_NAME" \
  --query "properties.template.containers[0].env[?name=='APP_MIN_VERSION_CODE'].value | [0]" -o tsv | tr -d '\r')

if [[ -z "$image" ]]; then
  printf 'Could not read the live image of %s/%s\n' "$RESOURCE_GROUP" "$APP_NAME" >&2
  exit 1
fi

printf 'export SN_API_IMAGE=%q\n' "$image"
printf 'export SN_APP_MIN_VERSION_CODE=%q\n' "${min_version:-0}"
