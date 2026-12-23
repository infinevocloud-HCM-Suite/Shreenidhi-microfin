#!/usr/bin/env bash
set -euo pipefail

# Smoke-checks the deployed Static Web App version.json and APK download (T-30 rule 17.3 / rule 18).
# Usage: smoke.sh <web_host> <expected_sha>

if [ "$#" -ne 2 ]; then
  echo "Usage: $0 <web_host> <expected_sha>" >&2
  exit 2
fi

WEB_HOST="$1"
EXPECTED_SHA="$2"

version_body=$(curl -fsS "https://${WEB_HOST}/version.json")
if ! echo "$version_body" | grep -Eq "\"version\"[[:space:]]*:[[:space:]]*\"${EXPECTED_SHA}\""; then
  echo "::error::version.json mismatch on https://${WEB_HOST}/version.json: $version_body (expected $EXPECTED_SHA)" >&2
  exit 1
fi

headers=$(curl -fsSI "https://${WEB_HOST}/downloads/shreenidhi-finance.apk")
if ! echo "$headers" | grep -qiE '^content-type:[[:space:]]*application/vnd\.android\.package-archive'; then
  echo "::error::APK Content-Type mismatch on https://${WEB_HOST}/downloads/shreenidhi-finance.apk" >&2
  echo "$headers" >&2
  exit 1
fi

echo "Smoke check passed for https://${WEB_HOST} (version ${EXPECTED_SHA})."
