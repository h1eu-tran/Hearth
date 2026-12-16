#!/usr/bin/env bash
# Signs the APK and writes the signed list that the tablet app and the PC agent read.
#   make-release.sh <version> <code> <unsigned.apk> <HearthAgent.exe> <output folder>
# Needs: HEARTH_KEYSTORE (file), HEARTH_KEYSTORE_PASSWORD, HEARTH_UPDATE_KEY (PEM file), APKSIGNER (command).
set -euo pipefail
version=$1 code=$2 apk=$3 exe=$4 out=$5
here=$(cd "$(dirname "$0")/.." && (pwd -W 2>/dev/null || pwd))
mkdir -p "$out"

# The lineage lets this key update installs that were signed with the old, published key. Android 9 and later read it from v3.
$APKSIGNER sign --ks "$HEARTH_KEYSTORE" --ks-key-alias hearth --ks-pass env:HEARTH_KEYSTORE_PASSWORD \
  --lineage "$here/hearth-app/signing-lineage.bin" --rotation-min-sdk-version 28 \
  --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false --out "$out/hearth.apk" "$apk"
$APKSIGNER verify --min-sdk-version 31 "$out/hearth.apk"
cp "$exe" "$out/HearthAgent.exe"

entry() { printf '{"name":"%s","size":%s,"sha256":"%s"}' "$1" "$(wc -c < "$out/$1" | tr -d ' ')" "$(sha256sum < "$out/$1" | cut -d' ' -f1)"; }
printf '{"version":"%s","code":%s,"apk":%s,"agent":%s}' "$version" "$code" "$(entry hearth.apk)" "$(entry HearthAgent.exe)" > "$out/update.json"
openssl dgst -sha256 -sign "$HEARTH_UPDATE_KEY" "$out/update.json" | openssl base64 -A > "$out/update.json.sig"
