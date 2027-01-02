#!/usr/bin/env python3
import hashlib,importlib.util,io,pathlib,stat,subprocess,tarfile,unittest,zipfile
spec=importlib.util.spec_from_file_location('strict',pathlib.Path(__file__).with_name('strict-package.py'));m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
def tar(entries):
    b=io.BytesIO()
    with tarfile.open(fileobj=b,mode='w',format=tarfile.GNU_FORMAT) as t:
        for name,kind,mode,data in entries:
            info=tarfile.TarInfo(name);info.type=kind;info.mode=mode;info.size=len(data)
            t.addfile(info,io.BytesIO(data))
    return b.getvalue()
DIR=('./',tarfile.DIRTYPE,0o755,b'')
FILE=('./control',tarfile.REGTYPE,0o644,b'good')
def zipped(entries):
    b=io.BytesIO()
    with zipfile.ZipFile(b,'w',compression=zipfile.ZIP_DEFLATED) as z:
        for name,content,kind in entries:
            i=zipfile.ZipInfo(name);i.external_attr=(kind|0o644)<<16;i.create_system=3
            z.writestr(i,content)
    return b.getvalue()
def meta(raw):return dict(size_in_bytes=len(raw),digest='sha256:'+hashlib.sha256(raw).hexdigest())
class ArchivePolicy(unittest.TestCase):
    def read(self,raw,limit=20_000):return m.read_tar(io.BytesIO(raw),{'control':(0o644,4)},limit)
    def test_tar_exact(self):self.assertEqual(self.read(tar([DIR,FILE])),{'control':(0o644,b'good')})
    def test_tar_rejects_before_payload(self):
        for extra in [('./unknown',tarfile.REGTYPE,0o644,b'x'*1000),('./extra',tarfile.DIRTYPE,0o755,b''),('./control',tarfile.REGTYPE,0o644,b'good'),('./bad',tarfile.SYMTYPE,0o777,b''),('a'*150,tarfile.REGTYPE,0o644,b'x')]:
            with self.subTest(extra=extra[0]):
                raw=tar([DIR,FILE,extra]);stream=io.BytesIO(raw)
                with self.assertRaises((AssertionError,tarfile.TarError)):m.read_tar(stream,{'control':(0o644,4)},20_000)
                self.assertLessEqual(stream.tell(),2048)
    def test_invalid_mode_size_and_aggregate(self):
        for changed in [('./control',tarfile.REGTYPE,0o4755,b'good'),('./control',tarfile.REGTYPE,0o644,b'excess')]:
            with self.assertRaises(AssertionError):self.read(tar([DIR,changed]))
        with self.assertRaises(AssertionError):self.read(tar([DIR,FILE]),limit=2048)
        with self.assertRaises(AssertionError):self.read(tar([DIR,FILE])+b'\0'*512+b'X'*512)
    def test_exact_control_rejects_side_effect_fields(self):
        raw=m.expected_control('0.1.0','amd64')
        m.verify_control(raw,'0.1.0','amd64')
        for field in (b'Pre-Depends: unexpected',b'Conflicts: desktop',b'Replaces: other',b'Essential: yes',b'Package: alias'):
            with self.assertRaises(AssertionError):m.verify_control(raw+field+b'\n','0.1.0','amd64')
    def test_ustar_prefix_alias(self):
        b=io.BytesIO()
        with tarfile.open(fileobj=b,mode='w',format=tarfile.USTAR_FORMAT) as t:
            info=tarfile.TarInfo('control');info.mode=0o644;info.size=4;t.addfile(info,io.BytesIO(b'good'))
        raw=bytearray(b.getvalue())
        raw[345:349]=b'\0abc'
        raw[148:156]=b' '*8
        raw[148:156]=f'{sum(raw[:512]):06o}\0 '.encode()
        with self.assertRaisesRegex(AssertionError,'Aliased USTAR prefix'):self.read(bytes(raw))
    def test_owned_timeout_cleanup(self):
        p=subprocess.Popen(['timeout','--kill-after=1s','60s','sleep','60'],stdout=subprocess.PIPE,start_new_session=True)
        m.terminate_owned(p)
        self.assertIsNotNone(p.returncode)
        self.assertTrue(p.stdout.closed)
    def test_zip_exact(self):
        raw=zipped([('package.deb',b'abc',stat.S_IFREG)])
        self.assertEqual(m.checked_zip(raw,meta(raw),'package.deb',minimum=0,maximum=10),b'abc')
    def test_zip_reject_digest_size_and_member(self):
        valid=zipped([('package.deb',b'abc',stat.S_IFREG)])
        for changed in (dict(meta(valid),digest='sha256:'+'0'*64),dict(meta(valid),size_in_bytes=1)):
            with self.assertRaises(AssertionError):m.checked_zip(valid,changed,'package.deb',minimum=0,maximum=10)
        for entries in [[('other.deb',b'abc',stat.S_IFREG)],[('package.deb',b'abc',stat.S_IFLNK)],[('package.deb',b'abc',stat.S_IFREG),('extra',b'a',stat.S_IFREG)],[('package.deb',b'x'*11,stat.S_IFREG)]]:
            raw=zipped(entries)
            with self.assertRaises(AssertionError):m.checked_zip(raw,meta(raw),'package.deb',minimum=0,maximum=10)
        # Patch central and local equal-length filenames to embedded NUL aliases.
        raw=zipped([('package.debXX',b'abc',stat.S_IFREG)]).replace(b'package.debXX',b'package.deb\0X')
        with self.assertRaises(AssertionError):m.checked_zip(raw,meta(raw),'package.deb',minimum=0,maximum=10)
if __name__=='__main__':unittest.main()
