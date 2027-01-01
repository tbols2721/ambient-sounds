#!/usr/bin/env python3
"""Offline, provenance-bound regeneration of the approved CC0 preview derivatives.
Requires user-supplied exact public HQ preview bytes. No downloading, login or network.
Original build: Python 3.12.16, NumPy 2.3.5, SciPy 1.17.0, FFmpeg 7.1.6 Debian13.
"""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import tempfile

import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 48000
SOURCES = {
    "737": ("aircraft-737.flac", 19, 210,
            "1e09d89bb44b1aa7b4b19c79decf1151268e7c4fcfc580b9773228e3ec54acf9", 5345469,
            "813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a",
            "173e605685bb36d3a4de3be06f1a5b2f4b6e4408203cfc1c2a3308c9d9d88f34"),
    "a320": ("aircraft-a320.flac", 10, 240,
             "77966337fe2f20120f608df0293b9b887ee5597c63163b8bd123681acc17e022", 6510720,
             "8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3",
             "ffd2ffeeec4e2a3c4850b3504b6c2182d58554f8e4e985f62adc3f0684dbdd79"),
}

def hash_file(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def write_wave(path, samples):
    if not np.isfinite(samples).all() or np.max(np.abs(samples)) >= 1:
        raise ValueError("unexpected nonfinite or clipped sample")
    wavfile.write(path, SR, np.rint(samples * 32767).astype("<i2"))

def loudness(path):
    p = subprocess.run(["ffmpeg", "-nostdin", "-hide_banner", "-i", str(path), "-af",
                        "loudnorm=I=-30:LRA=3:TP=-9:print_format=json", "-f", "null", "-"],
                       capture_output=True, text=True, check=True, timeout=180)
    obj = json.loads(re.findall(r'\{[^{}]+"input_i"[^{}]+\}', p.stderr, re.S)[-1])
    return float(obj["input_i"]), float(obj["input_tp"])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("id", choices=SOURCES)
    parser.add_argument("source", type=pathlib.Path)
    parser.add_argument("output_dir", type=pathlib.Path)
    args = parser.parse_args()
    filename, start, duration, input_hash, input_size, flac_hash, pcm_hash = SOURCES[args.id]
    if args.source.stat().st_size != input_size or hash_file(args.source) != input_hash:
        raise SystemExit("Input must be the exact approved public HQ preview, not a substitute.")
    if not args.output_dir.is_dir():
        raise SystemExit("Supply an existing output directory.")
    output = args.output_dir / filename
    if output.exists():
        raise SystemExit("Refusing to overwrite an existing file.")
    decoded = subprocess.check_output(["ffmpeg", "-nostdin", "-v", "error", "-i", str(args.source),
                                       "-vn", "-map", "0:a:0", "-ac", "2", "-ar", str(SR),
                                       "-f", "f32le", "-"], timeout=80)
    a = np.frombuffer(decoded, dtype="<f4").reshape(-1, 2).copy()
    sos = signal.butter(2, [25, 5600], btype="bandpass", fs=SR, output="sos")
    a = signal.sosfiltfilt(sos, a, axis=0).astype(np.float32)
    n, m = duration * SR, 5 * SR
    region = a[start*SR:(start+duration+5)*SR].copy()
    if len(region) != n + m:
        raise ValueError("insufficient contiguous source")
    t = np.linspace(0, np.pi/2, m, dtype=np.float32)
    blend = region[n:] * np.cos(t)[:, None] + region[:m] * np.sin(t)[:, None]
    a = np.concatenate((region[m:n], blend), axis=0)
    a -= a.mean(axis=0)
    a *= np.float32(.35 / max(np.max(np.abs(a)), .0001))
    with tempfile.TemporaryDirectory() as temp:
        wav = pathlib.Path(temp) / "measure.wav"
        write_wave(wav, a)
        integrated, peak = loudness(wav)
        gain = min(-30.0 - integrated, -9.0 - peak)
        a *= np.float32(10**(gain/20))
        write_wave(wav, a)
        candidate = pathlib.Path(temp) / filename
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-i", str(wav), "-map_metadata", "-1",
                        "-c:a", "flac", "-compression_level", "5", str(candidate)], check=True, timeout=60)
        raw = subprocess.check_output(["ffmpeg", "-nostdin", "-v", "error", "-i", str(candidate),
                                      "-f", "s16le", "-"], timeout=60)
        if len(raw) != duration * SR * 4 or hashlib.sha256(raw).hexdigest() != pcm_hash:
            raise SystemExit("PCM mismatch; stop and investigate tools, do not substitute.")
        if hash_file(candidate) != flac_hash:
            raise SystemExit("Container digest mismatch; use the approved toolchain, do not substitute.")
        with output.open("xb") as f, candidate.open("rb") as source:
            while block := source.read(65536): f.write(block)
    print(f"{filename}: exact approved original derivative and PCM reproduced, {output.stat().st_size} bytes")

if __name__ == "__main__":
    main()
