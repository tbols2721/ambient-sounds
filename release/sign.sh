#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${AMBIENT_KEYSTORE_B64:?Missing dedicated signing key}" "${AMBIENT_KEYSTORE_PASSWORD:?Missing signing password}" "${RUNNER_TEMP:?}"
input="${1:?unsigned APK}"
output="${2:?signed APK}"
[[ ! -e "$output" ]]
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
pin="$(cat release/signing-cert.sha256)"
[[ "$pin" =~ ^[0-9a-f]{64}$ ]]
release/inspect-apk.sh "$input" unsigned
tmp="$(mktemp -d "$RUNNER_TEMP/ambient-sign.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$AMBIENT_KEYSTORE_B64" | base64 -d > "$tmp/key.p12"
unset AMBIENT_KEYSTORE_B64
keytool -exportcert -alias ambient-release -storetype PKCS12 -keystore "$tmp/key.p12" -storepass:env AMBIENT_KEYSTORE_PASSWORD -file "$tmp/cert.der" >/dev/null
[[ "$(sha256sum "$tmp/cert.der" | cut -d' ' -f1)" == "$pin" ]] || { echo 'Signing identity differs from pinned certificate'; exit 1; }
"$tools/zipalign" -p -f 4 "$input" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$tmp/key.p12" --ks-type PKCS12 --ks-key-alias ambient-release --ks-pass env:AMBIENT_KEYSTORE_PASSWORD --key-pass env:AMBIENT_KEYSTORE_PASSWORD --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out "$output" "$tmp/aligned.apk"
unset AMBIENT_KEYSTORE_PASSWORD
release/inspect-apk.sh "$output" signed
"$tools/zipalign" -c -p 4 "$output"
