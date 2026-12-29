#!/usr/bin/env bash
set -euo pipefail

# Aligns, signs, and verifies the release APK against ANDROID_CERT_SHA256 (T-30 rule 22).
# Usage: sign-apk.sh <unsigned_apk> <signed_apk> <keystore_path> <keystore_pass> <key_alias> <key_pass> <expected_sha256>

if [ "$#" -ne 7 ]; then
  echo "Usage: $0 <unsigned_apk> <signed_apk> <keystore_path> <keystore_pass> <key_alias> <key_pass> <expected_sha256>" >&2
  exit 2
fi

UNSIGNED_APK="$1"
SIGNED_APK="$2"
KEYSTORE_PATH="$3"
KEYSTORE_PASS="$4"
KEY_ALIAS="$5"
KEY_PASS="$6"
EXPECTED_SHA256=$(echo "$7" | tr -d ':' | tr '[:upper:]' '[:lower:]')

ANDROID_BUILD_TOOLS_DIR=$(find "${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1)
if [ -z "$ANDROID_BUILD_TOOLS_DIR" ]; then
  echo "::error::Android build-tools not found." >&2
  exit 1
fi

ALIGNED_APK="${UNSIGNED_APK%.apk}-aligned.apk"
mkdir -p "$(dirname "$SIGNED_APK")"

"${ANDROID_BUILD_TOOLS_DIR}/zipalign" -f -p 4 "$UNSIGNED_APK" "$ALIGNED_APK"

# PKCS12 keystores created by keytool protect the key entry with the store password,
# even when -keypass differed at creation; try the stored key password, then fall back.
if ! "${ANDROID_BUILD_TOOLS_DIR}/apksigner" sign \
  --ks "$KEYSTORE_PATH" \
  --ks-pass "pass:${KEYSTORE_PASS}" \
  --ks-key-alias "$KEY_ALIAS" \
  --key-pass "pass:${KEY_PASS}" \
  --out "$SIGNED_APK" \
  "$ALIGNED_APK"; then
  echo "Key password failed; retrying with the keystore password (PKCS12 single-password store)." >&2
  "${ANDROID_BUILD_TOOLS_DIR}/apksigner" sign \
    --ks "$KEYSTORE_PATH" \
    --ks-pass "pass:${KEYSTORE_PASS}" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:${KEYSTORE_PASS}" \
    --out "$SIGNED_APK" \
    "$ALIGNED_APK"
fi

rm -f "$ALIGNED_APK"

cert_output=$("${ANDROID_BUILD_TOOLS_DIR}/apksigner" verify --print-certs "$SIGNED_APK")
actual_sha256=$(echo "$cert_output" | grep -i 'SHA-256 digest:' | head -n 1 | awk -F: '{print $NF}' | tr -d '[:space:]:' | tr '[:upper:]' '[:lower:]')

if [ "$actual_sha256" != "$EXPECTED_SHA256" ]; then
  echo "::error::APK certificate SHA-256 mismatch: expected=${EXPECTED_SHA256}, actual=${actual_sha256}" >&2
  rm -f "$SIGNED_APK"
  exit 1
fi

echo "APK signed and verified against ANDROID_CERT_SHA256."
