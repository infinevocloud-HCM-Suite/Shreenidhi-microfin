#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../../.." && pwd)"

ACR_NAME="${SN_ACR_NAME:-acrsnprod}"
IMAGE_TAG="${1:-$(git -C "$REPO_ROOT" rev-parse --short HEAD)}"

az acr build \
  --registry "$ACR_NAME" \
  --image "sn-api:${IMAGE_TAG}" \
  "${REPO_ROOT}/backend"
