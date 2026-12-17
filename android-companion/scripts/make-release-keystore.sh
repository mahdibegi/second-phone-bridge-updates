#!/usr/bin/env bash
# Creates the local release signing key for the Android companion, once.
# The keystore stays on this machine and is never committed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE="$ROOT/keystore/second-phone-bridge.jks"
PASSWORD="${SPB_KEYSTORE_PASSWORD:-secondphonebridge}"
ALIAS="${SPB_KEY_ALIAS:-secondphonebridge}"

if [ -f "$KEYSTORE" ]; then
    echo "Keystore already exists at $KEYSTORE"
    exit 0
fi

mkdir -p "$ROOT/keystore"
keytool -genkeypair \
    -keystore "$KEYSTORE" \
    -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$PASSWORD" -keypass "$PASSWORD" \
    -dname "CN=Second Phone Bridge, OU=Companion, O=Second Phone Bridge, L=, S=, C=US"

echo "Created $KEYSTORE"