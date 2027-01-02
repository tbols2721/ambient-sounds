#!/usr/bin/env python3
"""Publish only exact locally verified, same-run Xfce artifacts on protected main.
No signing secrets. Namespace and release history fail closed, no overwrites.
"""
import hashlib,json,os,pathlib,re,subprocess,sys,tempfile
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/'release'))
from namespaces import validated,namespace,SEM
REPO=os.environ['GITHUB_REPOSITORY']
SOURCE=os.environ['GITHUB_SHA']
assert REPO=='tbols2721/ambient-sounds' and re.fullmatch('[0-9a-f]{40}',SOURCE)
assert os.environ['GITHUB_EVENT_NAME']=='push' and os.environ['GITHUB_REF']=='refs/heads/main'
def call(*args):return subprocess.check_output(['gh',*args],text=True,timeout=180)
def write(*args):subprocess.run(['gh',*args],check=True,timeout=180)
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
    return [(line.split('\t')[0],line.split('\t')[1]=='true',refs[line.split('\t')[0]]) for line in rs]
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
def release_data(tag):
    data=api('releases/tags/'+tag)
    assert data['tag_name']==tag and not data['prerelease'] and type(data['immutable']) is bool
    assets=data['assets'];assert len({a['name'] for a in assets})==len(assets)
    expected=names(tag.removeprefix('xfce-v'))
    assert all(a['name'] in expected and 0<a['size']<=25_000_000 for a in assets)
    return data
def download(tag,filename,d):
    write('release','download',tag,'--repo',REPO,'--pattern',filename,'--dir',str(d))
    p=d/filename;assert p.is_file() and not p.is_symlink()
def check_published(tag,source):
    data=release_data(tag);v=tag.removeprefix('xfce-v')
    assert not data['draft'] and {a['name'] for a in data['assets']}==names(v)
    print(f'Historical release {tag}: GitHub-enforced immutability={data["immutable"]}; no-overwrite policy enforced by verifier',flush=True)
    assert api('compare/'+source+'...'+SOURCE)['status'] in ('ahead','identical')
    with tempfile.TemporaryDirectory() as tmp:
        d=pathlib.Path(tmp)
        for a in data['assets']:
            download(tag,a['name'],d)
            assert (d/a['name']).stat().st_size==a['size']
            assert a['digest']=='sha256:'+filehash(d/a['name'])
        verify(d,v,source)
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
    for old,draft,oldsource in history:
        if draft:assert old==tag and oldsource==SOURCE,'Unresolved desktop draft'
        else:
            check_published(old,oldsource)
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
        d=pathlib.Path(tmp);note=d/'notes.md';note.write_text(body)
        if not existing:
            # The validated complete history had no tag/release. Recheck before reserving exact commit.
            assert histories()==history
            guard()
            write('api','--method','POST',f'repos/{REPO}/git/refs','-f','ref=refs/tags/'+tag,'-f','sha='+SOURCE)
            assert tag_ref(tag)==SOURCE
            write('release','create',tag,'--repo',REPO,'--verify-tag','--target',SOURCE,'--draft','--latest=false','--title','Ambient Sounds for Xfce '+version,'--notes-file',str(note))
        data=release_data(tag);assert data['draft'] and tag_ref(tag)==SOURCE
        assert data['body'] in (body,body.removesuffix('\n'))
        for a in data['assets']:
            download(tag,a['name'],d)
            assert (d/a['name']).read_bytes()==(candidate/a['name']).read_bytes()
            assert a['digest']=='sha256:'+filehash(d/a['name'])
        present={a['name'] for a in data['assets']}
        for filename in sorted(names(version)-present):
            write('release','upload',tag,'--repo',REPO,str(candidate/filename))
        final=d/'final';final.mkdir()
        data=release_data(tag);assert data['draft'] and {a['name'] for a in data['assets']}==names(version)
        assert data['body'] in (body,body.removesuffix('\n'))
        for a in data['assets']:
            download(tag,a['name'],final)
            assert (candidate/a['name']).read_bytes()==(final/a['name']).read_bytes()
            assert a['digest']=='sha256:'+filehash(final/a['name'])
        verify(final,version,SOURCE)
        guard();assert tag_ref(tag)==SOURCE;assert (tag,True,SOURCE) in histories()
        mobile_before=latest_mobile()
        write('release','edit',tag,'--repo',REPO,'--draft=false','--latest=false')
        mobile_after=latest_mobile()
        assert version_tuple(mobile_after[1:])>=version_tuple(mobile_before[1:])
        assert tag_ref(tag)==SOURCE
        finaldata=release_data(tag)
        assert not finaldata['draft'] and finaldata['body'] in (body,body.removesuffix('\n'))
        assert {a['name'] for a in finaldata['assets']}==names(version)
        for a in finaldata['assets']:assert a['digest']=='sha256:'+filehash(candidate/a['name'])
        print(finaldata['html_url'],'mobile latest remains',mobile_after,'GitHub-enforced immutability=',finaldata['immutable'],'; workflow policy forbids overwrites',flush=True)
if __name__=='__main__':main()
