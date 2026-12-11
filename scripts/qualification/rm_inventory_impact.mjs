import fs from "node:fs";
import {pathToFileURL} from "node:url";
// Advisory only; never authorizes skipping CI.
export function validate(index) {
  const require=(ok,msg)=>{if(!ok)throw new Error(msg)};
  require(index?.schema==="RM-TECHNICAL-INVENTORY-IMPACT/1"&&index.status==="STATIC_IMPACT_CANDIDATE","Invalid impact index");
  require(/^[a-f0-9]{40}$/.test(index.sourceSha)&&index.qualification==="NOT_ASSERTED","Invalid provenance/admission");
  const ops=Object.entries(index.operations??{}),deps=Object.entries(index.reverseIndex??{});
  require(ops.length===391&&index.counts.operations===ops.length,"Operation denominator mismatch");
  require(new Set(ops.map(([,o])=>o.key)).size===ops.length,"Duplicate route");
  require(new Set(ops.map(([,o])=>o.controller)).size===index.counts.controllers&&index.counts.controllers===73,"Controller count mismatch");
  require(ops.filter(([,o])=>o.ownerReview).length===index.counts.ownerReviewed,"Owner coverage mismatch");
  require(ops.every(([,o])=>o.runtime==="NOT_ASSERTED"&&o.adapterReview),"Unexpected admission or missing source");
  require(deps.length===index.counts.dependencyKeys,"Dependency count mismatch");
  let edges=0;
  for(const [key,ids] of deps){
    require(key.includes(":")&&Array.isArray(ids)&&ids.length>0,"Invalid dependency: "+key);
    require(new Set(ids).size===ids.length&&ids.every(id=>Object.hasOwn(index.operations,id)),"Duplicate/dangling edge: "+key);
    edges+=ids.length;
  }
  require(edges===index.counts.edges,"Edge count mismatch");
  return {operations:ops.length,dependencies:deps.length,edges};
}
export function impact(index,keys) {
  validate(index);
  if(!Array.isArray(keys)||!keys.length||keys.some(k=>typeof k!=="string"||!k.trim()))throw new Error("Dependency keys required");
  const matched={},unresolved=[],ids=new Set();
  for(const key of [...new Set(keys)].sort()){
    if(!Object.hasOwn(index.reverseIndex,key)){unresolved.push(key);continue;}
    matched[key]=index.reverseIndex[key];
    for(const id of matched[key])ids.add(id);
  }
  return {status:unresolved.length?"UNRESOLVED_DEPENDENCY":"ADVISORY_MATCH",sourceSha:index.sourceSha,
    requested:[...new Set(keys)].sort(),matched,unresolved,affectedCount:ids.size,
    affected:[...ids].sort().map(id=>({operationId:id,...index.operations[id]})),
    ciSkipAuthorized:false,executionEvidence:"NOT_ASSERTED",productionAdmission:"HOLD"};
}

function main(args) {
  const [command,path,...keys]=args;
  if(!["validate","impact"].includes(command)||!path)throw new Error("Usage: rm_inventory_impact.mjs validate|impact INDEX [dependency keys...]");
  const index=JSON.parse(fs.readFileSync(path,"utf8"));
  const result=command==="validate"?validate(index):impact(index,keys);
  console.log(JSON.stringify(result,null,2));
  if(result.unresolved?.length)process.exitCode=2;
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  try{main(process.argv.slice(2));}catch(error){console.error(error.message);process.exitCode=1;}
}
