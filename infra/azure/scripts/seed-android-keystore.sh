#!/usr/bin/env bash
# One-time (HCM admin, T-30 rule 22): generate the Android signing key and store it in Key Vault.
# Refuses to overwrite existing secrets — losing this key means every agent reinstalls the app.
# Prints only the certificate SHA-256, which goes into repository variable ANDROID_CERT_SHA256.
set -euo pipefail

KEY_VAULT_NAME="${SN_KEYVAULT_NAME:-kv-sn-prodd}"
KEY_ALIAS="${ANDROID_KEY_ALIAS:?Set ANDROID_KEY_ALIAS to the signing key alias}"
DNAME="${ANDROID_KEY_DNAME:-CN=Shreenidhi Finance, O=Shreenidhi Microfinance, C=IN}"

for secret in android-keystore android-keystore-password android-key-password; do
  if az keyvault secret show --vault-name "$KEY_VAULT_NAME" --name "$secret" --query id -o none 2>/dev/null; then
    printf 'Secret %s already exists in %s. This script never overwrites signing material.\n' "$secret" "$KEY_VAULT_NAME" >&2
    exit 1
  fi
done

command -v keytool >/dev/null || { printf 'keytool (JDK) is required on PATH\n' >&2; exit 1; }

workdir=$(mktemp -d)
cleanup() { rm -f "$workdir/keystore.p12"; rmdir "$workdir" 2>/dev/null || true; }
trap cleanup EXIT INT TERM

store_pass=$(openssl rand -base64 30 | tr -d '/+=' | cut -c1-32)
# PKCS12: keytool protects the key entry with the store password regardless of -keypass,
# so the two must be the same or signing later fails with "Get Key failed".
key_pass="$store_pass"

keytool -genkeypair \
  -keystore "$workdir/keystore.p12" \
  -storetype PKCS12 \
  -alias "$KEY_ALIAS" \
  -keyalg RSA -keysize 4096 \
  -validity 10950 \
  -dname "$DNAME" \
  -storepass "$store_pass" \
  -keypass "$key_pass" >/dev/null

az keyvault secret set --vault-name "$KEY_VAULT_NAME" --name android-keystore \
  --value "$(base64 -w0 < "$workdir/keystore.p12")" --output none
az keyvault secret set --vault-name "$KEY_VAULT_NAME" --name android-keystore-password \
  --value "$store_pass" --output none
az keyvault secret set --vault-name "$KEY_VAULT_NAME" --name android-key-password \
  --value "$key_pass" --output none

printf 'Stored android-keystore, android-keystore-password, android-key-password in %s.\n' "$KEY_VAULT_NAME"
printf 'Certificate SHA-256 (put this in repository variable ANDROID_CERT_SHA256):\n'
keytool -list -keystore "$workdir/keystore.p12" -storetype PKCS12 \
  -alias "$KEY_ALIAS" -storepass "$store_pass" -v 2>/dev/null \
  | grep -E '^\s*SHA256:' | head -1 | sed 's/^[[:space:]]*SHA256:[[:space:]]*//'
