#!/usr/bin/env python3
"""Advisory single-producer projection. API snapshots must come from trusted GitHub.
Never an admission gate: current independent producers remain required.
"""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import stat
import tempfile
import unittest
import zipfile
import xml.etree.ElementTree as ET

REPO = 'alimbetov/RM'
BRANCH = 'base_dev'
WORKFLOW = 'RM CI Unified PostgreSQL Shadow'
PATH = '.github/workflows/rm-unified-pg-shadow.yml'
DOMAIN = 'RM Domain Security and PostgreSQL Qualification'
QR = 'RM QR-07 R0-R2 Physical Return PostgreSQL Qualification'
SEAL = 'rm-unified-pg-shadow-manifest.json'
BAD = {'failure','error','flakyFailure','flakyError','rerunFailure','rerunError'}
STEPS = ('Verify shadow inventory and manifest self-tests',
         'Execute isolated unified PG shadow candidate', 'Seal shadow-only evidence',
         'Publish isolated advisory evidence (including partial diagnostics on failure)')
QR_PATHS = ('console.log','exact-sha.txt','native-openapi/rm-native-v1-reconciliation.json',
            'native-openapi/rm-native-v1-review.json','native-openapi/rm-native-v1-source-candidates.json',
            'native-openapi/rm-native-v1.openapi.json','returns-r19-native.json')
REQUIRED = {
    DOMAIN: ('kms-h2-surefire','kms-postgres-surefire','iam-pii-populated-pg-surefire'),
    'CRM R1.2 Populated PostgreSQL Upgrade Qualification': ('crm-r12-populated-upgrade-surefire',),
    'INVENTORY 0081 Populated PostgreSQL Upgrade Qualification': ('inventory-0081-populated-postgresql',),
    'SALES 08.4 Populated PostgreSQL Upgrade Qualification': ('sales-084-populated-postgresql',),
    'RustFS Real Infrastructure E2E': ('rustfs-real-infra-e2e-surefire',),
    'RM TASK R2 Service Qualification': ('rm-task-h2-{sha}','rm-task-postgresql-{sha}'),
    'RM TASK R3.2A Populated PostgreSQL Upgrade Qualification': ('rm-task-r32a-populated-pg-{sha}',),
    'RM TASK R32B T00 PostgreSQL Contract Qualification': ('rm-task-t00-postgresql-{sha}',),
    'RM CUR-R2C Policy Schema PostgreSQL Qualification': ('cur-r2c-policy-pg-{sha}','cur-r2c-populated-pg-{sha}','cur-r2c-anchor-populated-pg-{sha}','cur-r2c-revoke-populated-pg-{sha}'),
    QR: ('qr07-r0-r1-{sha}','qr07-full-pg-{sha}','returns-0300-upgrade-{sha}'),
    'RM Intelligence A1 PostgreSQL Source Schema': ('rm-intelligence-a1-schema-{sha}','rm-intelligence-populated-seal-{sha}'),
    'RM MVP W2-W5 Service Journeys PostgreSQL Qualification': ('rm-mvp-w25-strict-pg-{sha}',),
}

def require(ok, message):
    if not ok:
        raise ValueError(message)

def digest(data):
    return hashlib.sha256(data).hexdigest()

def hex64(value):
    return isinstance(value,str) and re.fullmatch('[0-9a-f]{64}',value) is not None

def positive(value):
    return type(value) is int and value > 0

def only(items, message):
    require(len(items)==1,message)
    return items[0]

def success(item):
    return item.get('status')=='completed' and item.get('conclusion')=='success'

def read_zip(path, expected):
    data=path.read_bytes()
    require(hex64(expected) and digest(data)==expected,'Archive digest mismatch')
    files, seen, size = {}, set(), 0
    with zipfile.ZipFile(path) as z:
        for i in z.infolist():
            n=i.filename.rstrip('/')
            require(n and not n.startswith('/') and '\\' not in n and all(p not in ('','.','..') and ':' not in p for p in n.split('/')),'Unsafe ZIP path')
            require(n not in seen and not stat.S_ISLNK(i.external_attr >> 16),'Duplicate/symlink ZIP member')
            seen.add(n); size+=i.file_size
            require(i.file_size<=64*1024*1024 and size<=256*1024*1024,'ZIP size limit')
            if not i.is_dir():
                files[n]=z.read(i)
    require(all(not any(str(p) in files for p in PurePosixPath(n).parents) for n in files),'ZIP ancestor collision')
    return files

def inspect(files,prefix):
    suites,cases=set(),Counter()
    for n,data in files.items():
        if not n.startswith(prefix+'TEST-') or not n.endswith('.xml') or '/' in n[len(prefix):]:
            continue
        root=ET.fromstring(data); name=root.get('name'); nodes=root.findall('testcase')
        require(root.tag=='testsuite' and name and name not in suites and nodes,'Invalid or duplicate suite')
        suites.add(name)
        require(root.get('tests')==str(len(nodes)) and root.get('failures')==root.get('errors')=='0','Invalid or failed suite')
        require(root.get('skipped')==str(sum(c.find('skipped') is not None for c in nodes)),'Skip count mismatch')
        for c in nodes:
            require(c.get('classname') and c.get('name') and not any(x.tag in BAD for x in c),'Invalid/failed/flaky/rerun case')
            cases[(c.get('classname'),c.get('name'),'skipped' if c.find('skipped') is not None else 'pass')]+=1
    require(suites and cases,'Missing Surefire evidence')
    canonical=json.dumps(sorted([*k,v] for k,v in cases.items()),separators=(',',':'),ensure_ascii=False).encode()
    return suites,cases,{'suites':len(suites),'executions':sum(cases.values()),'passed':sum(v for k,v in cases.items() if k[2]=='pass'),'skipped':sum(v for k,v in cases.items() if k[2]=='skipped'),'identityOutcomeSha256':digest(canonical)}

def qr_payload(files,sha):
    p='qr07-full-pg/'
    require(all(files.get(p+n) for n in QR_PATHS),'Missing QR evidence')
    require(files[p+'exact-sha.txt'].decode().strip()==sha,'QR SHA mismatch')
    result={n:json.loads(files[p+n]) for n in QR_PATHS if n.endswith('.json')}
    r=result['returns-r19-native.json']
    require(r.get('scope')=='native' and r.get('required')==6 and len(set(r.get('passed',[])))==6 and r.get('reviewedRoutes')==15,'Invalid Returns report')
    return result

def legacy_refs(m,sha):
    require(m.get('repository')==REPO and m.get('branch')==BRANCH and m.get('sha')==sha,'Manifest identity mismatch')
    require(all(m.get(k)=='PASS' for k in ('workflowGate','qa01bGate','developmentCiGate','managementEvidenceGate')) and m.get('evidenceErrors')==[],'Legacy admission not clean')
    gates=m['required']; require(len(gates)==len(REQUIRED) and {g['name'] for g in gates}==set(REQUIRED),'Mandatory gate inventory mismatch')
    refs={}; ids=set(); runs=set()
    for g in gates:
        require(success(g) and g.get('sha')==sha and g.get('qualificationState')=='READY' and positive(g.get('id')) and positive(g.get('run_attempt')) and g['id'] not in runs,'Invalid legacy gate')
        runs.add(g['id'])
        names={n.format(sha=sha) for n in REQUIRED[g['name']]}
        verified=g['verifiedArtifacts']; require(len(verified)==len(names) and {a['name'] for a in verified}==names,'Mandatory artifact inventory mismatch')
        for a in verified:
            raw=only([x for x in g['artifacts'] if x['name']==a['name']],'Missing/ambiguous legacy artifact')
            require(positive(a.get('id')) and a['id'] not in ids and a['name'] not in refs and raw['id']==a['id'] and hex64(a.get('sha256')) and raw['digest']=='sha256:'+a['sha256'],'Invalid or aliased legacy artifact')
            ids.add(a['id']); refs[a['name']]={'workflow':g['name'],'runId':g['id'],'attempt':g['run_attempt'],'artifactId':a['id'],'sha256':a['sha256'],'name':a['name']}
    return refs

def producer(run,jobs,artifacts,sha):
    repo=run['repository']; head=run['head_repository']; rid=repo['id']
    require(repo.get('full_name')==head.get('full_name')==REPO and positive(rid) and head.get('id')==rid and run.get('head_sha')==sha and run.get('head_branch')==BRANCH and run.get('event')=='push' and run.get('path','').split('@')[0]==PATH and success(run) and positive(run.get('id')) and positive(run.get('run_attempt')),'Invalid shadow run identity')
    require(jobs['total_count']==len(jobs['jobs'])==1,'Incomplete/ambiguous attempt jobs')
    j=jobs['jobs'][0]
    require(j.get('name')=='unified-pg-shadow' and j.get('workflow_name')==WORKFLOW and j.get('head_sha')==sha and j.get('head_branch')==BRANCH and j.get('run_id')==run['id'] and j.get('run_attempt')==run['run_attempt'] and positive(j.get('id')) and success(j),'Invalid shadow job provenance')
    for n in STEPS:
        require(success(only([s for s in j['steps'] if s['name']==n],'Missing/ambiguous step: '+n)),'Unsuccessful step: '+n)
    name=f"rm-unified-pg-shadow-{sha}-attempt-{run['run_attempt']}"
    require(artifacts['total_count']==len(artifacts['artifacts']),'Incomplete artifact list')
    a=only([x for x in artifacts['artifacts'] if x['name']==name],'Missing/ambiguous shadow artifact')
    w=a['workflow_run']; h=a.get('digest','')
    require(a.get('expired') is False and positive(a.get('id')) and h.startswith('sha256:') and hex64(h[7:]) and w.get('id')==run['id'] and w.get('repository_id')==w.get('head_repository_id')==rid and w.get('head_branch')==BRANCH and w.get('head_sha')==sha,'Invalid shadow artifact provenance')
    return {'workflow':WORKFLOW,'runId':run['id'],'jobId':j['id'],'attempt':run['run_attempt'],'artifactId':a['id'],'sha256':h[7:],'name':name}

def project(sha,manifest,domain,qr,shadow,run,jobs,artifacts):
    require(isinstance(sha,str) and re.fullmatch('[0-9a-f]{40}',sha),'Invalid exact SHA')
    refs=legacy_refs(manifest,sha); d=refs.pop('kms-postgres-surefire'); q=refs.pop('qr07-full-pg-'+sha)
    p=producer(run,jobs,artifacts,sha)
    require(p['artifactId'] not in {x['artifactId'] for x in [d,q,*refs.values()]} and p['runId'] not in {x['runId'] for x in [d,q,*refs.values()]},'Producer alias collision')
    df=read_zip(domain,d['sha256']); qf=read_zip(qr,q['sha256']); sf=read_zip(shadow,p['sha256'])
    ds,dc,dn=inspect(df,''); qs,qc,qn=inspect(qf,'surefire-reports/'); ss,sc,sn=inspect(sf,'surefire-reports/')
    require(ds==qs==ss and dc==qc==sc and dn==qn==sn,'Three-way case identity/outcome mismatch')
    require(qr_payload(qf,sha)==qr_payload(sf,sha),'QR JSON parity mismatch')
    seal=json.loads(sf[SEAL]); require(seal.get('schema')=='RM-CI-UNIFIED-PG-SHADOW/v1' and seal.get('repository')==REPO and seal.get('sha')==sha and seal.get('runId')==str(p['runId']) and seal.get('runAttempt')==str(p['attempt']) and seal.get('status')=='SHADOW_CANDIDATE_COMPLETE' and seal.get('admission')=='NOT_ADMITTED' and seal.get('reuse')=='FORBIDDEN','Invalid shadow seal identity/disposition')
    require(seal.get('testCounts')==sn and seal.get('files')=={n:digest(b) for n,b in sf.items() if n!=SEAL},'Shadow seal contents mismatch')
    return {'schema':'RM-CI-SINGLE-PG-PRODUCER-CANDIDATE/v1','sha':sha,'admission':'NOT_ADMITTED','reuse':'FORBIDDEN','producer':p,'logicalConsumers':{'DOMAIN_FULL_PG':p['artifactId'],'QR_FULL_PG':p['artifactId']},'countedFullExecutions':1,'fullPgTestCounts':sn,'legacyFullProducers':[d,q],'retainedIndependentArtifacts':sorted(refs.values(),key=lambda x:x['name']),'fallback':'EXECUTE_REQUIRED','parity':'PASS'}

class Tests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup); self.root=Path(self.tmp.name); self.sha='a'*40
        x=b'<testsuite name="C" tests="1" failures="0" errors="0" skipped="0"><testcase classname="C" name="m"/></testsuite>'
        self.df={'TEST-C.xml':x}; self.qf={'surefire-reports/TEST-C.xml':x}
        for n in QR_PATHS:
            self.qf['qr07-full-pg/'+n]=self.sha.encode() if n=='exact-sha.txt' else b'{}'
        self.qf['qr07-full-pg/returns-r19-native.json']=json.dumps({'scope':'native','required':6,'passed':list('abcdef'),'reviewedRoutes':15}).encode()
        self.sf=dict(self.qf); self.run={'id':100,'run_attempt':1,'repository':{'id':77,'full_name':REPO},'head_repository':{'id':77,'full_name':REPO},'head_sha':self.sha,'head_branch':BRANCH,'event':'push','path':PATH,'status':'completed','conclusion':'success'}
        self.jobs={'total_count':1,'jobs':[{'id':101,'run_id':100,'run_attempt':1,'head_sha':self.sha,'head_branch':BRANCH,'name':'unified-pg-shadow','workflow_name':WORKFLOW,'status':'completed','conclusion':'success','steps':[{'name':n,'status':'completed','conclusion':'success'} for n in STEPS]}]}
        self.artifacts={'total_count':1,'artifacts':[{'id':102,'name':f'rm-unified-pg-shadow-{self.sha}-attempt-1','expired':False,'workflow_run':{'id':100,'repository_id':77,'head_repository_id':77,'head_branch':BRANCH,'head_sha':self.sha}}]}
        self.m={'repository':REPO,'branch':BRANCH,'sha':self.sha,'evidenceErrors':[],'required':[],**{k:'PASS' for k in ('workflowGate','qa01bGate','developmentCiGate','managementEvidenceGate')}}
        for i,(name,names) in enumerate(REQUIRED.items(),1):
            a=[{'name':n.format(sha=self.sha),'id':i*1000+j,'sha256':'0'*64} for j,n in enumerate(names,1)]
            self.m['required'].append({'name':name,'id':i,'run_attempt':1,'sha':self.sha,'qualificationState':'READY','status':'completed','conclusion':'success','verifiedArtifacts':a,'artifacts':[{'name':v['name'],'id':v['id'],'digest':'sha256:'+v['sha256']} for v in a]})
        self.d=self.write('d.zip',self.df); self.q=self.write('q.zip',self.qf)
        for g in self.m['required']:
            for a in g['verifiedArtifacts']:
                if a['name'] in ('kms-postgres-surefire','qr07-full-pg-'+self.sha):
                    a['sha256']=digest((self.d if a['name'].startswith('kms') else self.q).read_bytes())
                    next(v for v in g['artifacts'] if v['id']==a['id'])['digest']='sha256:'+a['sha256']
        self.seal()
    def write(self,name,files):
        p=self.root/name
        with zipfile.ZipFile(p,'w') as z:
            for n,b in files.items(): z.writestr(n,b)
        return p
    def seal(self):
        self.sf.pop(SEAL,None); counts=inspect(self.sf,'surefire-reports/')[2]
        self.sf[SEAL]=json.dumps({'schema':'RM-CI-UNIFIED-PG-SHADOW/v1','repository':REPO,'sha':self.sha,'runId':'100','runAttempt':'1','status':'SHADOW_CANDIDATE_COMPLETE','admission':'NOT_ADMITTED','reuse':'FORBIDDEN','testCounts':counts,'files':{n:digest(b) for n,b in self.sf.items()}}).encode(); self.s=self.write('s.zip',self.sf); self.artifacts['artifacts'][0]['digest']='sha256:'+digest(self.s.read_bytes())
    def check(self): return project(self.sha,self.m,self.d,self.q,self.s,self.run,self.jobs,self.artifacts)
    def reject(self):
        with self.assertRaises((ValueError,KeyError)): self.check()
    def test_valid_counted_once(self):
        r=self.check(); self.assertEqual(r['countedFullExecutions'],1); self.assertEqual(set(r['logicalConsumers'].values()),{102}); self.assertEqual(r['admission'],'NOT_ADMITTED'); self.assertEqual(len(r['retainedIndependentArtifacts']),19)
    def test_wrong_sha(self): self.run['head_sha']='b'*40; self.reject()
    def test_wrong_workflow(self): self.run['path']='other.yml'; self.reject()
    def test_wrong_attempt(self): self.jobs['jobs'][0]['run_attempt']=2; self.reject()
    def test_failed_job(self): self.jobs['jobs'][0]['conclusion']='failure'; self.reject()
    def test_missing_step(self): self.jobs['jobs'][0]['steps'].pop(); self.reject()
    def test_expired(self): self.artifacts['artifacts'][0]['expired']=True; self.reject()
    def test_wrong_artifact_sha(self): self.artifacts['artifacts'][0]['workflow_run']['head_sha']='b'*40; self.reject()
    def test_duplicate_artifact(self): self.artifacts['artifacts']*=2; self.artifacts['total_count']=2; self.reject()
    def test_tampered_archive(self): self.artifacts['artifacts'][0]['digest']='sha256:'+'0'*64; self.reject()
    def test_missing_qr(self): del self.sf['qr07-full-pg/console.log']; self.seal(); self.reject()
    def test_changed_skip(self): self.sf['surefire-reports/TEST-C.xml']=b'<testsuite name="C" tests="1" failures="0" errors="0" skipped="1"><testcase classname="C" name="m"><skipped/></testcase></testsuite>'; self.seal(); self.reject()
    def test_bad_seal(self): self.sf[SEAL]=b'{}'; self.s=self.write('s.zip',self.sf); self.artifacts['artifacts'][0]['digest']='sha256:'+digest(self.s.read_bytes()); self.reject()
    def test_missing_dedicated(self): self.m['required'][0]['verifiedArtifacts'].pop(); self.reject()
    def test_alias_collision(self): self.artifacts['artifacts'][0]['id']=1001; self.reject()

def main():
    p=argparse.ArgumentParser(description=__doc__); p.add_argument('--self-test',action='store_true'); p.add_argument('--sha'); p.add_argument('--manifest-sha256')
    for name in ('manifest','domain','qr','shadow','run','jobs','artifacts'): p.add_argument('--'+name,type=Path)
    a=p.parse_args()
    if a.self_test: return 0 if unittest.TextTestRunner(verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(Tests)).wasSuccessful() else 1
    require(all(getattr(a,n) is not None for n in ('sha','manifest_sha256','manifest','domain','qr','shadow','run','jobs','artifacts')),'All exact-SHA inputs required')
    m=json.loads(read_zip(a.manifest,a.manifest_sha256)['rm-exact-sha-manifest.json'])
    r=project(a.sha,m,a.domain,a.qr,a.shadow,*[json.loads(x.read_text()) for x in (a.run,a.jobs,a.artifacts)])
    print(json.dumps(r,indent=2)); return 0

if __name__=='__main__':
    raise SystemExit(main())
