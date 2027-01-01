#!/usr/bin/env python3
"""Synthetic ZIP policy regressions using only the two public bundled recordings."""
import pathlib
import subprocess
import sys
import tempfile
import zipfile

root = pathlib.Path(__file__).resolve().parents[1]
assets = root / "app/src/main/assets/audio"
with tempfile.TemporaryDirectory() as temp:
    for mode in ("good", "compressed", "tampered", "missing", "extra"):
        archive = pathlib.Path(temp) / (mode + ".zip")
        compression = zipfile.ZIP_DEFLATED if mode == "compressed" else zipfile.ZIP_STORED
        with zipfile.ZipFile(archive, "w", compression=compression) as z:
            for asset in sorted(assets.glob("*.flac")):
                if mode == "missing" and asset.name == "aircraft-737.flac":
                    continue
                data = asset.read_bytes()
                if mode == "tampered" and asset.name == "aircraft-737.flac":
                    data = bytes([data[0] ^ 1]) + data[1:]
                z.writestr("assets/audio/" + asset.name, data)
            if mode == "extra":
                z.writestr("assets/audio/unapproved.flac", b"test fixture")
        result = subprocess.run([sys.executable, str(root / "tests/verify-recordings.py"), str(archive)],
                                capture_output=True, timeout=30)
        assert (result.returncode == 0) == (mode == "good"), (mode, result.stderr)
print("Recording ZIP policy: exact stored assets accepted; compressed, tampered, missing and extra rejected")
