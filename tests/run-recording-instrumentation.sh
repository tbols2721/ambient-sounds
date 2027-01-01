#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
test "$#" -eq 1 && [[ "$1" =~ ^emulator-[0-9]+$ ]]
serial=$1
# Do not run on an owner's device or when other targets are attached.
mapfile -t devices < <(adb devices | awk 'NR>1 && $2=="device" {print $1}')
test "${#devices[@]}" -eq 1 && test "${devices[0]}" = "$serial"
test "$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')" = 1
adb -s "$serial" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$serial" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Ensure the target is a disposable fresh sandbox before direct cache fixtures.
adb -s "$serial" shell pm clear io.github.tbols2721.ambientsounds
log=$(mktemp)
trap 'rm -f "$log"' EXIT
timeout --signal=TERM --kill-after=10s 4m adb -s "$serial" shell am instrument -w -r \
  io.github.tbols2721.ambientsounds.test/io.github.tbols2721.ambientsounds.RecordingInstrumentation | tr -d '\r' | tee "$log"
grep -F 'CURATED_AUDIO_INSTRUMENTATION_PASS' "$log"
grep -Fx 'INSTRUMENTATION_CODE: -1' "$log"
# Leave a clean target for the existing independent UI smoke.
adb -s "$serial" shell pm clear io.github.tbols2721.ambientsounds
