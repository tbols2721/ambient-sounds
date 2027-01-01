#!/usr/bin/env python3
import hashlib
from pathlib import Path
import re
import sys
import zipfile
root = Path(__file__).resolve().parents[1]
metadata = (root / "app/src/main/java/io/github/tbols2721/ambientsounds/RecordingSpec.java").read_text()
entries = re.findall(r'\(Ambience.Sound.\w+, "([a-z0-9-]+)", (\d+), ([\d_]+),\s*"([a-f0-9]{64})",\s*"([a-f0-9]{64})"\)', metadata)
assert len(entries) == 2
assets = root / "app/src/main/assets/audio"
assert {p.name for p in assets.iterdir()} == {name + ".flac" for name, *_ in entries}
for name, duration, size, digest, _ in entries:
    p = assets / (name + ".flac")
    assert p.is_file() and not p.is_symlink() and p.stat().st_size == int(size)
    with p.open("rb") as f: assert hashlib.file_digest(f, "sha256").hexdigest() == digest
    assert int(duration) >= 180
print("Exact recorded asset allowlist/length/SHA-256 passed")
if len(sys.argv) == 2:
    expected = {"assets/audio/" + name + ".flac": (int(size), digest) for name, _, size, digest, _ in entries}
    with zipfile.ZipFile(sys.argv[1]) as apk:
        actual = [i for i in apk.infolist() if i.filename.startswith("assets/audio/") and not i.is_dir()]
        assert len(actual) == len(expected) and {i.filename for i in actual} == set(expected)
        for entry in actual:
            size, digest = expected[entry.filename]
            assert entry.compress_type == zipfile.ZIP_STORED and entry.file_size == size
            with apk.open(entry) as f: assert hashlib.file_digest(f, "sha256").hexdigest() == digest
    print("APK contains exact uncompressed-in-ZIP FLAC assets for AssetFileDescriptor")
else:
    assert len(sys.argv) == 1
