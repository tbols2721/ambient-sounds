#!/usr/bin/env python3
"""Check complete package identity and payload; never install or run anything from the package."""
import hashlib, pathlib, re, struct, subprocess, sys, zipfile, io, importlib.util
spec=importlib.util.spec_from_file_location("strict_package",pathlib.Path(__file__).with_name("strict-package.py"));strict=importlib.util.module_from_spec(spec);spec.loader.exec_module(strict)
path, arch, version, source = sys.argv[1:]
p=pathlib.Path(path)
assert arch in ('amd64','arm64') and re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)',version) and re.fullmatch(r'[a-f0-9]{40}',source)
assert p.name==f'ambient-sounds-xfce_{version}_{arch}.deb' and 17_000_000<p.stat().st_size<25_000_000
def tar(kind,expected,limit):
    proc=subprocess.Popen(['timeout','--kill-after=5s','30s','dpkg-deb',kind,str(p)],stdout=subprocess.PIPE,start_new_session=True)
    try:
        files=strict.read_tar(proc.stdout,expected,limit)
        assert proc.wait(timeout=5)==0
        return files
    finally:
        strict.terminate_owned(proc)
# Validate control archive before using dpkg-deb field parsing.
ctl=tar('--ctrl-tarfile',{'control':(0o644,16_384)},65_536)
strict.verify_control(ctl['control'][1],version,arch)
field=lambda name:subprocess.check_output(['dpkg-deb','--field',str(p),name],text=True,timeout=15).strip()
assert field('Package')=='ambient-sounds-xfce' and field('Version')==version and field('Architecture')==arch
depends=field('Depends')
assert depends == 'xfce4-panel (>= 4.18), libxfce4panel-2.0-4 (>= 4.18), libgtk-3-0t64 (>= 3.24), libglib2.0-0t64 (>= 2.72), libatk1.0-0t64, libc6 (>= 2.34), default-jre-headless | java17-runtime-headless, ffmpeg, pulseaudio-utils'
assert field('Maintainer')=='Ambient Sounds contributors <tbols2721@users.noreply.github.com>'
multi={'amd64':'x86_64-linux-gnu','arm64':'aarch64-linux-gnu'}[arch]
plugin=f'usr/lib/{multi}/xfce4/panel/plugins/libambient-sounds.so'
jar='usr/lib/ambient-sounds-xfce/player.jar'
desktop='usr/share/xfce4/panel/plugins/ambient-sounds.desktop'
prefix='usr/share/ambient-sounds-xfce/'
doc='usr/share/doc/ambient-sounds-xfce/'
recordings={'aircraft-737.flac':'813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a','aircraft-a320.flac':'8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3'}
expected={plugin,jar,desktop,prefix+'SOURCE',*(prefix+'audio/'+f for f in recordings),*(doc+f for f in ['README.md','CHANGELOG.md','audio-library.md','copyright'])}
limits={n:(0o755 if n==plugin else 0o644,10_000_000 if n.startswith(prefix+'audio/') else 1_000_000 if n in (plugin,jar) else 131_072) for n in expected}
data=tar('--fsys-tarfile',limits,25_000_000)
elf=data[plugin][1]
assert elf[:6]==b'\x7fELF\x02\x01' and struct.unpack_from('<H',elf,18)[0]=={'amd64':62,'arm64':183}[arch]
assert struct.unpack_from('<H',elf,16)[0]==3 # ELF shared object
assert data[prefix+'SOURCE'][1]==(source+'\n').encode()
for name,h in recordings.items():assert hashlib.sha256(data[prefix+'audio/'+name][1]).hexdigest()==h
def source_bytes(name):return subprocess.check_output(['git','show',source+':'+name])
assert data[desktop][1]==source_bytes('xfce/ambient-sounds.desktop')
for name,origin in [('README.md','xfce/README.md'),('CHANGELOG.md','xfce/CHANGELOG.md'),('audio-library.md','docs/audio-library.md'),('copyright','xfce/copyright')]:
    assert data[doc+name][1]==source_bytes(origin)
with zipfile.ZipFile(io.BytesIO(data[jar][1])) as z:
    members=z.infolist()
    assert len({m.filename for m in members})==len(members) and all(m.orig_filename==m.filename and '\x00' not in m.filename for m in members)
    expectedclasses={'Ambience','Ambience$Sound','Ambience$Source','Ambience$NoiseSource','RailSource','PcmLoop','RecordingSpec','DesktopPlayer'}
    assert {m.filename.rsplit('/',1)[-1].removesuffix('.class') for m in members if m.filename.endswith('.class')}==expectedclasses
    assert all(m.filename in ('META-INF/','META-INF/MANIFEST.MF') or m.filename.startswith('io/github/tbols2721/ambientsounds/') and m.filename.endswith('.class') for m in members)
print(f'Exact {arch} ELF/package/source, bounded payload, original audio, no maintainer scripts verified: {p.name}')
