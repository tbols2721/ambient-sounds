#!/usr/bin/env python3
"""Fail closed unless the exact same-run, same-attempt native jobs and package artifacts passed."""
import json,os,re,subprocess
def verify(run,jobs,artifacts,repo,source,runid,attempt):
    assert repo=='tbols2721/ambient-sounds' and re.fullmatch('[0-9a-f]{40}',source)
    assert run['id']==runid and run['run_attempt']==attempt and run['head_sha']==source
    assert run['event']=='push' and run['head_branch']=='main' and run['head_repository']['full_name']==repo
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
def main():
    repo=os.environ['GITHUB_REPOSITORY'];source=os.environ['GITHUB_SHA'];runid=int(os.environ['GITHUB_RUN_ID']);attempt=int(os.environ['GITHUB_RUN_ATTEMPT'])
    assert os.environ['GITHUB_EVENT_NAME']=='push' and os.environ['GITHUB_REF']=='refs/heads/main'
    base=f'repos/{repo}/actions/runs/{runid}'
    def api(path):return json.loads(subprocess.check_output(['gh','api',path],text=True,timeout=45))
    jobs=api(f'{base}/attempts/{attempt}/jobs?per_page=100')
    artifacts=api(f'{base}/artifacts?per_page=100')
    assert jobs['total_count']==len(jobs['jobs']) and artifacts['total_count']==len(artifacts['artifacts'])
    verify(api(base),jobs['jobs'],artifacts['artifacts'],repo,source,runid,attempt)
if __name__=='__main__':main()
