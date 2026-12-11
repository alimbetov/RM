function constants(src){
  const c={};
  function expression(s){return s.split(/\s*\+\s*/).map(p=>{p=p.trim();if(/^"[^"\\]*"$/.test(p))return JSON.parse(p);let k=p.replace(/^ApiRoutes\./,"");if(Object.hasOwn(c,k))return c[k];throw Error("Unsupported route expression: "+p)}).join("")}
  for(const m of src.matchAll(/public\s+static\s+final\s+String\s+(\w+)\s*=\s*([^;]+);/g))c[m[1]]=expression(m[2]);
  return expression;
}

function matcherIndex(sources,expr){
  const result={};
  for(const [file,source] of Object.entries(sources)){
    for(const m of source.matchAll(/\.requestMatchers\(\s*(?:org\.springframework\.http\.)?HttpMethod\.(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS)\s*,([\s\S]*?)\)\s*\.(authenticated|permitAll|denyAll)\s*\(\s*\)/g)){
      for(const e of m[2].split(",")){
        const key=m[1]+" "+expr(e);
        const row={file,line:source.slice(0,m.index).split("\n").length,decision:m[3]};
        (result[key]??=[]).push(row);
      }
    }
  }
  return result;
}

function authoredIndex(docs){
  const operations={},schemas={};
  const escapePointer=s=>s.replace(/~/g,"~0").replace(/\//g,"~1");
  for(const [file,doc] of Object.entries(docs)){
    const local=doc.components?.schemas??{};
    const resolve=(ref)=>{if(!ref.startsWith("#/components/schemas/"))throw Error("Unsupported schema ref "+file+" "+ref);let key=ref.slice(21).replace(/~1/g,"/").replace(/~0/g,"~");if(!Object.hasOwn(local,key))throw Error("Unresolved schema ref "+file+" "+ref);return file+ref};
    function walk(x,seen){
      if(!x||typeof x!=="object")return;
      if(typeof x.$ref==="string"){if(x.$ref.startsWith("#/components/schemas/"))seen.add(resolve(x.$ref));else if(!x.$ref.startsWith("#/"))throw Error("External ref "+file+" "+x.$ref)}
      for(const v of Object.values(x))walk(v,seen);
    }
    for(const [name,s] of Object.entries(local)){
      const refs=new Set();walk(s,refs);
      const id=file+"#/components/schemas/"+escapePointer(name);
      const fields=Object.entries(s.properties??{}).map(([field,shape])=>({field,required:(s.required??[]).includes(field),schema:shape}));
      schemas[id]={type:s.type??null,fields,refs:[...refs].sort(),schema:s};
    }
    for(const [path,methods] of Object.entries(doc.paths??{})){
      for(const [verb,op] of Object.entries(methods)){
        if(!/^(get|post|put|delete|patch|head|options|trace)$/.test(verb))continue;
        const key=verb.toUpperCase()+" "+path;
        if(operations[key])throw Error("Duplicate authored route "+key);
        const refs=new Set();walk(op,refs);walk(methods.parameters??[],refs);
        const closure=new Set(refs),pending=[...refs];
        while(pending.length){for(const ref of schemas[pending.pop()]?.refs??[]){if(!closure.has(ref)){closure.add(ref);pending.push(ref)}}}
        operations[key]={file,pointer:"#/paths/"+escapePointer(path)+"/"+verb,operationId:op.operationId??null,contractStatus:op["x-rm-contract-status"]??null,parameters:[...(methods.parameters??[]),...(op.parameters??[])],requestBody:op.requestBody??null,responses:op.responses??{},schemaRefs:[...closure].sort(),wireStatus:"NOT_ASSERTED"};
      }
    }
  }
  return {operations,schemas};
}

function collect(input){
  const {sha,tree,baselineTree,files}=input;
  const byPath=Object.fromEntries(tree.map(x=>[x.path,x.sha])),old=Object.fromEntries(baselineTree.map(x=>[x.path,x.sha]));
  const m=JSON.parse(files["docs/frontend/r3/controller-api-page-matrix-v0.4.json"]);
  const rows=s=>s.split(/\r?\n/).map(l=>l.trim()).filter(l=>l&&!l.startsWith("#"));
  const native={}, non=new Set();
  for(const l of rows(files["src/test/resources/contracts/native-v1.routes"])){let [verb,path,admission,...tail]=l.split(/\s+/);let k=verb+" "+path;if(tail.length||!["SESSION","CSRF_ONLY"].includes(admission)||native[k])throw Error("Invalid native inventory "+l);native[k]=admission}
  for(const l of rows(files["src/test/resources/contracts/non-native-v1.routes"])){if(non.has(l)||native[l])throw Error("Duplicate active route "+l);non.add(l)}
  const pending=rows(files["src/test/resources/contracts/openapi-v1.pending.routes"]);
  const frows=files["docs/reviews/RM-FAS-AUDIT-REGISTER.md"].split("\n").filter(l=>/^\|.*\| operation \|/.test(l));
  const fas=new Map();for(const l of frows){let a=l.split("|").map(s=>s.trim());let k=a[2].replace(/`/g,"");if(fas.has(k))throw Error("Duplicate FAS route "+k);fas.set(k,a[4].replace(/`/g,""))}
  const securitySources=Object.fromEntries(Object.entries(files).filter(([p])=>/\/(?:RmNativeHttpSecurity|NativeManagementQualificationAdmission|RmOidcHttpSecurity|RmPublicStorefrontHttpSecurity|RmPublicCommunicationsHttpSecurity)\.java$/.test(p)));
  const matchers=matcherIndex(securitySources,constants(files["src/main/java/kz/rm/url/ApiRoutes.java"]));
  const docs=Object.fromEntries(Object.entries(files).filter(([p])=>/\.openapi\.json$/.test(p)).map(([p,s])=>[p,JSON.parse(s)]));
  const authored=authoredIndex(docs);
  const seen=new Set(),ids=new Set(),controllers={},findings=[],operations=[];
  const add=(code,key,detail)=>findings.push({code,key,detail});
  for(const o of m.operations){
    const key=o.route;if(seen.has(key))throw Error("Duplicate matrix route "+key);seen.add(key);
    if(!o.operationId||ids.has(o.operationId))add("OPERATION_ID_DRIFT",key,"Missing or duplicate matrix operationId");ids.add(o.operationId);
    const active=Object.hasOwn(native,key)||non.has(key);if(active!==(o.scope==="ACTIVE_CONTRACT"))add("SCOPE_DRIFT",key,"Frozen active vs historical matrix");
    const p="src/main/java/"+o.controller.replace(/\./g,"/")+".java";
    const same=!!byPath[p]&&byPath[p]===old[p];
    if(!same)add("CONTROLLER_BLOB_DRIFT",key,p);
    const c=controllers[o.controller]??={source:p,blob:byPath[p]??null,baselineBlob:old[p]??null,active:0,staged:0,routeKeys:[]};c[active?"active":"staged"]++;c.routeKeys.push(key);
    const rules=matchers[key]??[];
    const expected=native[key]==="CSRF_ONLY"?"permitAll":native[key]==="SESSION"||!active?"authenticated":null;
    const securityStatus=expected?(rules.some(r=>r.decision===expected)?"EXACT_SOURCE_MATCHER_FOUND":"MATCHER_REVIEW_REQUIRED"):rules.length?"EXACT_SOURCE_MATCHER_FOUND":"CHAIN_REVIEW_REQUIRED";
    if(expected&&securityStatus!=="EXACT_SOURCE_MATCHER_FOUND")add("SECURITY_MATCHER_GAP",key,expected);
    const contract=authored.operations[key]??null;
    if(contract&&contract.operationId!==o.operationId)add("AUTHORED_ID_RECONCILIATION",key,contract.operationId+" vs "+o.operationId);
    if(!contract&&Object.keys(docs).some(p=>p.endsWith("/"+o.contract)))add("AUTHORED_ROUTE_GAP",key,o.contract);
    operations.push({key,operationId:o.operationId,controller:o.controller,handler:o.handler,scope:o.scope,admission:native[key]??o.transportAdmission,controllerBinding:same?"HISTORICAL_BINDING_UNCHANGED_CONTROLLER_BLOB":"REVIEW_REQUIRED",contract,contractCandidate:o.contract,javaDtoCandidate:{request:o.requestDtoTypes??null,returnType:o.returnType??null,responseFields:o.responseFields??null,source:"HISTORICAL_MATRIX",status:"NOT_ASSERTED"},security:{status:securityStatus,sourceMatchers:rules,historicalPermissionSubset:o.sourceReviewedPermissionSubset??null,historicalSemanticCandidate:o.sourceSemanticEvidence??null,ownerPolicy:"NOT_ASSERTED",runtime:"NOT_ASSERTED"},frontend:{pages:o.pageIds??[],candidateBsrIds:o.candidateBsrIds??[],disposition:o.actionDisposition,enabled:false},fas:{historicalAcceptedSha:fas.get(key)??null,applicability:"NOT_ASSERTED"},runtime:"NOT_ASSERTED"});
  }
  for(const key of [...Object.keys(native),...non])if(!seen.has(key))add("UNBOUND_ACTIVE_ROUTE",key,"No historical binding");
  for(const key of fas.keys())if(!seen.has(key))add("UNBOUND_FAS_ROUTE",key,"Review register");
  for(const key of Object.keys(authored.operations))if(!seen.has(key))add("UNBOUND_AUTHORED_ROUTE",key,"Review route and scope");
  for(const p of Object.keys(byPath).filter(p=>/^src\/main\/java\/.*Controller\.java$/.test(p)))if(!Object.values(controllers).some(c=>c.source===p))add("UNBOUND_CONTROLLER_FILE",p,"Review actual MVC mappings");
  for(const key of Object.keys(matchers))if(!seen.has(key))add("UNBOUND_EXPLICIT_MATCHER",key,"Review exact matcher; do not auto-delete");
  const sort=(a,b)=>a.key.localeCompare(b.key)||a.code?.localeCompare(b.code??"")||0;
  operations.sort(sort);findings.sort(sort);
  const allDocPaths=Object.keys(byPath).filter(p=>/^(docs\/api\/.*\.openapi\.json|docs\/spec\/rm-native-.*\.staged\.openapi\.json)$/.test(p)).sort();
  const changedJava=[...new Set([...Object.keys(byPath),...Object.keys(old)])].filter(p=>p.startsWith("src/main/java/")&&p.endsWith(".java")&&byPath[p]!==old[p]).sort();
  return {schema:"RM-TECHNICAL-INVENTORY/1",sourceSha:sha,matrixBaseline:m.reviewedHead,qualification:"STATIC_CANDIDATE",runtime:"NOT_ASSERTED",productionAdmission:"HOLD",inputFingerprints:Object.fromEntries(Object.keys(files).sort().map(p=>[p,byPath[p]??null])),coverage:{controllers:Object.keys(controllers).length,active:Object.keys(native).length+non.size,native:Object.keys(native).length,nonNative:non.size,staged:operations.filter(o=>o.scope==="STAGED_HOLD").length,bindings:operations.length,fasHistorical:fas.size,unchangedControllerBindings:operations.filter(o=>o.controllerBinding==="HISTORICAL_BINDING_UNCHANGED_CONTROLLER_BLOB").length,authoredDocumentsScanned:Object.keys(docs).length,authoredDocumentsExpected:allDocPaths.length,authoredRoutesScanned:Object.keys(authored.operations).length,authoredSchemas:Object.keys(authored.schemas).length,authoredFields:Object.values(authored.schemas).reduce((n,s)=>n+s.fields.length,0),sourceMatcherFound:operations.filter(o=>o.security.status==="EXACT_SOURCE_MATCHER_FOUND").length,ownerPolicyQualified:0,uiQualified:0,pendingRoutes:pending.length,findings:findings.length},unscannedContracts:allDocPaths.filter(p=>!Object.hasOwn(docs,p)),changedProductionJavaSinceMatrix:changedJava,controllers,operations,schemas:authored.schemas,findings};
}

function compactSnapshot(snapshot) {
  return {...snapshot,operations:snapshot.operations.map(o=>({...o,contract:o.contract?{file:o.contract.file,pointer:o.contract.pointer,operationId:o.contract.operationId,contractStatus:o.contract.contractStatus,schemaRefs:o.contract.schemaRefs,wireStatus:o.contract.wireStatus}:null})),schemas:Object.fromEntries(Object.entries(snapshot.schemas).map(([k,v])=>[k,{type:v.type,fields:v.fields,refs:v.refs}])),projection:"COMPACT_INDEX"};
}
function verifyComplete(snapshot) {
  if(snapshot.schema!=="RM-TECHNICAL-INVENTORY/1"||snapshot.qualification!=="STATIC_CANDIDATE"||snapshot.runtime!=="NOT_ASSERTED"||snapshot.productionAdmission!=="HOLD")throw Error("Unexpected snapshot status");
  const c=snapshot.coverage;
  if(c.authoredDocumentsScanned!==c.authoredDocumentsExpected||snapshot.unscannedContracts.length||c.authoredRoutesScanned!==c.bindings||snapshot.operations.some(o=>!o.contract))throw Error("Incomplete authored contract scan");
  if(c.bindings!==snapshot.operations.length||c.active+c.staged!==c.bindings||c.controllers!==Object.keys(snapshot.controllers).length||c.authoredSchemas!==Object.keys(snapshot.schemas).length)throw Error("Coverage denominator drift");
  if(new Set(snapshot.operations.map(o=>o.key)).size!==c.bindings)throw Error("Duplicate operation key");
  if(snapshot.findings.length||c.pendingRoutes)throw Error("Unresolved structural findings; inspect snapshot");
  if(snapshot.operations.some(o=>o.frontend.enabled!==false||o.runtime!=="NOT_ASSERTED"||o.fas.applicability!=="NOT_ASSERTED"||o.security.ownerPolicy!=="NOT_ASSERTED"))throw Error("Unexpected admission claim");
  for(const o of snapshot.operations)for(const ref of o.contract.schemaRefs)if(!Object.hasOwn(snapshot.schemas,ref))throw Error("Dangling operation schema ref "+ref);
  for(const schema of Object.values(snapshot.schemas))for(const ref of schema.refs)if(!Object.hasOwn(snapshot.schemas,ref))throw Error("Dangling schema ref "+ref);
  return snapshot.coverage;
}

export {constants, matcherIndex, authoredIndex, collect, compactSnapshot, verifyComplete};
