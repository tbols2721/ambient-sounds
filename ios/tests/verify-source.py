#!/usr/bin/env python3
"""Fail closed on shared audio hashes, platform metadata and bundled assets."""
from pathlib import Path
import hashlib, plistlib, re, sys
root = Path(__file__).resolve().parents[2]
source = root/'ios/AmbientSounds'
info = plistlib.loads((source/'Info.plist').read_bytes())
assert info['UIBackgroundModes'] == ['audio']
assert not any(k.startswith('NS') or k in ('UIFileSharingEnabled','LSSupportsOpeningDocumentsInPlace') for k in info)
privacy = plistlib.loads((source/'PrivacyInfo.xcprivacy').read_bytes())
assert privacy['NSPrivacyTracking'] is False and privacy['NSPrivacyCollectedDataTypes'] == [] and privacy['NSPrivacyTrackingDomains'] == []
assert {x['NSPrivacyAccessedAPIType']: x['NSPrivacyAccessedAPITypeReasons'] for x in privacy['NSPrivacyAccessedAPITypes']} == {'NSPrivacyAccessedAPICategoryUserDefaults':['CA92.1'],'NSPrivacyAccessedAPICategorySystemBootTime':['35F9.1']}
assert not list((root/'ios').rglob('*.entitlements'))
text = (source/'Catalog.swift').read_text()
metadata = (root/'app/src/main/java/io/github/tbols2721/ambientsounds/RecordingSpec.java').read_text()
entries = re.findall(r'\(Ambience.Sound.\w+, "([a-z0-9-]+)", (\d+), ([\d_]+),\s*"([a-f0-9]{64})",\s*"([a-f0-9]{64})"\)', metadata)
assert len(entries) == 2
for name,seconds,size,fdigest,pdigest in entries:
    assert all(x in text for x in [name,fdigest,pdigest,f'{int(size):,}'.replace(',','_'),f'{int(seconds)*48000:,}'.replace(',','_')])
    assert (root/'ios/AmbientSounds.xcodeproj/project.pbxproj').read_text().count(f'../app/src/main/assets/audio/{name}.flac') == 1
    asset=(root/'app/src/main/assets/audio'/f'{name}.flac')
    assert asset.stat().st_size==int(size) and hashlib.file_digest(asset.open('rb'),'sha256').hexdigest()==fdigest
    if len(sys.argv)==2:
        bundle=Path(sys.argv[1]);p=bundle/f'{name}.flac'
        assert p.stat().st_size==int(size) and hashlib.file_digest(p.open('rb'),'sha256').hexdigest()==fdigest
if len(sys.argv)==2:
    bundle=Path(sys.argv[1]);assert (bundle/'changelog.json').read_bytes()==(root/'app/src/main/assets/changelog.json').read_bytes()
    assert sorted(x.name for x in bundle.rglob('*.flac')) == sorted(f'{x[0]}.flac' for x in entries)
    built=plistlib.loads((bundle/'Info.plist').read_bytes());assert built['CFBundleShortVersionString']==__import__('json').loads((root/'app/src/main/assets/changelog.json').read_bytes())['releases'][0]['version']
    assert built['CFBundleIdentifier']=='io.github.tbols2721.ambientsounds' and built['UIBackgroundModes']==['audio']
    assert plistlib.loads((bundle/'PrivacyInfo.xcprivacy').read_bytes())==privacy
assert len(sys.argv) in (1,2)
for p in source.glob('*.swift'):
    code=p.read_text()
    assert not re.search(r'\b(?:URLSession|NWConnection|AVAudioRecorder|AVCaptureSession|WKWebView|requestRecordPermission|UIApplication\.shared\.open)\b',code),p
print('iOS source metadata, shared source hashes and offline boundaries verified' + (' in built app' if len(sys.argv)==2 else ''))
