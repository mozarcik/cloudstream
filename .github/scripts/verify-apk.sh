#!/usr/bin/env bash
# Fails unless the APK given is signed (prints its certificate).
set -euo pipefail
apksigner=$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -n 1)
"$apksigner" verify --print-certs "$1"
