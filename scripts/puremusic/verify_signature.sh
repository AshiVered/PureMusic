#!/usr/bin/env bash
# Fails unless an APK is validly signed with the same certificate as a reference APK.
# Android refuses to update an installed app when the certificate differs.
#
# Usage: verify_signature.sh <apk> <reference-apk>
set -euo pipefail

apk=$1
reference=$2

# Several build-tools versions may be installed: use the newest one.
apksigner=$(find "$ANDROID_HOME/build-tools" -mindepth 2 -maxdepth 2 -name apksigner | sort -V | tail -n 1)
[ -n "$apksigner" ] || { echo "::error::apksigner not found in $ANDROID_HOME/build-tools"; exit 1; }

fingerprint() {
  local output digests
  if ! output=$("$apksigner" verify --print-certs "$1" 2>&1); then
    echo "$output" >&2
    echo "::error::$(basename "$1") is not validly signed" >&2
    return 1
  fi
  digests=$(sed -nE 's/^.*certificate SHA-256 digest: ([0-9a-f]{64})$/\1/p' <<<"$output" | sort -u)
  if [ -z "$digests" ]; then
    echo "$output" >&2
    echo "::error::No certificate found in the apksigner output for $(basename "$1")" >&2
    return 1
  fi
  echo "$digests"
}

expected=$(fingerprint "$reference")
actual=$(fingerprint "$apk")
echo "Reference $(basename "$reference"): $expected"
echo "Checked   $(basename "$apk"): $actual"
if [ "$actual" != "$expected" ]; then
  echo "::error::$(basename "$apk") is signed with a different key than $(basename "$reference"); it could not be installed as an update"
  exit 1
fi
echo "Signature OK"
