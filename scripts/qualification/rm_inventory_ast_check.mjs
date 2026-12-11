import {readFileSync} from "node:fs";
// Advisory parse-only AST reconciliation. Never authorizes release or CI skips.
function inspect(snapshot, tsv) {
  const lines=tsv.trimEnd().split(/\r?\n/);
  if(lines.shift()!=="kind\tpath\tline\towner\tdetail\tevidence")throw Error("Unexpected AST inventory header");
  const rows=lines.map(l=>{const a=l.split("\t");if(a.length!==6)throw Error("Malformed AST row");return {kind:a[0],path:a[1],line:a[2],owner:a[3],detail:a[4],evidence:a[5]};});
  const known=Object.keys(snapshot.controllers).sort();
  const found=[...new Set(rows.filter(r=>r.kind==="CONTROLLER").map(r=>r.owner))].sort();
  const missing=known.filter(n=>!found.includes(n)), extra=found.filter(n=>!known.includes(n));
  const mapping=rows.filter(r=>r.kind==="METHOD_MAPPING");
  const handler=(s)=>s.slice(s.indexOf("#")+1).split("(")[0];
  const byOwner=(s)=>s.split("#")[0];
  const reports=known.map(name=>{
    const expected=snapshot.operations.filter(o=>o.controller===name);
    const actual=mapping.filter(r=>byOwner(r.owner)===name);
    const missingHandlers=expected.filter(o=>!actual.some(r=>handler(r.owner)===o.handler)).map(o=>o.key);
    const extraHandlers=actual.filter(r=>!expected.some(o=>o.handler===handler(r.owner))).map(r=>r.owner);
    return {controller:name,expected:expected.length,annotations:actual.length,missingHandlers,extraHandlers};
  });
  const mismatches=reports.filter(r=>r.expected!==r.annotations||r.missingHandlers.length||r.extraHandlers.length);
  const counts={};for(const row of rows)counts[row.kind]=(counts[row.kind]||0)+1;
  return {schema:"RM-JAVA-AST-RECONCILIATION/1",staticSourceSha:snapshot.sourceSha,status:missing.length||extra.length||mismatches.length?"REVIEW_REQUIRED":"KNOWN_CONTROLLER_ANNOTATION_MATCH",counts,knownControllers:known.length,discoveredControllerAnnotations:found.length,missingControllers:missing,extraControllerCandidates:extra,mismatches,executionEvidence:"NOT_ASSERTED",sourceProvenance:"NOT_ASSERTED",limitations:["Annotation/simple-name discovery only; custom composed and inherited Spring mappings are not resolved","Method names and declaration counts only; no exact mapping expression or invocation overload resolution","Extra controllers may be legitimate non-API controllers; review rather than discard","TSV source checkout provenance must be established separately"]};
}

const [snapshot,tsv]=process.argv.slice(2);
if(!snapshot||!tsv)throw Error("Usage: node scripts/qualification/rm_inventory_ast_check.mjs STATIC.json AST.tsv");
const report=inspect(JSON.parse(readFileSync(snapshot,"utf8")),readFileSync(tsv,"utf8"));
process.stdout.write(JSON.stringify(report,null,2)+"\n");
if(report.status==="REVIEW_REQUIRED")process.exitCode=2;
