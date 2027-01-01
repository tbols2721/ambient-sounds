#!/usr/bin/env bash
set -euo pipefail
args=(--serial emulator-5554 --apk signed-artifact/signed.apk)
if [ -f signed-artifact/previous.apk ]; then args+=(--previous-apk signed-artifact/previous.apk); fi
python3 tests/smoke-android.py "${args[@]}"
