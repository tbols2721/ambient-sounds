"""Bounded binary container readers. No archive path extraction or extension processing."""
import hashlib,io,os,pathlib,signal,stat,tarfile,zipfile
BLOCK=512
MAX_ZIP=27_000_000
MAX_DEB=25_000_000
def exact(stream,n):
    assert type(n) is int and 0<=n<=MAX_ZIP
    data=stream.read(n)
    assert len(data)==n,'Truncated archive'
    return data
def terminate_owned(proc):
    # All callers start a new session. If wait has not reaped the leader, its
    # process-group identity cannot have been recycled. Kill the whole owned
    # group, including any decompressor/download child, not just the wrapper.
    if proc.returncode is None:
        try:os.killpg(proc.pid,signal.SIGKILL)
        except ProcessLookupError:pass
        proc.wait(timeout=5)
    if proc.stdout:proc.stdout.close()
def expected_control(version,arch):
    return f"""Package: ambient-sounds-xfce
Version: {version}
Architecture: {arch}
Section: sound
Priority: optional
Maintainer: Ambient Sounds contributors <tbols2721@users.noreply.github.com>
Depends: xfce4-panel (>= 4.18), libxfce4panel-2.0-4 (>= 4.18), libgtk-3-0t64 (>= 3.24), libglib2.0-0t64 (>= 2.72), libatk1.0-0t64, libc6 (>= 2.34), default-jre-headless | java17-runtime-headless, ffmpeg, pulseaudio-utils
Homepage: https://github.com/tbols2721/ambient-sounds
Description: Offline Ambient Sounds plugin for the Xfce panel
 A native panel control for continuous original rail/noise and
 two verified CC0 cabin recordings. No autoplay or recording.
""".encode()
def verify_control(raw,version,arch):
    assert raw==expected_control(version,arch),'Unexpected Debian control stanza'
def allowed_dirs(files):
    return {str(parent) for name in files for parent in pathlib.PurePosixPath(name).parents}
def read_tar(stream,expected,limit):
    """Read only direct fixed regular files and directory headers, with no PAX/GNU extensions."""
    files={};directories=set();seen=set();total=0
    dirs=allowed_dirs(expected)
    def read(n):
        nonlocal total
        assert n>=0 and total+n<=limit,'Archive aggregate cap exceeded'
        total+=n
        return exact(stream,n)
    while True:
        header=read(BLOCK)
        if header==b'\0'*BLOCK:
            assert read(BLOCK)==b'\0'*BLOCK,'Missing end-of-archive marker'
            # Standard GNU tar block padding, not an appended second archive.
            while True:
                padding=stream.read(BLOCK)
                if not padding:break
                total+=len(padding)
                assert total<=limit and padding==b'\0'*BLOCK,'Nonzero or excess trailing data'
            break
        # Reject extension types before TarInfo interprets content. In particular
        # never let a PAX long-path or sparse header consume arbitrary allocations.
        assert header[156:157] in (b'0',b'\0',b'5'),'Unsupported archive member type'
        namefield=header[:100]
        assert b'\0' not in namefield or not namefield.split(b'\0',1)[1].strip(b'\0'),'Aliased member name'
        # POSIX USTAR prefix can also alias a visible filename through a NUL.
        # GNU tar uses this region for different fields, not a path prefix.
        if header[257:263]==b'ustar\0':
            prefix=header[345:500]
            assert b'\0' not in prefix or not prefix.split(b'\0',1)[1].strip(b'\0'),'Aliased USTAR prefix'
        m=tarfile.TarInfo.frombuf(header,'utf-8','strict')
        name=m.name.removeprefix('./').rstrip('/')
        assert name not in seen and len(seen)<len(expected)+len(dirs),'Duplicate or excessive member'
        seen.add(name)
        assert m.uid==0 and m.gid==0,'Non-root archive ownership'
        if m.isdir():
            assert name in dirs and m.size==0 and m.mode==0o755,'Unexpected directory'
            directories.add(name)
        else:
            assert m.isreg() and name in expected,'Unexpected file'
            mode,size=expected[name]
            assert m.mode==mode and 0<=m.size<=size,'Unexpected mode or size'
            files[name]=(mode,read(m.size))
            padding=read((-m.size)%BLOCK)
            assert not padding.strip(b'\0'),'Nonzero member padding'
    assert set(files)==set(expected) and directories==dirs,'Incomplete package inventory'
    return files
def checked_zip(raw,metadata,name,*,minimum=17_000_000,maximum=MAX_DEB):
    assert 0<len(raw)<=MAX_ZIP and len(raw)==metadata['size_in_bytes']
    assert metadata['digest']=='sha256:'+hashlib.sha256(raw).hexdigest(),'Artifact ZIP digest differs'
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        members=z.infolist()
        assert len(members)==1,'Artifact must contain exactly one package'
        m=members[0]
        assert m.filename==name and m.orig_filename==name and '\0' not in m.orig_filename
        assert not m.is_dir() and not m.flag_bits&1 and m.compress_type in (zipfile.ZIP_STORED,zipfile.ZIP_DEFLATED)
        assert stat.S_IFMT(m.external_attr>>16) in (0,stat.S_IFREG)
        assert minimum<m.file_size<maximum
        with z.open(m) as stream:
            out=exact(stream,m.file_size)
            assert not stream.read(1)
        return out
