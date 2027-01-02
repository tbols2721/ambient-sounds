#!/usr/bin/env python3
"""Validate the complete release/ref pairing before partitioning mobile and Xfce histories."""
import pathlib,re,sys
SEM=r'(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)'
def namespace(tag):
    if re.fullmatch('v'+SEM,tag):return 'mobile'
    if re.fullmatch('xfce-v'+SEM,tag):return 'xfce'
    raise ValueError('Unrecognized release/tag namespace')
def validated(releases,refs,scope):
    assert scope in ('mobile','xfce')
    # Bounded input, complete strict TSV rows, no ignored unknown releases/tags.
    assert len(releases)<=10000 and len(refs)<=10000
    r={};t={};ids=set()
    for line in releases:
        x=line.split('\t')
        assert len(x)==4 and len(line)<=256 and x[1] in ('true','false') and x[2]=='false' and re.fullmatch('[1-9][0-9]{0,19}',x[3])
        namespace(x[0]);assert x[0] not in r and x[3] not in ids
        r[x[0]]=line;ids.add(x[3])
    for line in refs:
        x=line.split('\t')
        assert len(x)==3 and len(line)<=256 and x[0].startswith('refs/tags/') and x[1]=='commit' and re.fullmatch('[a-f0-9]{40}',x[2])
        tag=x[0].removeprefix('refs/tags/');namespace(tag);assert tag not in t
        t[tag]=line
    assert set(r)==set(t),'Orphan/missing release tag; manual review'
    return ([r[k] for k in r if namespace(k)==scope],[t[k] for k in t if namespace(k)==scope])
def main():
    a,b,scope,ro,to=sys.argv[1:]
    files=[pathlib.Path(a),pathlib.Path(b)]
    assert all(p.stat().st_size<=3_000_000 for p in files)
    r,t=validated(*(p.read_text().splitlines() for p in files),scope)
    for path,rows in [(ro,r),(to,t)]:pathlib.Path(path).write_text(''.join(x+'\n' for x in rows))
if __name__=='__main__':main()
