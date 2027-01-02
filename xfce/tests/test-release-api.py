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
        self.snapshot=m.asset_snapshot(self.data)
    def test_lookup_draft_by_numeric_id(self):
        with patch.object(m,'call',return_value=f'v0.2.1\t5\n{TAG}\t{ID}\n') as listed,patch.object(m,'api',return_value=self.data) as get:
            self.assertEqual(m.release_data(TAG,ID),self.data);get.assert_called_once_with(f'releases/{ID}')
            self.assertIn('--paginate',listed.call_args.args)
    def test_missing_duplicate_invalid_or_swapped_release_identity(self):
        for row in (f'v0.2.1\t5\n',f'{TAG}\t{ID}\n{TAG}\t{ID}\n',f'{TAG}\t0\n',f'{TAG}\t{ID+1}\n'):
            with patch.object(m,'call',return_value=row),patch.object(m,'api') as get:
                with self.assertRaises(AssertionError):m.release_data(TAG,ID)
                get.assert_not_called()
        for bad in (True,999):
            with patch.object(m,'call',return_value=f'{TAG}\t{ID}\n'),patch.object(m,'api',return_value=dict(self.data,id=bad)):
                with self.assertRaises(AssertionError):m.release_data(TAG,ID)
    def test_asset_identity_validation(self):
        for bad in (dict(self.asset,id=True),dict(self.asset,id=0),dict(self.asset,size=True),dict(self.asset,digest='unknown')):
            with self.assertRaises(AssertionError):m.asset_snapshot({'assets':[bad]})
        for duplicate in (self.asset,dict(self.asset,name='xfce-release.json')):
            with self.assertRaises(AssertionError):m.asset_snapshot({'assets':[self.asset,duplicate]})
    def test_download_numeric_and_no_overwrite_or_asset_swap(self):
        with tempfile.TemporaryDirectory() as tmp,patch.object(m,'release_data',return_value=self.data) as get,patch.object(m,'asset_bytes',return_value=self.raw) as read:
            d=pathlib.Path(tmp);m.download(TAG,ID,'SHA256SUMS',d,self.snapshot);read.assert_called_once_with(self.asset);get.assert_called_once_with(TAG,ID)
            self.assertEqual((d/'SHA256SUMS').read_bytes(),self.raw)
            with self.assertRaises(FileExistsError):m.download(TAG,ID,'SHA256SUMS',d,self.snapshot)
        with tempfile.TemporaryDirectory() as tmp,patch.object(m,'release_data',return_value=dict(self.data,assets=[dict(self.asset,id=124)])),patch.object(m,'asset_bytes') as read:
            with self.assertRaises(AssertionError):m.download(TAG,ID,'SHA256SUMS',pathlib.Path(tmp),self.snapshot)
            read.assert_not_called()
    def test_creation_response_pins_numeric_id(self):
        empty=dict(self.data,assets=[])
        with patch.object(m,'call',return_value=json.dumps(empty)) as post,patch.object(m,'draft_data',return_value=empty) as read:
            self.assertEqual(m.create_draft(TAG,'0.1.0','notes\n'),ID)
            read.assert_called_once_with(TAG,ID,'notes\n',{})
            self.assertIn('-f',post.call_args.args)
    def test_upload_only_existing_draft_numeric_and_snapshot(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=pathlib.Path(tmp)/'SHA256SUMS';p.write_bytes(self.raw)
            empty=dict(self.data,assets=[])
            with patch.object(m,'release_data',side_effect=[empty,self.data]) as read,patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call',return_value=json.dumps(self.asset)) as post:
                self.assertEqual(m.upload(TAG,ID,p,'notes\n',{}),self.snapshot)
                self.assertTrue(all(x.args==(TAG,ID) for x in read.call_args_list))
                self.assertIn(f'https://uploads.github.com/repos/{m.REPO}/releases/{ID}/assets?name=SHA256SUMS',post.call_args.args)
            with patch.object(m,'release_data',return_value=self.data),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call') as post:
                with self.assertRaises(AssertionError):m.upload(TAG,ID,p,'notes\n',self.snapshot)
                post.assert_not_called()
    def test_publish_only_pinned_draft_and_asset_ids(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp);assets=[]
            for i,name in enumerate(sorted(m.names('0.1.0'))):
                p=root/name;p.write_bytes(self.raw);assets.append(dict(self.asset,id=i+1,name=name))
            complete=dict(self.data,assets=assets);snapshot=m.asset_snapshot(complete)
            with patch.object(m,'release_data',return_value=complete) as get,patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call',return_value=json.dumps(dict(complete,draft=False))) as publish:
                m.publish_draft(TAG,ID,root,'notes\n',snapshot);get.assert_called_once_with(TAG,ID)
                self.assertEqual(publish.call_args.args,('api','--method','PATCH',f'repos/{m.REPO}/releases/{ID}','-F','draft=false','-f','make_latest=false'))
            swapped=[dict(assets[0],id=99)]+assets[1:]
            for changed in (dict(complete,assets=assets[:-1]),dict(complete,body='wrong'),dict(complete,assets=[dict(assets[0],digest='sha256:'+'a'*64)]+assets[1:]),dict(complete,assets=swapped)):
                with patch.object(m,'release_data',return_value=changed),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call') as publish:
                    with self.assertRaises(AssertionError): m.publish_draft(TAG,ID,root,'notes\n',snapshot)
                    publish.assert_not_called()
            # A provider response that changes a pinned asset identity is not success.
            with patch.object(m,'release_data',return_value=complete),patch.object(m,'tag_ref',return_value=m.SOURCE),patch.object(m,'call',return_value=json.dumps(dict(complete,draft=False,assets=swapped))):
                with self.assertRaises(AssertionError):m.publish_draft(TAG,ID,root,'notes\n',snapshot)
if __name__=='__main__':unittest.main()
