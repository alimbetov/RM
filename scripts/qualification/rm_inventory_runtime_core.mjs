// Runtime inventory is a structural candidate, never an execution admission manifest.
const flags = ["rm.security.native.qualification-enabled","rm.security.oidc.enabled",
  "rm.security.binary.qualification-enabled","rm.security.public-storefront.qualification-enabled",
  "rm.security.public-communications.qualification-enabled","rm.security.native.management-http-qualification-enabled",
  "rm.reporting.management.qualification-enabled","rm.evt.management.qualification-enabled"];
const policy=(op,f)=>{
  const file=op.contract.file.split("/").at(-1);
  const native=f[flags[0]],oidc=f[flags[1]],management=f[flags[5]];
  if(file==="rm-platform-health-v1.openapi.json")return true;
  if(file==="rm-public-storefront-v1.openapi.json")return f[flags[3]];
  if(file==="rm-public-communications-v1.openapi.json")return f[flags[4]];
  if(file==="rm-oidc-commercial-v1.openapi.json")return oidc;
  if(file==="rm-oidc-binary-v1.openapi.json")return oidc&&f[flags[2]];
  if(file==="rm-native-report-jobs-v1.staged.openapi.json")return native&&management&&f[flags[6]];
  if(file==="rm-native-evt-management-v1.staged.openapi.json")return native&&management&&f[flags[7]];
  if(op.scope==="ACTIVE_CONTRACT"&&["SESSION","CSRF_ONLY"].includes(op.admission))return native;
  throw Error("Unclassified profile rule: "+op.key);
};
function reconcile(snapshot,artifacts){
  const require=(ok,msg)=>{if(!ok)throw Error(msg)};
  require(snapshot.schema==="RM-TECHNICAL-INVENTORY/1"&&snapshot.qualification==="STATIC_CANDIDATE","Invalid static candidate");
  require(/^[0-9a-f]{40}$/.test(snapshot.sourceSha),"Missing static source SHA");
  require(snapshot.coverage.authoredDocumentsScanned===snapshot.coverage.authoredDocumentsExpected&&snapshot.unscannedContracts.length===0&&snapshot.findings.length===0,"Incomplete static candidate");
  require(snapshot.operations.length===snapshot.coverage.bindings&&new Set(snapshot.operations.map(o=>o.key)).size===snapshot.operations.length,"Invalid static route denominator");
  require(snapshot.operations.every(o=>o.contract&&o.frontend.enabled===false),"Static admission or contract drift");
  require(Array.isArray(artifacts)&&artifacts.length>0,"No runtime artifacts");
  const union=new Set(),profiles=[],seen=new Set();
  for(const doc of artifacts){
    require(doc.schema==="RM-TECHNICAL-INVENTORY-RUNTIME/1"&&doc.sourceSha===snapshot.sourceSha,"Runtime schema or SHA mismatch");
    require(doc.executionEvidence==="NOT_ASSERTED"&&doc.productionAdmission==="HOLD","Unexpected execution admission");
    require(typeof doc.context==="string"&&doc.context.length>0&&!seen.has(doc.context),"Duplicate or missing context");
    seen.add(doc.context);
    require(flags.every(k=>typeof doc.flags?.[k]==="boolean"),"Missing Boolean profile flag");
    const expected=new Map(snapshot.operations.filter(o=>policy(o,doc.flags)).map(o=>[o.key,o]));
    require(doc.operations&&doc.types&&Array.isArray(doc.securityChains),"Missing runtime graph");
    const actual=Object.keys(doc.operations);
    require(doc.routeCount===actual.length&&doc.typeCount===Object.keys(doc.types).length,"Runtime count mismatch");
    const missing=[...expected.keys()].filter(k=>!Object.hasOwn(doc.operations,k));
    const extra=actual.filter(k=>!expected.has(k));
    require(!missing.length&&!extra.length,"Profile route mismatch "+doc.context+" missing="+missing.join(",")+" extra="+extra.join(","));
    const chainReviews=[],typesForReview=[];
    require(doc.securityChains.every((c,i)=>c.index===i&&Array.isArray(c.filterTypes)&&Array.isArray(c.beanNames)),"Invalid security chain indexes");
    for(const key of actual){
      const op=doc.operations[key],e=expected.get(key);
      require(op.controller===e.controller&&op.handler===e.handler,"Handler mismatch "+key);
      require(op.wireEvidence==="NOT_ASSERTED"&&op.ownerPolicy==="NOT_ASSERTED"&&op.frontendEnabled===false,"Unexpected operation admission "+key);
      require(Object.hasOwn(doc.types,op.returnType),"Missing return type "+key);
      require(Array.isArray(op.parameters),"Missing parameter list "+key);
      for(const p of op.parameters)if(p.wireParameter)require(Object.hasOwn(doc.types,p.javaType),"Missing parameter type "+key);
      const s=op.security;
      require(s&&s.authorization==="NOT_ASSERTED"&&Array.isArray(s.matchingChainIndexes),"Invalid security observation "+key);
      require(s.matchingChainIndexes.every((i,j,a)=>Number.isInteger(i)&&i>=0&&i<doc.securityChains.length&&(j===0||a[j-1]<i)),"Invalid matching chain indexes "+key);
      require(s.firstChainIndex===(s.matchingChainIndexes[0]??null),"Invalid first matching chain "+key);
      if(s.firstChainIndex===null||doc.securityChains[s.firstChainIndex].beanNames.length===0)chainReviews.push(key);
      union.add(key);
    }
    for(const [id,t] of Object.entries(doc.types)){
      if(["OPAQUE","DEPTH_LIMIT","EXTERNAL_WRAPPER_OR_TYPE","NON_RECORD_REVIEW","ENTITY_EXPOSURE_REVIEW"].includes(t.kind)||t.enumWireReview||t.jacksonCustomShapeReview)typesForReview.push(id);
      for(const field of t.recordComponents??[])require(Object.hasOwn(doc.types,field.javaType),"Dangling record type "+id+"."+field.name);
      for(const [name,child] of Object.entries(t.jacksonSerializableProperties??{}))require(Object.hasOwn(doc.types,child),"Dangling Jackson property "+id+"."+name);
      if(t.component)require(Object.hasOwn(doc.types,t.component),"Dangling array type "+id);
    }
    profiles.push({context:doc.context,routes:actual.length,types:doc.typeCount,chainReviews:chainReviews.sort(),typeReview:typesForReview.sort()});
  }
  const missingUnion=snapshot.operations.filter(o=>!union.has(o.key)).map(o=>o.key).sort();
  return {schema:"RM-TECHNICAL-INVENTORY-RUNTIME-RECONCILIATION/1",sourceSha:snapshot.sourceSha,
    status:missingUnion.length?"PARTIAL_PROFILE_UNION":"STRUCTURAL_PROFILE_UNION_MATCH",
    routesObserved:union.size,routesExpected:snapshot.operations.length,missingUnion,
    profiles:profiles.sort((a,b)=>a.context.localeCompare(b.context)),
    executionEvidence:"NOT_ASSERTED",wireParity:"NOT_ASSERTED",ownerPolicy:"NOT_ASSERTED",productionAdmission:"HOLD"};
}
export {flags,policy,reconcile};
