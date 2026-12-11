import assert from "node:assert/strict";
import {test} from "node:test";
import {flags,reconcile} from "./rm_inventory_runtime_core.mjs";
const sha="a".repeat(40);
const op=(key,file,scope="ACTIVE_CONTRACT",admission="SESSION")=>({key,contract:{file},scope,admission,controller:"Example",handler:"call",frontend:{enabled:false}});
const ops=[op("GET /api/v1/health","rm-platform-health-v1.openapi.json"),op("GET /api/v1/iam/me","rm-native-auth-v1.openapi.json"),op("GET /api/v1/reports/jobs","rm-native-report-jobs-v1.staged.openapi.json","STAGED_HOLD","STAGED_HOLD")];
const snapshot={schema:"RM-TECHNICAL-INVENTORY/1",qualification:"STATIC_CANDIDATE",sourceSha:sha,coverage:{bindings:3,authoredDocumentsScanned:3,authoredDocumentsExpected:3},unscannedContracts:[],findings:[],operations:ops};
const row={controller:"Example",handler:"call",parameters:[],returnType:"void",security:{matchingChainIndexes:[0],firstChainIndex:0,authorization:"NOT_ASSERTED"},wireEvidence:"NOT_ASSERTED",ownerPolicy:"NOT_ASSERTED",frontendEnabled:false};
function fixture(enabled=[],keys=[ops[0].key],context="fixture"){
 return {schema:"RM-TECHNICAL-INVENTORY-RUNTIME/1",sourceSha:sha,context,flags:Object.fromEntries(flags.map(k=>[k,enabled.includes(k)])),routeCount:keys.length,typeCount:1,operations:Object.fromEntries(keys.map(k=>[k,JSON.parse(JSON.stringify(row))])),types:{void:{kind:"SCALAR"}},securityChains:[{index:0,beanNames:["chain"],filterTypes:[]}],executionEvidence:"NOT_ASSERTED",productionAdmission:"HOLD"};
}
test("partial and complete profile unions are distinguished",()=>{
 const base=fixture();
 assert.equal(reconcile(snapshot,[base]).status,"PARTIAL_PROFILE_UNION");
 const staged=fixture([flags[0],flags[5],flags[6]],ops.map(o=>o.key),"staged");
 assert.equal(reconcile(snapshot,[base,staged]).routesObserved,3);
 assert.equal(reconcile(snapshot,[base,staged]).status,"STRUCTURAL_PROFILE_UNION_MATCH");
});
test("fail closed on missing routes, staged leak and wrong SHA",()=>{
 assert.throws(()=>reconcile(snapshot,[fixture([flags[0]])]),/Profile route mismatch/);
 assert.throws(()=>reconcile(snapshot,[fixture([],ops.map(o=>o.key))]),/Profile route mismatch/);
 const x=fixture();x.sourceSha="b".repeat(40);
 assert.throws(()=>reconcile(snapshot,[x]),/SHA mismatch/);
});
test("reject handler drift, invalid chain selection and broken type references",()=>{
 let x=fixture();x.operations[ops[0].key].handler="other";assert.throws(()=>reconcile(snapshot,[x]),/Handler mismatch/);
 x=fixture();x.operations[ops[0].key].security.firstChainIndex=1;assert.throws(()=>reconcile(snapshot,[x]),/Invalid first matching chain/);
 x=fixture();x.operations[ops[0].key].returnType="missing";assert.throws(()=>reconcile(snapshot,[x]),/Missing return type/);
 x=fixture();x.operations[ops[0].key].frontendEnabled=true;assert.throws(()=>reconcile(snapshot,[x]),/Unexpected operation admission/);
});
