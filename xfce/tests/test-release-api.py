#!/usr/bin/env python3
"""Pure, mocked numeric release API contract tests; no credential or remote mutations."""
import hashlib,importlib.util,json,os,pathlib,tempfile,unittest
from unittest.mock import patch
env=dict(GITHUB_REPOSITORY='tbols2721/ambient-sounds',GITHUB_SHA='a'*40,GITHUB_EVENT_NAME='push',GITHUB_REF='refs/heads/main')
spec=importlib.util.spec_from_file_location('release_test',pathlib.Path(__file__).resolve().parents[1]/'release.py')
with patch.dict(os.environ,env):
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
TAG='xfce-v0.1.0';ID=507103217
class NumericRelease(unittest.TestCase):
    def setUp(self):
        self.raw=b'synthetic'
        self.asset=dict(id=123,name='SHA256SUMS',size=len(self.raw),digest='sha256:'+hashlib.sha256(self.raw).hexdigest())
        self.data=dict(id=ID,tag_name=TAG,draft=True,prerelease=False,immutable=False,target_commitish=m.SOURCE,body='notes\n',assets=[self.asset])
    def test_lookup_draft_by_numeric_id(self):
        with patch.object(m,'call',return_value=f'v0.2.1\t5\n{TAG}\t{ID}\n') as listed,patch.object(m,'api',return_value=self.data) as get:
            self.assertEqual(m.release_data(TAG),self.data);get.assert_called_once_with(f'releases/{ID}')
            self.assertIn('--paginate',listed.call_args.args)
    def test_missing_duplicate_invalid_or_wrong_identity(self):
        for row in (f'v0.2.1\t5\n',f'{TAG}\t{ID}\n{TAG}\t{ID}\n',f'{TAG}\t0\n'):
            with patch.object(m,'call',return_value=row),patch.object(m,'api') as get:
                with self.assertRaises(AssertionError):m.release_data(TAG)
                get.assert_not_called()
        with patch.object(m,'call',return_value=f'{TAG}\t{ID}\n'),patch.object(m,'api',return_value=dict(self.data,id=999)):
            with self.assertRaises(AssertionError):m.release_data(TAG)
    def test_download_numeric_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as tmp,patch.object(m,'release_data',return_value=self.data),patch.object(m,'asset_bytes',return_value=self.raw) as read:
            d=pathlib.Path(tmp);m.download(TAG,'SHA256SUMS',d);read.assert_called_once_with(self.asset)
            self.assertEqual((d/'SHA256SUMS').read_bytes(),self.raw)
            with self.assertRaises(FileExistsError):m.download(TAG,'SHA256SUMS',d)
    def test_upload_and_publish_only_existing_draft_numeric(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=pathlib.Path(tmp)/'SHA256SUMS';p.write_bytes(self.raw)
            with patch.object(m,'release_data',return_value=dict(self.data,assets=[])),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call',return_value=json.dumps(self.asset)) as post:
                m.upload(TAG,p,'notes\n')
                self.assertIn(f'https://uploads.github.com/repos/{m.REPO}/releases/{ID}/assets?name=SHA256SUMS',post.call_args.args)
            with patch.object(m,'release_data',return_value=self.data),patch.object(m,'call') as post:
                with self.assertRaises(AssertionError):m.upload(TAG,p,'notes\n')
                post.assert_not_called()
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp);assets=[]
            for i,name in enumerate(sorted(m.names('0.1.0'))):
                p=root/name;p.write_bytes(self.raw);assets.append(dict(self.asset,id=i+1,name=name))
            complete=dict(self.data,assets=assets)
            with patch.object(m,'release_data',return_value=complete),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call',return_value=json.dumps(dict(complete,draft=False))) as publish:
                m.publish_draft(TAG,root,'notes\n')
                self.assertEqual(publish.call_args.args,('api','--method','PATCH',f'repos/{m.REPO}/releases/{ID}','-F','draft=false','-f','make_latest=false'))
            for changed in (dict(complete,assets=assets[:-1]),dict(complete,body='wrong'),dict(complete,assets=[dict(assets[0],digest='sha256:'+'a'*64)]+assets[1:])):
                with patch.object(m,'release_data',return_value=changed),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call') as publish:
                    with self.assertRaises(AssertionError): m.publish_draft(TAG,root,'notes\n')
                    publish.assert_not_called()
if __name__=='__main__':unittest.main()
