#!/usr/bin/env python3
"""Synthetic release artifact binding; no GitHub or credentials."""
import hashlib,os,pathlib,subprocess,sys,tempfile,unittest,json
SCRIPT=pathlib.Path(__file__).resolve().parents[1]/"release/bundle.py"
class BundleTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.d=pathlib.Path(self.tmp.name)
        self.env={**os.environ,"SOURCE":"a"*40,"GITHUB_RUN_ID":"1","GITHUB_RUN_ATTEMPT":"2"}
        (self.d/"unsigned.apk").write_bytes(b"synthetic APK")
        self.plan=dict(schema=1,source="a"*40,version="0.1.0",version_code=1,certificate="b"*64,previous_sha256=None,releases=[],refs=[],lineage=[])
        self.write_plan()
    def write_plan(self):
        (self.d/"plan.json").write_text(json.dumps(self.plan))
    def execute(self,mode,stage="unsigned",expected=True):
        r=subprocess.run([sys.executable,str(SCRIPT),mode,stage,str(self.d)],env=self.env,capture_output=True)
        self.assertEqual(r.returncode==0,expected,r.stderr.decode())
    def test_valid_with_previous(self):
        (self.d/"previous.apk").write_bytes(b"synthetic previous")
        self.plan["previous_sha256"]=hashlib.sha256(b"synthetic previous").hexdigest();self.write_plan()
        self.execute("create");self.execute("verify")
    def test_wrong_attempt_source_or_stage(self):
        self.execute("create");self.env["GITHUB_RUN_ATTEMPT"]="3";self.execute("verify",expected=False)
        self.env["GITHUB_RUN_ATTEMPT"]="2";self.env["SOURCE"]="b"*40;self.execute("verify",expected=False)
        self.env["SOURCE"]="a"*40;self.execute("verify","signed",False)
    def test_digest_and_extra_and_missing(self):
        self.execute("create");(self.d/"unsigned.apk").write_bytes(b"changed");self.execute("verify",expected=False)
        (self.d/"unsigned.apk").write_bytes(b"synthetic APK");(self.d/"extra").write_text("x");self.execute("verify",expected=False)
        (self.d/"extra").unlink();(self.d/"unsigned.apk").unlink();self.execute("verify",expected=False)
    def test_symlink_and_manifest_overwrite_rejected(self):
        p=self.d/"unsigned.apk";p.unlink();p.symlink_to("/dev/null");self.execute("create",expected=False)
        p.unlink();p.write_bytes(b"synthetic APK");self.execute("create");self.execute("create",expected=False)
    def test_previous_drift_and_duplicate_keys(self):
        (self.d/"previous.apk").write_bytes(b"synthetic previous")
        self.plan["previous_sha256"]=hashlib.sha256(b"synthetic previous").hexdigest();self.write_plan();self.execute("create")
        (self.d/"previous.apk").write_bytes(b"changed");self.execute("verify",expected=False)
        (self.d/"previous.apk").write_bytes(b"synthetic previous");f=self.d/"manifest.json";f.write_text(f.read_text().replace('"schema": 1','"schema": 1, "schema": 1'));self.execute("verify",expected=False)
if __name__=="__main__":unittest.main()
