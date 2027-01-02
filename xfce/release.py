#!/usr/bin/env python3
"""Publish only exact locally verified, same-run Xfce artifacts on protected main.
No signing secrets. Namespace and release history fail closed, no overwrites.
"""
import hashlib,importlib.util,json,os,pathlib,re,subprocess,sys,tempfile
from urllib.parse import quote
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/'release'))
from namespaces import validated,namespace,SEM
spec=importlib.util.spec_from_file_location("strict_package",pathlib.Path(__file__).with_name("tests")/"strict-package.py");strict=importlib.util.module_from_spec(spec);spec.loader.exec_module(strict)
REPO=os.environ['GITHUB_REPOSITORY']
SOURCE=os.environ['GITHUB_SHA']
assert REPO=='tbols2721/ambient-sounds' and re.fullmatch('[0-9a-f]{40}',SOURCE)
assert os.environ['GITHUB_EVENT_NAME']=='push' and os.environ['GITHUB_REF']=='refs/heads/main'
def call(*args):
    # Bounded stdout and elapsed time even for paginated provider results.
    proc=subprocess.Popen(['timeout','--kill-after=5s','120s','gh',*args],stdout=subprocess.PIPE,start_new_session=True)
    try:
        raw=proc.stdout.read(3_000_001)
        assert len(raw)<=3_000_000 and not proc.stdout.read(1)
        assert proc.wait(timeout=5)==0
        return raw.decode('utf-8','strict')
    finally:strict.terminate_owned(proc)
def write(*args):call(*args)
def api(path,*args):return json.loads(call('api',f'repos/{REPO}/{path}',*args))
def tag_ref(tag):
    v=api('git/ref/tags/'+tag)['object'];assert v['type']=='commit';return v['sha']
def guard():
    assert api('git/ref/heads/main')['object']['sha']==SOURCE
    assert subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip()==SOURCE
def latest_mobile():
    release=api('releases/latest')
    assert namespace(release['tag_name'])=='mobile' and not release['draft'] and not release['prerelease']
    assert any(a['name'].endswith('.apk') for a in release['assets'])
    return release['tag_name']
def histories():
    r=call('api','--paginate',f'repos/{REPO}/releases?per_page=100','--jq','.[] | [.tag_name,.draft,.prerelease,.id] | @tsv').splitlines()
    t=call('api','--paginate',f'repos/{REPO}/git/matching-refs/tags/?per_page=100','--jq','.[] | [.ref,.object.type,.object.sha] | @tsv').splitlines()
    rs,ts=validated(r,t,'xfce')
    refs={line.split('\t')[0].removeprefix('refs/tags/'):line.split('\t')[2] for line in ts}
    return [(line.split('\t')[0],line.split('\t')[1]=='true',refs[line.split('\t')[0]],int(line.split('\t')[3])) for line in rs]
def version_tuple(v):return tuple(map(int,v.split('.')))
def names(v):return {f'ambient-sounds-xfce_{v}_{a}.deb' for a in ('amd64','arm64')}|{'SHA256SUMS','xfce-release.json'}
def filehash(file):
    assert 0<file.stat().st_size<=25_000_000
    with file.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def unique(pairs):
    out={}
    for k,v in pairs:
        assert k not in out
        out[k]=v
    return out
def manifest(directory,v,source):
    directory=pathlib.Path(directory)
    assets={a:filehash(directory/f'ambient-sounds-xfce_{v}_{a}.deb') for a in ('amd64','arm64')}
    return dict(schema=1,package='ambient-sounds-xfce',version=v,source_commit=source,sha256=assets)
def sums(m):
    return ''.join(f'{h}  ambient-sounds-xfce_{m["version"]}_{a}.deb\n' for a,h in sorted(m['sha256'].items()))
def verify(directory,v,source):
    d=pathlib.Path(directory);assert {p.name for p in d.iterdir()}==names(v)
    assert all(p.is_file() and not p.is_symlink() for p in d.iterdir())
    assert (d/'xfce-release.json').stat().st_size<=4096 and (d/'SHA256SUMS').stat().st_size<=1024
    m=json.loads((d/'xfce-release.json').read_text(),object_pairs_hook=unique)
    assert type(m['schema']) is int and m==manifest(d,v,source)
    assert (d/'SHA256SUMS').read_text()==sums(m)
    for a in ('amd64','arm64'):
        subprocess.run(['python3','-B','xfce/tests/verify-deb.py',str(d/f'ambient-sounds-xfce_{v}_{a}.deb'),a,v,source],check=True,timeout=30)
def asset_snapshot(data):
    assets=data['assets'];assert isinstance(assets,list) and len(assets)<=4
    snapshot={}
    for a in assets:
        assert type(a['id']) is int and a['id']>0 and type(a['size']) is int and 0<a['size']<=25_000_000
        assert type(a['digest']) is str and re.fullmatch('sha256:[0-9a-f]{64}',a['digest'])
        assert type(a['name']) is str and a['name'] not in snapshot
        snapshot[a['name']]=(a['id'],a['size'],a['digest'])
    assert len({v[0] for v in snapshot.values()})==len(snapshot)
    return snapshot
def release_data(tag,expected_id):
    # GitHub's by-tag endpoint can return 404 for a draft even when the
    # authenticated write-capable list contains it. Resolve exactly one
    # numeric release ID from the bounded complete list, then read by ID.
    assert namespace(tag)=='xfce' and type(expected_id) is int and expected_id>0
    rows=call('api','--paginate',f'repos/{REPO}/releases?per_page=100','--jq','.[] | [.tag_name,.id] | @tsv').splitlines()
    assert len(rows)<=10000 and all(len(line)<=256 for line in rows)
    parsed=[line.split('\t') for line in rows]
    assert all(len(r)==2 and re.fullmatch('[1-9][0-9]{0,19}',r[1]) for r in parsed)
    assert len({r[0] for r in parsed})==len(parsed) and len({r[1] for r in parsed})==len(parsed)
    matches=[int(r[1]) for r in parsed if r[0]==tag]
    assert matches==[expected_id],'Release missing, ambiguous or replaced in authenticated list'
    data=api('releases/'+str(expected_id))
    assert type(data['id']) is int and data['id']==expected_id and data['tag_name']==tag
    assert type(data['draft']) is bool and data['prerelease'] is False and type(data['immutable']) is bool
    assert set(asset_snapshot(data))<=names(tag.removeprefix('xfce-v'))
    return data
def asset_bytes(asset):
    assert type(asset['id']) is int and asset['id']>0 and 0<asset['size']<=25_000_000
    proc=subprocess.Popen(['timeout','--kill-after=5s','90s','gh','api','-H','Accept: application/octet-stream',f'repos/{REPO}/releases/assets/{asset["id"]}'],stdout=subprocess.PIPE,start_new_session=True)
    try:
        raw=proc.stdout.read(asset['size']+1)
        assert len(raw)==asset['size'] and not proc.stdout.read(1)
        assert proc.wait(timeout=5)==0
        assert asset['digest']=='sha256:'+hashlib.sha256(raw).hexdigest()
        return raw
    finally:strict.terminate_owned(proc)
def download(tag,release_id,filename,d,snapshot):
    data=release_data(tag,release_id)
    assert asset_snapshot(data)==snapshot and filename in snapshot
    matches=[a for a in data['assets'] if a['name']==filename]
    assert len(matches)==1 and filename in names(tag.removeprefix('xfce-v'))
    p=d/filename
    with p.open('xb') as out:out.write(asset_bytes(matches[0]))
    assert p.is_file() and not p.is_symlink()
def draft_data(tag,release_id,body,snapshot=None):
    data=release_data(tag,release_id)
    assert data['draft'] and data['target_commitish']==SOURCE and tag_ref(tag)==SOURCE
    assert data['body'] in (body,body.removesuffix('\n'))
    if snapshot is not None:assert asset_snapshot(data)==snapshot
    return data
def create_draft(tag,version,body):
    # Capture the ID from the creation response rather than resolving a tag
    # after creation and accidentally adopting a concurrently replaced draft.
    result=json.loads(call('api','--method','POST',f'repos/{REPO}/releases','-f','tag_name='+tag,'-f','target_commitish='+SOURCE,'-f','name=Ambient Sounds for Xfce '+version,'-f','body='+body,'-F','draft=true','-F','prerelease=false','-f','make_latest=false'))
    release_id=result['id']
    assert type(release_id) is int and release_id>0 and result['tag_name']==tag and result['draft'] is True
    assert asset_snapshot(result)=={}
    draft_data(tag,release_id,body,{})
    return release_id
def upload(tag,release_id,path,body,snapshot):
    draft_data(tag,release_id,body,snapshot)
    assert path.name in names(tag.removeprefix('xfce-v')) and path.name not in snapshot
    result=json.loads(call('api','--method','POST','-H','Content-Type: application/octet-stream','--input',str(path),f'https://uploads.github.com/repos/{REPO}/releases/{release_id}/assets?name={quote(path.name,safe="")}'))
    added=asset_snapshot({'assets':[result]})
    assert result['name']==path.name and result['size']==path.stat().st_size and result['digest']=='sha256:'+filehash(path)
    assert result['id'] not in {x[0] for x in snapshot.values()}
    updated={**snapshot,**added}
    draft_data(tag,release_id,body,updated)
    return updated
def publish_draft(tag,release_id,candidate,body,snapshot):
    draft_data(tag,release_id,body,snapshot)
    assert set(snapshot)==names(tag.removeprefix('xfce-v'))
    for name,(_,size,digest) in snapshot.items():
        p=candidate/name
        assert size==p.stat().st_size and digest=='sha256:'+filehash(p)
    result=json.loads(call('api','--method','PATCH',f'repos/{REPO}/releases/{release_id}','-F','draft=false','-f','make_latest=false'))
    assert type(result['id']) is int and result['id']==release_id and result['draft'] is False and result['tag_name']==tag
    assert asset_snapshot(result)==snapshot
def check_published(tag,source,release_id):
    data=release_data(tag,release_id);v=tag.removeprefix('xfce-v')
    snapshot=asset_snapshot(data)
    assert not data['draft'] and set(snapshot)==names(v)
    print(f'Historical release {tag}: GitHub-enforced immutability={data["immutable"]}; no-overwrite policy enforced by verifier',flush=True)
    assert api('compare/'+source+'...'+SOURCE)['status'] in ('ahead','identical')
    with tempfile.TemporaryDirectory() as tmp:
        d=pathlib.Path(tmp)
        for name,(_,size,digest) in snapshot.items():
            download(tag,release_id,name,d,snapshot)
            assert (d/name).stat().st_size==size
            assert digest=='sha256:'+filehash(d/name)
        verify(d,v,source)
    final=release_data(tag,release_id)
    assert not final['draft'] and asset_snapshot(final)==snapshot and tag_ref(tag)==source
def main():
    guard();latest_mobile()
    version=pathlib.Path('xfce/VERSION').read_text().strip()
    assert re.fullmatch(SEM,version);tag='xfce-v'+version
    candidate=pathlib.Path(sys.argv[1]).resolve()
    assert {p.name for p in candidate.iterdir()}==names(version)-{'SHA256SUMS','xfce-release.json'}
    m=manifest(candidate,version,SOURCE)
    (candidate/'xfce-release.json').write_text(json.dumps(m,sort_keys=True,indent=2)+'\n')
    (candidate/'SHA256SUMS').write_text(sums(m))
    verify(candidate,version,SOURCE)
    history=histories()
    # Only one unresolved desktop draft allowed, and only for this exact candidate.
    for old,draft,oldsource,old_id in history:
        if draft:assert old==tag and oldsource==SOURCE,'Unresolved desktop draft'
        else:
            check_published(old,oldsource,old_id)
            if old!=tag:assert version_tuple(old.removeprefix('xfce-v'))<version_tuple(version)
    existing=next((x for x in history if x[0]==tag),None)
    if existing and not existing[1]:
        print('Verified existing immutable desktop version; no new release')
        return
    guard()
    notes=pathlib.Path('xfce/CHANGELOG.md').read_text()
    # Date/content comes from the checked source; do not claim source candidate is a published release.
    heading=f'## {version} — source candidate'
    assert notes.count(heading)==1 and len(notes)<20000
    body=notes.replace(heading,f'## {version} — verified Xfce packages').replace(
        'This entry describes source changes, not a published Linux release or physical-device/audio result.',
        'Both packages passed native panel and null-sink tests; no physical-device/audio result is claimed.')
    with tempfile.TemporaryDirectory() as tmp:
        d=pathlib.Path(tmp)
        if not existing:
            # The validated complete history had no tag/release. Recheck before reserving exact commit.
            assert histories()==history
            guard()
            write('api','--method','POST',f'repos/{REPO}/git/refs','-f','ref=refs/tags/'+tag,'-f','sha='+SOURCE)
            assert tag_ref(tag)==SOURCE
            release_id=create_draft(tag,version,body)
        else:release_id=existing[3]
        data=draft_data(tag,release_id,body)
        snapshot=asset_snapshot(data)
        for filename,(_,size,digest) in snapshot.items():
            download(tag,release_id,filename,d,snapshot)
            assert (d/filename).read_bytes()==(candidate/filename).read_bytes()
            assert digest=='sha256:'+filehash(d/filename)
        for filename in sorted(names(version)-set(snapshot)):
            snapshot=upload(tag,release_id,candidate/filename,body,snapshot)
        final=d/'final';final.mkdir()
        draft_data(tag,release_id,body,snapshot);assert set(snapshot)==names(version)
        for filename,(_,size,digest) in snapshot.items():
            download(tag,release_id,filename,final,snapshot)
            assert (candidate/filename).read_bytes()==(final/filename).read_bytes()
            assert digest=='sha256:'+filehash(final/filename)
        verify(final,version,SOURCE)
        guard();assert tag_ref(tag)==SOURCE;assert (tag,True,SOURCE,release_id) in histories()
        mobile_before=latest_mobile()
        publish_draft(tag,release_id,candidate,body,snapshot)
        mobile_after=latest_mobile()
        assert version_tuple(mobile_after[1:])>=version_tuple(mobile_before[1:])
        assert tag_ref(tag)==SOURCE
        finaldata=release_data(tag,release_id)
        assert not finaldata['draft'] and finaldata['body'] in (body,body.removesuffix('\n'))
        assert asset_snapshot(finaldata)==snapshot and set(snapshot)==names(version)
        for a in finaldata['assets']:assert a['digest']=='sha256:'+filehash(candidate/a['name'])
        print(finaldata['html_url'],'mobile latest remains',mobile_after,'GitHub-enforced immutability=',finaldata['immutable'],'; workflow policy forbids overwrites',flush=True)
if __name__=='__main__':main()
