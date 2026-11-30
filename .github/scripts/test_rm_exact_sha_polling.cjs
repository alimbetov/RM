'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {classifyGate,pollDecision}=require('./rm_exact_sha_polling.cjs');
const sha='a'.repeat(40);
const run={id:1,head_sha:sha,head_branch:'base_dev',status:'completed',conclusion:'success',
  run_attempt:1,repository:{id:7},head_repository:{id:7},
  run_started_at:'2026-11-27T01:00:00Z',updated_at:'2026-11-27T02:00:00Z'};
const job={id:10,name:'qualification',head_sha:sha,run_id:1,run_attempt:1,status:'completed',conclusion:'success'};
const artifact={name:'evidence',id:1,expired:false,size_in_bytes:100,digest:'sha256:'+'a'.repeat(64),
  created_at:'2026-11-27T01:30:00Z',updated_at:'2026-11-27T01:30:00Z',
  workflow_run:{id:1,head_sha:sha,head_branch:'base_dev',repository_id:7,head_repository_id:7}};
const classify=(r=run,j=[job],a=[artifact],names=['evidence'],first=[])=>classifyGate(r,j,a,names,sha,first);
test('completed RustFS workflow with still-running job must wait, then pass',()=>{
  const first=classify(run,[{status:'in_progress',conclusion:null}]);
  assert.equal(first.qualificationReason,'JOBS_NOT_SETTLED');
  assert.equal(pollDecision([first,classify()],2),'WAIT');
  assert.equal(pollDecision([classify(),classify()],2),'PASS');
});
test('missing job list and missing conclusion are retryable',()=>{
  assert.equal(classify(run,[]).qualificationState,'WAIT');
  assert.equal(classify({...run,conclusion:null}).qualificationState,'WAIT');
});
test('job disagreement cannot grant admission',()=>{
  assert.equal(classify(run,[{...job,conclusion:'failure'}]).qualificationState,'WAIT');
});
test('artifact publication lag, expired and empty archives wait',()=>{
  for(const a of [[],[{...artifact,expired:true}],[{...artifact,size_in_bytes:0}]]){
    assert.equal(classify(run,[job],a).qualificationState,'WAIT');
  }
});
test('missing workflow and running workflow wait',()=>{
  assert.equal(classify(null).qualificationState,'WAIT');
  assert.equal(classify({...run,status:'in_progress',conclusion:null}).qualificationState,'WAIT');
});
test('actual terminal failure or cancellation fails closed',()=>{
  for(const conclusion of ['failure','cancelled','timed_out','skipped']){
    const evidence=classify({...run,conclusion});
    assert.equal(pollDecision([evidence,classify()],2),'TERMINAL_EVIDENCE_FAILURE');
  }
});
test('wrong SHA fails even if workflow is green',()=>{
  assert.equal(classify({...run,head_sha:'b'.repeat(40)}).qualificationReason,'WRONG_SHA');
});
test('duplicate artifacts cannot be selected arbitrarily',()=>{
  assert.equal(classify(run,[job],[artifact,{...artifact,id:2}]).qualificationState,'FAIL');
  assert.equal(classify(run,[job],[artifact,{...artifact,name:'other'}],['evidence','other']).qualificationReason,'DUPLICATE_ARTIFACT_ID');
});
test('all gates required and attempt metadata must exist',()=>{
  assert.equal(pollDecision([classify()],2),'WAIT');
  assert.equal(pollDecision([],0),'WAIT');
  assert.equal(classify({...run,run_attempt:undefined}).qualificationState,'WAIT');
});

test('full rerun requires current attempt names, fresh timestamp and all original jobs',()=>{
  const r={...run,run_attempt:2,run_started_at:'2026-11-27T03:00:00Z',updated_at:'2026-11-27T04:00:00Z'};
  const j={...job,id:11,run_attempt:2,started_at:'2026-11-27T03:01:00Z',completed_at:'2026-11-27T03:40:00Z'};
  const a={...artifact,id:2,name:'evidence-attempt-2',created_at:'2026-11-27T03:30:00Z',updated_at:'2026-11-27T03:30:00Z'};
  assert.equal(classify(r,[j],[artifact,a],['evidence'],[job]).qualificationState,'READY');
  assert.equal(classify(r,[j],[artifact],['evidence'],[job]).qualificationState,'WAIT');
  assert.equal(classify(r,[j],[a],['evidence'],[job,{...job,id:12,name:'other'}]).qualificationReason,'PARTIAL_RERUN_NOT_ADMITTED');
  assert.equal(classify(r,[j],[{...a,created_at:artifact.created_at}],['evidence'],[job]).qualificationState,'FAIL');
  assert.equal(classify(r,[j],[{...a,digest:'unknown'}],['evidence'],[job]).qualificationState,'FAIL');
});

test('synthetic current attempt job IDs cannot admit carried execution',()=>{
  const r={...run,run_attempt:2,run_started_at:'2026-11-27T03:00:00Z',updated_at:'2026-11-27T04:00:00Z'};
  const j={...job,id:11,run_attempt:2,started_at:'2026-11-27T01:01:00Z',completed_at:'2026-11-27T01:40:00Z'};
  const a={...artifact,id:2,name:'evidence-attempt-2',created_at:'2026-11-27T03:30:00Z',updated_at:'2026-11-27T03:30:00Z'};
  const carried=classify(r,[j],[a],['evidence'],[job]);
  assert.equal(carried.qualificationReason,'PARTIAL_RERUN_NOT_ADMITTED');
  assert.equal(pollDecision([carried],1),'TERMINAL_EVIDENCE_FAILURE');
  assert.equal(classify(r,[{...j,started_at:undefined}],[a],['evidence'],[job]).qualificationState,'WAIT');
  assert.equal(classify(r,[{...j,started_at:'2026-11-27T03:01:00Z',completed_at:'2026-11-27T04:01:00Z'}],[a],['evidence'],[job]).qualificationReason,'RERUN_JOB_TIME_SCOPE');
});
