'use strict';
// GitHub workflow, jobs and artifact API views are not an atomic snapshot.
// Only complete, consistent, exact-SHA evidence is READY. Temporary API
// disagreement never counts as a terminal workflow failure.
function artifactName(name, attempt) {
  return attempt===1 ? name : name+'-attempt-'+attempt;
}
function validJobSet(jobs, run, attempt) {
  return jobs.length>0 && jobs.every(j=>j.head_sha===run.head_sha &&
    j.run_id===run.id && j.run_attempt===attempt && Number.isSafeInteger(j.id) &&
    j.id>0 && typeof j.name==='string' && j.name.length>0) &&
    new Set(jobs.map(j=>j.name)).size===jobs.length &&
    new Set(jobs.map(j=>j.id)).size===jobs.length;
}
function artifactProvenance(a, run) {
  const p=a.workflow_run;
  const t=[run.run_started_at,a.created_at,a.updated_at,run.updated_at].map(Date.parse);
  return !!p && !!run.repository && !!run.head_repository &&
    p.id===run.id && p.head_sha===run.head_sha && p.head_branch===run.head_branch &&
    p.repository_id===run.repository.id && p.head_repository_id===run.head_repository.id &&
    run.repository.id===run.head_repository.id && /^sha256:[0-9a-f]{64}$/.test(a.digest) &&
    t.every(Number.isFinite) && t[0]<=t[1] && t[1]<=t[2] && t[2]<=t[3];
}
function classifyGate(run, jobs, artifacts, expected, sha, firstJobs=[]) {
  const result=(qualificationState,qualificationReason)=>({qualificationState,qualificationReason});
  if (!run) return result('WAIT','WORKFLOW_NOT_VISIBLE');
  if (run.head_sha!==sha) return result('FAIL','WRONG_SHA');
  if (run.status!=='completed') return result('WAIT','WORKFLOW_RUNNING');
  if (!run.conclusion) return result('WAIT','WORKFLOW_CONCLUSION_NOT_VISIBLE');
  if (run.conclusion!=='success') return result('FAIL','WORKFLOW_'+run.conclusion.toUpperCase());
  if (!Number.isInteger(run.run_attempt)||run.run_attempt<1)
    return result('WAIT','RUN_ATTEMPT_NOT_VISIBLE');
  if (!jobs.length || jobs.some(j=>j.status!=='completed'||!j.conclusion))
    return result('WAIT','JOBS_NOT_SETTLED');
  // A successful run and a non-successful job in its own attempt are
  // inconsistent. Retry within the bounded deadline; never admit them.
  if (jobs.some(j=>j.conclusion!=='success'))
    return result('WAIT','WORKFLOW_JOB_STATUS_DISAGREEMENT');
  if(!validJobSet(jobs,run,run.run_attempt)) return result('FAIL','JOB_IDENTITY');
  if(run.run_attempt>1) {
    if(!firstJobs.length) return result('WAIT','RERUN_BASELINE_NOT_VISIBLE');
    if(!validJobSet(firstJobs,run,1) || firstJobs.some(j=>j.status!=='completed'))
      return result('FAIL','RERUN_BASELINE_IDENTITY');
    const names=new Set(jobs.map(j=>j.name));
    const currentIds=new Set(jobs.map(j=>j.id));
    if(firstJobs.length!==jobs.length || firstJobs.some(j=>!names.has(j.name)||currentIds.has(j.id)))
      return result('FAIL','PARTIAL_RERUN_NOT_ADMITTED');
    // Carried jobs may have new IDs and attempt numbers in GitHub's view
    // while retaining their original execution timestamps.
    const start=Date.parse(run.run_started_at), end=Date.parse(run.updated_at);
    if(!Number.isFinite(start)||!Number.isFinite(end)||start>end)
      return result('FAIL','RERUN_JOB_TIME_SCOPE');
    for(const job of jobs) {
      const s=Date.parse(job.started_at), e=Date.parse(job.completed_at);
      if(!Number.isFinite(s)||!Number.isFinite(e))
        return result('WAIT','RERUN_JOB_TIME_UNAVAILABLE');
      if(s>e||e>end) return result('FAIL','RERUN_JOB_TIME_SCOPE');
      if(s<start) return result('FAIL','PARTIAL_RERUN_NOT_ADMITTED');
    }
  }
  const ids=new Set();
  for(const logicalName of expected) {
    const name=artifactName(logicalName,run.run_attempt);
    const matches=artifacts.filter(a=>a.name===name);
    if(matches.length===1 && (matches[0].expired!==false || !(matches[0].size_in_bytes>0)))
      return result('WAIT','ARTIFACT_NOT_VISIBLE:'+name);
    if(matches.length>1) return result('FAIL','AMBIGUOUS_ARTIFACT:'+name);
    if(matches.length===0) return result('WAIT','ARTIFACT_NOT_VISIBLE:'+name);
    const id=matches[0].id;
    if(!Number.isSafeInteger(id)||id<=0) return result('WAIT','ARTIFACT_ID_NOT_VISIBLE:'+name);
    if(!artifactProvenance(matches[0],run)) return result('FAIL','ARTIFACT_PROVENANCE:'+name);
    if(ids.has(id)) return result('FAIL','DUPLICATE_ARTIFACT_ID');
    ids.add(id);
  }
  return result('READY','EXACT_SHA_JOBS_AND_ARTIFACTS_READY');
}
function pollDecision(evidence, expectedCount) {
  if(evidence.some(e=>e.qualificationState==='FAIL')) return 'TERMINAL_EVIDENCE_FAILURE';
  if(evidence.length===expectedCount&&expectedCount>0&&
      evidence.every(e=>e.qualificationState==='READY')) return 'PASS';
  return 'WAIT';
}
module.exports={artifactName,classifyGate,pollDecision};
