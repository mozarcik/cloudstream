#!/usr/bin/env bash
# Decodes the release keystore from the SIGNING_KEYSTORE_BASE64 secret and exports SIGNING_KEYSTORE_PATH for
# app/build.gradle.kts. Repository secrets (Settings -> Secrets and variables -> Actions):
#   SIGNING_KEYSTORE_BASE64, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD
# A release signed with another key could not update the installed app, so a missing secret stops the build.
set -euo pipefail
for name in SIGNING_KEYSTORE_BASE64 SIGNING_STORE_PASSWORD SIGNING_KEY_ALIAS SIGNING_KEY_PASSWORD; do
  if [ -z "${!name:-}" ]; then
    echo "::error::Secret $name is not set (Settings -> Secrets and variables -> Actions)"
    exit 1
  fi
done
echo "$SIGNING_KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/release.jks"
echo "SIGNING_KEYSTORE_PATH=$RUNNER_TEMP/release.jks" >> "$GITHUB_ENV"
