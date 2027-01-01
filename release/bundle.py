#!/usr/bin/env python3
"""Bind trusted same-run artifact to exact source/attempt, content and bounded paths."""
import argparse,hashlib,json,os,pathlib,re
p=argparse.ArgumentParser()
p.add_argument("mode",choices=["create","verify"]);p.add_argument("stage",choices=["unsigned","signed"]);p.add_argument("directory")
a=p.parse_args();d=pathlib.Path(a.directory)
source=os.environ["SOURCE"];run=os.environ["GITHUB_RUN_ID"];attempt=os.environ["GITHUB_RUN_ATTEMPT"]
assert re.fullmatch("[0-9a-f]{40}",source) and run.isdigit() and attempt.isdigit()
assert d.is_dir() and not d.is_symlink()
candidate=a.stage+".apk"; names=sorted(x.name for x in d.iterdir() if x.name!="manifest.json")
assert set(names) in ({candidate},{candidate,"previous.apk"})
hashes={}
for n in names:
 f=d/n;assert f.is_file() and not f.is_symlink() and 0<f.stat().st_size<=50*1024*1024
 hashes[n]=hashlib.sha256(f.read_bytes()).hexdigest()
m=dict(schema=1,source=source,run=run,attempt=attempt,stage=a.stage,sha256=hashes)
f=d/"manifest.json"
if a.mode=="create":
 with f.open("x") as fd:json.dump(m,fd,sort_keys=True);fd.write("\n")
else:
 assert f.is_file() and not f.is_symlink() and f.stat().st_size<4096
 assert json.loads(f.read_text())==m
print("Exact",a.stage,"artifact provenance and hashes verified")
