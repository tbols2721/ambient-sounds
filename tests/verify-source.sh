#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PY'
import pathlib,xml.etree.ElementTree as E
p=pathlib.Path('app/src/main/AndroidManifest.xml');r=E.parse(p).getroot();a='{http://schemas.android.com/apk/res/android}'
actual={x.attrib[a+'name'] for x in r.findall('uses-permission')}
expected={'android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK','android.permission.WAKE_LOCK'}
assert actual==expected,actual
app=r.find('application');assert app.attrib[a+'allowBackup']=='false' and app.attrib[a+'usesCleartextTraffic']=='false'
services={s.attrib[a+'name']:s.attrib for s in app.findall('service')}
assert services['.PlaybackService'][a+'exported']=='false'
assert services['.PlaybackService'][a+'foregroundServiceType']=='mediaPlayback'
assert services['.AmbientTile'][a+'permission']=='android.permission.BIND_QUICK_SETTINGS_TILE'
assert not app.findall('receiver')
assert not app.findall('provider')
print('Manifest privacy/export allowlist passed')
PY
