"""Validate bundled source, deterministic release text and optional exact APK resource."""
import argparse
import copy
import importlib.util
import json
import io
import warnings
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("changes",ROOT/"tools/changelog.py")
changes=importlib.util.module_from_spec(spec)
spec.loader.exec_module(changes)

class ChangelogTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root=Path(self.tmp.name)
        for name in (str(changes.CATALOG),"app/build.gradle","ios/AmbientSounds.xcodeproj/project.pbxproj"):
            path=self.root/name
            path.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(ROOT/name,path)
        self.payload=json.loads((self.root/changes.CATALOG).read_bytes())

    def reject(self,mutate):
        doc=copy.deepcopy(self.payload)
        mutate(doc)
        (self.root/changes.CATALOG).write_text(json.dumps(doc))
        with self.assertRaises((ValueError,TypeError)):
            changes.load(self.root)

    def test_bad_records(self):
        for mutate in (
            lambda d:d.update(schema=True),
            lambda d:d["releases"].reverse(),
            lambda d:d["releases"].insert(1,copy.deepcopy(d["releases"][0])),
            lambda d:d["releases"][0].update(version="999.0.0"),
            lambda d:d["releases"][0].update(date="2027-02-30"),
            lambda d:d["releases"][0]["changes"][0].update(platforms=["ios","ios"]),
            lambda d:d["releases"][0]["changes"][0].update(platforms=["unreleased"]),
            lambda d:d["releases"][0].update(changes=[]),
            lambda d:d["releases"][0]["changes"][0].update(text="x"*501)
        ): self.reject(mutate)
        for text in ("HTTPS://example.invalid","HTTPS:example.invalid","www.example.invalid","**bold**","_italic_",
                     "[link](file)","@person","text\u202espoof","text\u007f","text\u0085","text\ud800",
                     "text\u2028new row","text\u200b","mailto:person@example.invalid"):
            with self.subTest(text=repr(text)):
                self.reject(lambda d:d["releases"][0]["changes"][0].update(text=text))
        valid=copy.deepcopy(self.payload)
        valid["releases"][0]["changes"][0]["text"]="What's new & source notes."
        (self.root/changes.CATALOG).write_text(json.dumps(valid))
        self.assertEqual(changes.load(self.root)[0]["changes"][0]["text"], "What's new & source notes.")

    def test_duplicate_members_size_and_ios_mismatch(self):
        raw=(ROOT/changes.CATALOG).read_text()
        for text in (raw.replace('"schema": 1','"schema": 1, "schema": 1'),raw+" "*65537):
            (self.root/changes.CATALOG).write_text(text)
            with self.assertRaises(ValueError):changes.load(self.root)
        (self.root/changes.CATALOG).write_text(raw)
        project=self.root/"ios/AmbientSounds.xcodeproj/project.pbxproj"
        project.write_text(project.read_text().replace("MARKETING_VERSION = ","MARKETING_VERSION = 999.",1))
        with self.assertRaises(ValueError):changes.load(self.root)

    def test_exact_cli_and_scope(self):
        rows=changes.load()
        self.assertEqual((ROOT/"CHANGELOG.md").read_bytes(),changes.markdown(rows).encode())
        run=lambda *arg:subprocess.run([sys.executable,"-B",str(ROOT/"tools/changelog.py"),*arg],capture_output=True,text=True)
        self.assertEqual(run("--check").returncode,0)
        notes=run("--release-notes",rows[0]["version"])
        self.assertEqual(notes.returncode,0,notes.stderr)
        self.assertTrue(notes.stdout.startswith(changes.markdown(rows[:1])))
        self.assertIn("APK is Android only",notes.stdout)
        self.assertIn("not a signed iPhone download",notes.stdout)
        self.assertNotIn("## 0.2.0",notes.stdout)
        self.assertNotEqual(run("--release-notes","0.0.0").returncode,0)
        self.assertTrue(all(c["platforms"]==["android"] for r in rows if r["version"]=="0.1.0" for c in r["changes"]))
        self.assertIn('path = "../app/src/main/assets/changelog.json"',(ROOT/"ios/AmbientSounds.xcodeproj/project.pbxproj").read_text())
        publisher=(ROOT/"release/publish.sh").read_text()
        self.assertIn('--release-notes "$version" > "$tmp/notes.md"',publisher)
        self.assertIn('--notes-file "$tmp/notes.md"',publisher)
        self.assertEqual(publisher.count('--verify-body "$tmp/notes.md"'),3)
        self.assertIn('--verify-apk "$apk"',(ROOT/'release/inspect-apk.sh').read_text())

    def test_real_zip_alias_duplicate_and_exact_bytes(self):
        apk=self.root/"fixture.apk"
        name="assets/changelog.json"
        expected=(ROOT/changes.CATALOG).read_bytes()
        def make(entries):
            with warnings.catch_warnings():
                warnings.simplefilter("ignore",UserWarning)
                with zipfile.ZipFile(apk,"w") as z:
                    for key,data in entries:z.writestr(key,data)
        make([(name,expected)])
        changes.verify_apk(apk,self.root)
        for entries in ([(name,expected),(name,expected)],[(name,expected+b"x")],[("other",expected)]):
            make(entries)
            with self.assertRaises(ValueError):changes.verify_apk(apk,self.root)
        # Construct a raw ZIP name with embedded NUL in both local and
        # central headers: ZipInfo.filename truncates it and would alias.
        make([(name+"XX",expected)])
        apk.write_bytes(apk.read_bytes().replace((name+"XX").encode(),(name+"\x00X").encode()))
        with zipfile.ZipFile(apk) as z:
            self.assertEqual(z.infolist()[0].filename,name)
            self.assertNotEqual(z.infolist()[0].orig_filename,name)
        with self.assertRaises(ValueError):changes.verify_apk(apk,self.root)

    def test_bounded_remote_body_exact_and_duplicates(self):
        expected=self.root/"notes.md";expected.write_bytes(b"Current notes\n")
        for value in ("Current notes","Current notes\n"):
            changes.verify_body(expected,io.BytesIO(json.dumps({"body":value}).encode()))
        for payload in (b'{"body":"Current notes","body":"Current notes"}',
                        b'{"body":"Current notes\\n\\n"}',
                        b'{"body":"Current notes ","extra":false}',
                        b'{"body":null}',b' '*262145):
            with self.assertRaises(ValueError):changes.verify_body(expected,io.BytesIO(payload))

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("--apk",type=Path);arg=p.parse_args()
    if arg.apk:
        changes.verify_apk(arg.apk)
        print("Built APK has exactly one byte-identical changelog")
    else: unittest.main(argv=[sys.argv[0]])
