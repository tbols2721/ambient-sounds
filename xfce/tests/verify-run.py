#!/usr/bin/env python3
"""Fail closed unless the exact same-run, same-attempt native jobs and package artifacts passed."""
import importlib.util,json,os,pathlib,re,subprocess,sys
spec=importlib.util.spec_from_file_location("strict_package",pathlib.Path(__file__).with_name("strict-package.py"));strict=importlib.util.module_from_spec(spec);spec.loader.exec_module(strict)
def verify(run,jobs,artifacts,repo,source,runid,attempt):
    assert repo=='tbols2721/ambient-sounds' and re.fullmatch('[0-9a-f]{40}',source)
    assert run['id']==runid and run['run_attempt']==attempt and run['head_sha']==source
    assert run['event']=='push' and run['head_branch']=='main' and run['head_repository']['full_name']==repo
    selected={}
    for arch in ('amd64','arm64'):
        name=f'Xfce {arch} package and native acceptance'
        matches=[j for j in jobs if j['name']==name]
        assert len(matches)==1
        j=matches[0]
        assert j['head_sha']==source and j['run_id']==runid and j['run_attempt']==attempt
        assert j['status']=='completed' and j['conclusion']=='success'
        matches=[a for a in artifacts if a['name']==f'xfce-package-{arch}-{runid}-{attempt}']
        assert len(matches)==1
        a=matches[0]
        assert not a['expired'] and 17_000_000<a['size_in_bytes']<27_000_000
        assert re.fullmatch('sha256:[0-9a-f]{64}',a['digest'])
        assert type(a['id']) is int and a['id']>0
        assert a['workflow_run']['id']==runid and a['workflow_run']['head_sha']==source
        assert a['workflow_run']['head_branch']=='main'
        assert a['workflow_run']['head_repository_id']==run['head_repository']['id']==run['repository']['id']
        assert a['workflow_run']['repository_id']==run['repository']['id']
        selected[arch]=a
    assert len({a['id'] for a in selected.values()})==2
    return selected
def download(repo,artifact):
    # Exact numeric artifact ID, bounded compressed bytes, no credential logging.
    proc=subprocess.Popen(['timeout','--kill-after=5s','90s','gh','api',f"repos/{repo}/actions/artifacts/{artifact['id']}/zip"],stdout=subprocess.PIPE,start_new_session=True)
    try:
        raw=proc.stdout.read(strict.MAX_ZIP+1)
        assert len(raw)<=strict.MAX_ZIP
        assert not proc.stdout.read(1)
        assert proc.wait(timeout=5)==0
        return raw
    finally:
        strict.terminate_owned(proc)
def main():
    repo=os.environ['GITHUB_REPOSITORY'];source=os.environ['GITHUB_SHA'];runid=int(os.environ['GITHUB_RUN_ID']);attempt=int(os.environ['GITHUB_RUN_ATTEMPT'])
    assert os.environ['GITHUB_EVENT_NAME']=='push' and os.environ['GITHUB_REF']=='refs/heads/main'
    base=f'repos/{repo}/actions/runs/{runid}'
    def api(path):return json.loads(subprocess.check_output(['gh','api',path],text=True,timeout=45))
    jobs=api(f'{base}/attempts/{attempt}/jobs?per_page=100')
    artifacts=api(f'{base}/artifacts?per_page=100')
    assert jobs['total_count']==len(jobs['jobs']) and artifacts['total_count']==len(artifacts['artifacts'])
    selected=verify(api(base),jobs['jobs'],artifacts['artifacts'],repo,source,runid,attempt)
    out=pathlib.Path(sys.argv[1]);out.mkdir(mode=0o700)
    version=pathlib.Path('xfce/VERSION').read_text().strip()
    assert re.fullmatch(r'(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)',version)
    for arch,artifact in selected.items():
        # Independent ID lookup confirms the selected record remains the same.
        record=api(f"repos/{repo}/actions/artifacts/{artifact['id']}")
        assert all(record[k]==artifact[k] for k in ('id','name','expired','size_in_bytes','digest','workflow_run'))
        name=f'ambient-sounds-xfce_{version}_{arch}.deb'
        data=strict.checked_zip(download(repo,artifact),artifact,name)
        with (out/name).open('xb') as f:f.write(data)
        subprocess.run(['python3','-B','xfce/tests/verify-deb.py',str(out/name),arch,version,source],check=True,timeout=45)
        print(f'Exact artifact ID {artifact["id"]}, ZIP digest and verified package: {name}',flush=True)
if __name__=='__main__':main()
