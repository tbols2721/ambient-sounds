#!/usr/bin/env bash
set -euo pipefail
apk="${1:?APK required}"
aapt="${ANDROID_HOME:?Android SDK required}/build-tools/35.0.0/aapt"
actual=$("$aapt" dump permissions "$apk" | sed -n "s/.*uses-permission: name='\([^']*\)'.*/\1/p" | sort)
expected=$(printf '%s\n' android.permission.FOREGROUND_SERVICE android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK android.permission.WAKE_LOCK | sort)
[[ "$actual" == "$expected" ]] || { printf 'Unexpected APK permissions\n%s\n' "$actual";exit 1; }
"$aapt" dump badging "$apk" | grep -q "package: name='io.github.tbols2721.ambientsounds'"
printf 'Built APK package and permissions verified\n'
