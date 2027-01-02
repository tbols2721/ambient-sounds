#!/usr/bin/env python3
"""Validate the single bundled change ledger; render exact public documents offline."""
import argparse
import datetime
import json
import re
import unicodedata
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = Path("app/src/main/assets/changelog.json")
PLATFORMS = {"android": "Android", "ios": "iPhone source"}
KINDS = {"Added", "Improved", "Fixed", "Security", "Changed", "Removed"}
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\Z")
NOTICE = "Dates record changes, not a promise of publication. iPhone entries describe unsigned source candidates, not an installable iPhone release. Earlier versions are not exhaustively listed."

def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON member")
        result[key] = value
    return result

def load(root=ROOT):
    with (root / CATALOG).open("rb") as file:
        raw = file.read(65537)
    if len(raw) > 65536:
        raise ValueError("Changelog exceeds bound")
    payload = json.loads(raw, object_pairs_hook=unique_object)
    if type(payload) is not dict or set(payload) != {"schema", "releases"} or type(payload["schema"]) is not int or payload["schema"] != 1:
        raise ValueError("Invalid schema")
    rows = payload["releases"]
    if type(rows) is not list or not 1 <= len(rows) <= 100:
        raise ValueError("Invalid release count")
    previous = None
    for row in rows:
        if type(row) is not dict or set(row) != {"version", "date", "changes"}:
            raise ValueError("Invalid record")
        value = row["version"]
        if type(value) is not str or not VERSION.fullmatch(value) or len(value) > 30:
            raise ValueError("Invalid version")
        version = tuple(map(int, value.split(".")))
        if previous is not None and version >= previous:
            raise ValueError("Versions must be unique and strictly descending")
        previous = version
        date = row["date"]
        if type(date) is not str or datetime.date.fromisoformat(date).isoformat() != date:
            raise ValueError("Invalid date")
        changes = row["changes"]
        if type(changes) is not list or not 1 <= len(changes) <= 40:
            raise ValueError("Invalid change count")
        for change in changes:
            if type(change) is not dict or set(change) != {"kind", "platforms", "text"} or change["kind"] not in KINDS:
                raise ValueError("Invalid change")
            targets = change["platforms"]
            if type(targets) is not list or not targets or len(targets) != len(set(targets)) or not set(targets) <= PLATFORMS.keys():
                raise ValueError("Invalid platform scope")
            text = change["text"]
            if (type(text) is not str or not 1 <= len(text) <= 500 or text.strip() != text
                    or any(unicodedata.category(c) in {"Cc", "Cf", "Cs", "Zl", "Zp"} for c in text)
                    or re.search(r"[<>`\[\]\\*_~#@|]|[a-z][a-z0-9+.-]*://|(?:https?|ftp|file|data|mailto):|www\.", text, re.I)):
                raise ValueError("Changes must be bounded plain text, not markup or URLs")
    gradle=(root/"app/build.gradle").read_text()
    project=(root/"ios/AmbientSounds.xcodeproj/project.pbxproj").read_text()
    versions=re.findall(r"^\s*versionName '([^']+)'\s*$",gradle,re.M)
    ios=re.findall(r"MARKETING_VERSION = ([^;]+);",project)
    codes=re.findall(r"^\s*versionCode (\d+)\s*$",gradle,re.M)
    builds=re.findall(r"CURRENT_PROJECT_VERSION = (\d+);",project)
    if (versions != [rows[0]["version"]] or ios != [rows[0]["version"]]*2
            or len(codes)!=1 or not 0<int(codes[0])<=2100000000
            or len(builds)!=2 or len(set(builds))!=1 or int(builds[0])<=0):
        raise ValueError("Latest change record must equal Android and iPhone versions")
    return rows

def markdown(rows):
    chunks = ["# Ambient Sounds changelog", "", NOTICE, ""]
    for row in rows:
        chunks.extend([f"## {row['version']} — {row['date']}", ""])
        for change in row["changes"]:
            scope = ", ".join(PLATFORMS[p] for p in change["platforms"])
            chunks.append(f"- **{change['kind']} · {scope}:** {change['text']}")
        chunks.append("")
    return "\n".join(chunks)

def verify_apk(apk, root=ROOT):
    """Read just the canonical member; reject alias and duplicate ZIP names."""
    load(root)
    expected=(root/CATALOG).read_bytes()
    if not 0<apk.stat().st_size<=50*1024*1024:
        raise ValueError("APK size")
    with zipfile.ZipFile(apk) as archive:
        members=archive.infolist()
        if not 1<=len(members)<=8192:
            raise ValueError("APK member count")
        names=[member.filename for member in members]
        if len(names)!=len(set(names)) or any(member.orig_filename!=member.filename or "\x00" in member.orig_filename for member in members):
            raise ValueError("Duplicate or aliased APK member")
        found=[member for member in members if member.filename=="assets/changelog.json"]
        if len(found)!=1 or found[0].is_dir() or found[0].file_size!=len(expected):
            raise ValueError("Missing or unexpected changelog resource")
        with archive.open(found[0]) as stream:
            if stream.read(len(expected)+1)!=expected:
                raise ValueError("APK change ledger differs from source")

def verify_body(expected_path, stream):
    with expected_path.open("rb") as file:
        expected=file.read(65537)
    raw=stream.read(262145)
    if not 0<len(expected)<=65536 or not expected.endswith(b"\n") or expected.endswith(b"\n\n") or len(raw)>262144:
        raise ValueError("Release notes size or terminator")
    payload=json.loads(raw,object_pairs_hook=unique_object)
    if type(payload) is not dict or set(payload)!={"body"} or type(payload["body"]) is not str:
        raise ValueError("Release notes response shape")
    body=payload["body"].encode("utf-8")
    if body not in (expected,expected[:-1]):
        raise ValueError("Draft release notes differ from exact source")

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    mode=parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check",action="store_true")
    mode.add_argument("--render",action="store_true")
    mode.add_argument("--release-notes",metavar="VERSION")
    mode.add_argument("--verify-apk",type=Path)
    mode.add_argument("--verify-body",type=Path)
    args=parser.parse_args()
    if args.verify_apk:
        verify_apk(args.verify_apk)
        print("Built APK has exactly one byte-identical changelog")
        return
    if args.verify_body:
        verify_body(args.verify_body,sys.stdin.buffer)
        return
    rows=load()
    rendered={ROOT/"CHANGELOG.md":markdown(rows)}
    if args.render:
        for path, value in rendered.items(): path.write_text(value,encoding="utf-8")
    else:
        for path, value in rendered.items():
            if path.read_bytes() != value.encode("utf-8"):
                raise SystemExit(f"Generated changelog stale: {path.name}; run --render")
        if args.release_notes:
            if args.release_notes != rows[0]["version"]:
                raise SystemExit("Release request does not match current source")
            print(markdown(rows[:1]),end="")
            print("\nAndroid: verify SHA256SUMS and the signing certificate in release.json before updating. The APK is Android only. iPhone entries refer to unsigned source builds, not a signed iPhone download. Listen at a comfortable volume; the app cannot guarantee safe sound pressure or audibility of external warnings.")
            print(f"\n[Complete changelog](https://github.com/tbols2721/ambient-sounds/blob/v{rows[0]['version']}/CHANGELOG.md)")
if __name__ == "__main__":
    main()
