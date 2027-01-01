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
assert app.attrib[a+'dataExtractionRules']=='@xml/data_extraction_rules'
backup=E.parse('app/src/main/res/xml/data_extraction_rules.xml').getroot()
domains={'root','file','database','sharedpref','external','device_root','device_file','device_database','device_sharedpref'}
assert backup.tag=='data-extraction-rules' and {x.tag for x in backup}=={'cloud-backup','device-transfer'}
for section in backup:
 assert all(x.tag=='exclude' and x.attrib.get('path')=='.' for x in section)
 assert {x.attrib['domain'] for x in section}==domains and len(section)==len(domains)

print('Manifest privacy/export allowlist passed')
PY

python3 tests/verify-recordings.py
python3 tests/test-recordings.py
