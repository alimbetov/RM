import {execFileSync} from "node:child_process";
import {readFileSync} from "node:fs";
import {collect, compactSnapshot, verifyComplete} from "./rm_inventory_core.mjs";
const git=(...args)=>execFileSync("git",args,{encoding:"utf8",maxBuffer:64*1024*1024});
const tree=ref=>git("ls-tree","-r","-z",ref).split("\0").filter(Boolean).map(row=>{const i=row.indexOf("\t");return {path:row.slice(i+1),sha:row.slice(0,i).split(" ")[2]}});
const fixed=[
  "docs/frontend/r3/controller-api-page-matrix-v0.4.json",
  "src/test/resources/contracts/native-v1.routes",
  "src/test/resources/contracts/non-native-v1.routes",
  "src/test/resources/contracts/openapi-v1.pending.routes",
  "docs/reviews/RM-FAS-AUDIT-REGISTER.md",
  "src/main/java/kz/rm/url/ApiRoutes.java",
  "src/main/java/kz/rm/iam/RmNativeHttpSecurity.java",
  "src/main/java/kz/rm/iam/NativeManagementQualificationAdmission.java",
  "src/main/java/kz/rm/iam/RmOidcHttpSecurity.java",
  "src/main/java/kz/rm/iam/RmPublicStorefrontHttpSecurity.java",
  "src/main/java/kz/rm/iam/RmPublicCommunicationsHttpSecurity.java"
];
function build(ref,only=[]){
  const sha=git("rev-parse","--verify",ref+"^{commit}").trim();
  const current=tree(sha);
  const files={};
  for(const p of fixed)files[p]=git("show",sha+":"+p);
  const matrix=JSON.parse(files[fixed[0]]);
  const docs=current.map(x=>x.path).filter(p=>/^(docs\/api\/.*\.openapi\.json|docs\/spec\/rm-native-.*\.staged\.openapi\.json)$/.test(p));
  for(const p of docs.filter(p=>!only.length||only.includes(p)))files[p]=git("show",sha+":"+p);
  return collect({sha,tree:current,baselineTree:tree(matrix.reviewedHead),files});
}
const [command,...args]=process.argv.slice(2);
const option=(key,def)=>{const i=args.indexOf(key);return i<0?def:args[i+1]};
let result;
if(command==="collect"){const snap=build(option("--ref","HEAD"));result=args.includes("--compact")?compactSnapshot(snap):snap;}
else if(command==="validate"){
  const saved=JSON.parse(readFileSync(option("--snapshot"),"utf8"));
  verifyComplete(saved);
  const generated=build(saved.sourceSha);
  const fresh=saved.projection==="COMPACT_INDEX"?compactSnapshot(generated):generated;
  if(JSON.stringify(fresh)!==JSON.stringify(saved))throw Error("Snapshot is not reproducible");
  result={status:"REPRODUCED_STATIC_CANDIDATE",coverage:saved.coverage};
}else if(command==="report"){
  const snap=build(option("--ref","HEAD")),domain=option("--domain","").toLowerCase();
  result={sourceSha:snap.sourceSha,qualification:snap.qualification,operations:snap.operations.filter(o=>!domain||o.controller.split(".")[2]===domain),findings:snap.findings};
}else throw Error("Usage: node scripts/qualification/rm_inventory.mjs collect [--ref SHA] [--compact] | validate --snapshot FILE | report [--ref SHA] [--domain IAM]");
process.stdout.write(JSON.stringify(result,null,2)+"\n");
