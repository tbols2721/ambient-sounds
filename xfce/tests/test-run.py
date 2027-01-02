#!/usr/bin/env python3
import copy,importlib.util,pathlib,unittest
p=pathlib.Path(__file__).with_name('verify-run.py')
spec=importlib.util.spec_from_file_location('verify_run',p);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class ExactRun(unittest.TestCase):
    def setUp(self):
        self.repo='tbols2721/ambient-sounds';self.sha='a'*40;self.runid=123;self.attempt=2
        self.run=dict(id=self.runid,run_attempt=self.attempt,head_sha=self.sha,event='push',head_branch='main',head_repository={'full_name':self.repo,'id':1520301821},repository={'id':1520301821})
        self.jobs=[dict(name=f'Xfce {a} package and native acceptance',head_sha=self.sha,run_id=self.runid,run_attempt=self.attempt,status='completed',conclusion='success') for a in ('amd64','arm64')]
        self.assets=[dict(name=f'xfce-package-{a}-{self.runid}-{self.attempt}',expired=False,size_in_bytes=19000000,digest='sha256:'+'f'*64,id=i+100,workflow_run={'id':self.runid,'head_sha':self.sha,'head_branch':'main','head_repository_id':1520301821,'repository_id':1520301821}) for i,a in enumerate(('amd64','arm64'))]
    def check(self):m.verify(self.run,self.jobs,self.assets,self.repo,self.sha,self.runid,self.attempt)
    def test_exact(self):self.check()
    def test_bad_run(self):
        for key,value in [('event','pull_request'),('head_branch','feature/x'),('head_sha','b'*40),('run_attempt',1),('head_repository',{'full_name':'other/fork'})]:
            old=self.run[key];self.run[key]=value
            with self.assertRaises(AssertionError):self.check()
            self.run[key]=old
    def test_bad_jobs(self):
        for key,value in [('conclusion','skipped'),('status','in_progress'),('run_attempt',1),('head_sha','b'*40)]:
            old=self.jobs[0][key];self.jobs[0][key]=value
            with self.assertRaises(AssertionError):self.check()
            self.jobs[0][key]=old
        self.jobs.append(copy.deepcopy(self.jobs[0]))
        with self.assertRaises(AssertionError):self.check()
    def test_bad_assets(self):
        for key,value in [('expired',True),('size_in_bytes',1),('digest','unknown'),('name','old-artifact'),('id',0),('workflow_run',{'id':1,'head_sha':'b'*40})]:
            old=self.assets[0][key];self.assets[0][key]=value
            with self.assertRaises(AssertionError):self.check()
            self.assets[0][key]=old
        self.assets.append(copy.deepcopy(self.assets[0]))
        with self.assertRaises(AssertionError):self.check()
if __name__=='__main__':unittest.main()
