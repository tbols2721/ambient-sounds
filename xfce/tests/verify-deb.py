#!/usr/bin/env python3
"""Check complete package identity and payload; never install or run anything from the package."""
import hashlib, pathlib, re, struct, subprocess, sys, tarfile, zipfile, io
path, arch, version, source = sys.argv[1:]
p=pathlib.Path(path)
assert arch in ('amd64','arm64') and re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)',version) and re.fullmatch(r'[a-f0-9]{40}',source)
assert p.name==f'ambient-sounds-xfce_{version}_{arch}.deb' and 17_000_000<p.stat().st_size<25_000_000
field=lambda name:subprocess.check_output(['dpkg-deb','--field',str(p),name],text=True).strip()
assert field('Package')=='ambient-sounds-xfce' and field('Version')==version and field('Architecture')==arch
depends=field('Depends')
assert 'xfce4-panel (>= 4.18)' in depends and 'pulseaudio-utils' in depends and 'ffmpeg' in depends and 'default-jre-headless | java17-runtime-headless' in depends
def tar(kind):
    proc=subprocess.Popen(['dpkg-deb',kind,str(p)],stdout=subprocess.PIPE)
    files={}
    try:
        with tarfile.open(fileobj=proc.stdout,mode='r|') as tf:
            seen=set()
            for m in tf:
                name=m.name.removeprefix('./').rstrip('/')
                assert name not in seen, name
                seen.add(name)
                assert not name.startswith('/') and '..' not in name.split('/') and m.uid==0 and m.gid==0
                assert m.isdir() or m.isfile(),name
                assert m.mode&0o6022==0,name # no setuid/setgid, group write or world write
                if m.isfile():
                    assert m.size<=10_000_000
                    files[name]=(m.mode,tf.extractfile(m).read())
        assert proc.wait()==0
        return files
    finally:
        if proc.poll() is None:proc.kill();proc.wait()
ctl=tar('--ctrl-tarfile');assert set(ctl)=={'control'} and ctl['control'][0]==0o644
data=tar('--fsys-tarfile')
multi={'amd64':'x86_64-linux-gnu','arm64':'aarch64-linux-gnu'}[arch]
plugin=f'usr/lib/{multi}/xfce4/panel/plugins/libambient-sounds.so'
jar='usr/lib/ambient-sounds-xfce/player.jar'
desktop='usr/share/xfce4/panel/plugins/ambient-sounds.desktop'
prefix='usr/share/ambient-sounds-xfce/'
doc='usr/share/doc/ambient-sounds-xfce/'
recordings={'aircraft-737.flac':'813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a','aircraft-a320.flac':'8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3'}
expected={plugin,jar,desktop,prefix+'SOURCE',*(prefix+'audio/'+f for f in recordings),*(doc+f for f in ['README.md','CHANGELOG.md','audio-library.md','copyright'])}
assert set(data)==expected,(set(data)-expected,expected-set(data))
assert data[plugin][0]==0o755 and all(m==0o644 for n,(m,b) in data.items() if n!=plugin)
elf=data[plugin][1]
assert elf[:6]==b'\x7fELF\x02\x01' and struct.unpack_from('<H',elf,18)[0]=={'amd64':62,'arm64':183}[arch]
assert struct.unpack_from('<H',elf,16)[0]==3 # ELF shared object
assert data[prefix+'SOURCE'][1]==(source+'\n').encode()
for name,h in recordings.items():assert hashlib.sha256(data[prefix+'audio/'+name][1]).hexdigest()==h
assert data[desktop][1]==pathlib.Path('xfce/ambient-sounds.desktop').read_bytes()
for name,origin in [('README.md','xfce/README.md'),('CHANGELOG.md','xfce/CHANGELOG.md'),('audio-library.md','docs/audio-library.md'),('copyright','xfce/copyright')]:
    assert data[doc+name][1]==pathlib.Path(origin).read_bytes()
with zipfile.ZipFile(io.BytesIO(data[jar][1])) as z:
    members=z.infolist()
    assert len({m.filename for m in members})==len(members) and all(m.orig_filename==m.filename and '\x00' not in m.filename for m in members)
    expectedclasses={'Ambience','Ambience$Sound','Ambience$Source','Ambience$NoiseSource','RailSource','PcmLoop','RecordingSpec','DesktopPlayer'}
    assert {m.filename.rsplit('/',1)[-1].removesuffix('.class') for m in members if m.filename.endswith('.class')}==expectedclasses
    assert all(m.filename in ('META-INF/','META-INF/MANIFEST.MF') or m.filename.startswith('io/github/tbols2721/ambientsounds/') and m.filename.endswith('.class') for m in members)
print(f'Exact {arch} ELF/package/source, bounded payload, original audio, no maintainer scripts verified: {p.name}')
