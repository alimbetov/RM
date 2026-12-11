import {readFileSync} from "node:fs";
import {reconcile,flags,policy} from "./rm_inventory_runtime_core.mjs";

// Strict structural context coverage; not CI artifact provenance or FAS acceptance.
function verifyFull(snapshot, plan, artifacts, reconcile, flags, policy) {
  const check=(ok,msg)=>{if(!ok)throw Error(msg)};
  check(plan.schema==="RM-TECHNICAL-INVENTORY-PROFILE-PLAN/1","Unexpected profile-plan schema");
  const names=["disabled","native-storefront","native-report-management","native-evt-management","public-communications","oidc-commercial","oidc-binary","combined-all"].sort();
  const same=(a,b)=>JSON.stringify([...a].sort())===JSON.stringify([...b].sort());
  check(plan.profiles.length===8 && same(plan.profiles.map(p=>p.context),names),"Plan requires eight distinct contexts");
  check(artifacts.length===8 && same(artifacts.map(p=>p.context),names),"Eight distinct runtime contexts required");
  for(const p of plan.profiles){
    const doc=artifacts.find(a=>a.context===p.context);
    check(flags.every(k=>typeof p.flags[k]==="boolean"&&doc.flags?.[k]===p.flags[k]),"Flag mismatch "+p.context);
    const expected=snapshot.operations.filter(o=>policy(o,p.flags)).map(o=>o.key);
    check(expected.length===p.expectedRoutes&&same(expected,p.expectedKeys),"Historical profile plan drift "+p.context);
  }
  const report=reconcile(snapshot,artifacts);
  check(report.status==="STRUCTURAL_PROFILE_UNION_MATCH"&&report.routesObserved===snapshot.operations.length,"Incomplete profile union");
  return {...report,profileCoverage:"EIGHT_CONTEXTS_EXACT_FLAG_AND_ROUTE_MATCH",artifactProvenance:"NOT_ASSERTED"};
}

const [snapshot,plan,...files]=process.argv.slice(2);
if(!snapshot||!plan||files.length!==8)throw Error("Usage: node scripts/qualification/rm_inventory_runtime_full.mjs STATIC.json PROFILE_PLAN.json RUNTIME.json (eight files)");
const read=p=>JSON.parse(readFileSync(p,"utf8"));
process.stdout.write(JSON.stringify(verifyFull(read(snapshot),read(plan),files.map(read),reconcile,flags,policy),null,2)+"\n");
