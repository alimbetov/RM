'use strict';
const engine=require('./engine.js');
function runTests(engine){
 let tests=[];function check(name,fn){try{fn();tests.push({name,pass:true});}catch(e){tests.push({name,pass:false,error:e.message});}}
 function assert(x,m){if(!x)throw Error(m||"assertion");}
 let seq=0;const command=(s,id,extra={})=>({action:id,role:engine.definitions[id].role,granted:true,tenant:"DEMO",expectedVersion:s.version,requestKey:"demo-key-"+String(++seq).padStart(4,"0"),...extra});
 const apply=(s,id,extra={})=>{const r=engine.execute(s,command(s,id,extra));assert(r.changed,id+":"+r.code);assert(engine.invariant(r.state),"invariant");return r.state};
 const chain=(s,ids)=>ids.reduce((a,id)=>apply(a,id),s);
 const crm=()=>chain(engine.initial(),["client","interaction","next","task","taskStart","taskComplete"]);
 const confirmed=(channel="order")=>chain(channel==="order"?crm():engine.initial(),["receive",channel,"reserve"]);
 const ready=(channel="order")=>chain(confirmed(channel),["assign","pickStart","pickLine","ready"]);
 const sold=(channel="order")=>apply(chain(ready(channel),["proof","preview"]),"handover",{choice:"CONFIRM"});
 const inspected=choice=>apply(chain(sold(),["returnRequest","returnReview","returnApprove","returnProof","returnReceive"]),"inspect",{choice});
 function denial(s,id,extra,code){const before=JSON.stringify(s);const r=engine.execute(s,command(s,id,extra));assert(!r.changed&&r.code===code,r.code);assert(JSON.stringify(r.state)===before,"side effect");}
 check("CRM journey",()=>assert(crm().task==="COMPLETED"));
 check("manual reserve",()=>{const s=confirmed();assert(s.reserved===3&&s.onHand===10)});
 check("QR reserve",()=>assert(confirmed("qr").orderChannel==="QR"));
 check("insufficient inventory",()=>denial(apply(crm(),"order"),"reserve",{},"INSUFFICIENT_STOCK"));
 check("wrong role",()=>denial(engine.initial(),"receive",{role:"BUYER"},"DENIED"));
 check("revoked grant",()=>denial(engine.initial(),"receive",{granted:false},"DENIED"));
 check("foreign tenant",()=>denial(engine.initial(),"receive",{tenant:"OTHER"},"DENIED"));
 check("stale version",()=>denial(engine.initial(),"receive",{expectedVersion:99},"STALE_SIMULATION_VERSION"));
 check("no key",()=>denial(engine.initial(),"receive",{requestKey:""},"MISSING_FIXTURE_KEY"));
 check("receipt replay",()=>{const s=engine.initial(),c=command(s,"receive"),r=engine.execute(s,c),rr=engine.execute(r.state,c);assert(rr.code==="EXACT_REPLAY_NO_EFFECT"&&!rr.changed&&rr.state.onHand===10)});
 check("key conflict",()=>{const s=engine.initial(),c=command(s,"receive"),r=engine.execute(s,c);const rr=engine.execute(r.state,{...c,choice:"changed"});assert(rr.code==="KEY_CONFLICT"&&!rr.changed)});
 check("revoked replay denied",()=>{const s=engine.initial(),c=command(s,"receive"),r=engine.execute(s,c);assert(engine.execute(r.state,{...c,granted:false}).code==="DENIED")});
 check("lost response and reread",()=>{const s=engine.initial(),c=command(s,"receive",{loseResponse:true}),r=engine.execute(s,c);assert(r.changed&&r.code==="UNKNOWN_RESPONSE_READ_REQUIRED"&&r.state.onHand===10);assert(engine.execute(r.state,{...c,loseResponse:false}).code==="EXACT_REPLAY_NO_EFFECT")});
 check("cancel releases reservation",()=>{const s=apply(confirmed(),"cancel");assert(s.reserved===0&&s.onHand===10&&s.order==="CANCELLED")});
 check("pick requires assignment",()=>denial(confirmed(),"pickStart",{},"PICK_ASSIGNMENT_REQUIRED"));
 check("ready requires picked line",()=>denial(chain(confirmed(),["assign","pickStart"]),"ready",{},"PICK_INCOMPLETE"));
 check("handover requires confirmation",()=>denial(chain(ready(),["proof","preview"]),"handover",{},"FRESH_PREVIEW_AND_CONFIRM_REQUIRED"));
 check("proof rotation invalidates preview",()=>denial(chain(ready(),["proof","preview","proof"]),"handover",{choice:"CONFIRM"},"FRESH_PREVIEW_AND_CONFIRM_REQUIRED"));
 check("one physical stock effect",()=>{const s=sold();assert(s.onHand===7&&s.reserved===0&&s.fulfilled===3);denial(s,"handover",{choice:"CONFIRM"},"FRESH_PREVIEW_AND_CONFIRM_REQUIRED")});
 check("QR handover",()=>assert(sold("qr").fulfilled===3));
 check("return rejected no stock effect",()=>{const s=chain(sold(),["returnRequest","returnReview","returnReject"]);assert(s.onHand===7&&s.returnState==="REJECTED")});
 check("return requires proof",()=>denial(chain(sold(),["returnRequest","returnReview","returnApprove"]),"returnReceive",{},"RETURN_PROOF_REQUIRED"));
 check("restock once",()=>{const s=apply(inspected("RESTOCK"),"post");assert(s.onHand===8&&s.restocked===1);denial(s,"post",{},"RETURN_POST_STATE")});
 check("write-off no restock",()=>{const s=apply(inspected("WRITE_OFF"),"post");assert(s.onHand===7&&s.disposed===1)});
 check("quarantine then restock",()=>{const q=apply(inspected("QUARANTINE"),"post");assert(q.onHand===7&&q.quarantined===1);const s=apply(q,"resolve",{choice:"RESTOCK"});assert(s.onHand===8&&s.quarantined===0);denial(s,"resolve",{choice:"RESTOCK"},"QUARANTINE_STATE_OR_CHOICE")});
 check("quarantine then dispose",()=>{const s=apply(apply(inspected("QUARANTINE"),"post"),"resolve",{choice:"DISPOSE"});assert(s.onHand===7&&s.disposed===1&&s.quarantined===0)});
 check("no-show preserves stock and revokes proof",()=>{const s=apply(chain(ready(),["proof","preview"]),"noShow");assert(s.order==="REVERSE_PICK_PENDING"&&s.reserved===3&&s.onHand===10&&s.proof===0&&s.preview===0);denial(s,"handover",{choice:"CONFIRM"},"FRESH_PREVIEW_AND_CONFIRM_REQUIRED")});
 check("reverse complete requires physical confirmation",()=>denial(apply(ready(),"noShow"),"reverseComplete",{},"REVERSE_PICK_INCOMPLETE"));
 check("reverse line does not release stock",()=>{const s=chain(ready(),["noShow","reverseLine"]);assert(s.onHand===10&&s.reserved===3&&s.fulfilled===0);denial(s,"reverseLine",{},"REVERSE_PICK_LINE_STATE")});
 check("no-show recovery releases exactly once",()=>{const s=chain(ready(),["noShow","reverseLine","reverseComplete"]);assert(s.onHand===10&&s.reserved===0&&s.fulfilled===0&&s.order==="CANCELLED");denial(s,"reverseComplete",{},"REVERSE_PICK_INCOMPLETE")});
 check("no-show after handover denied",()=>denial(sold(),"noShow",{},"REVERSE_PICK_STATE_INVALID"));
 check("reverse scope denied without effect",()=>denial(apply(ready(),"noShow"),"reverseLine",{granted:false},"DENIED"));
 check("reverse exact replay no effect",()=>{const s=chain(ready(),["noShow","reverseLine"]),c=command(s,"reverseComplete"),r=engine.execute(s,c);assert(r.changed&&r.state.reserved===0);const rr=engine.execute(r.state,c);assert(!rr.changed&&rr.code==="EXACT_REPLAY_NO_EFFECT"&&rr.state.onHand===10)});
 return tests;
}
const results=runTests(engine);for(const t of results)console.log((t.pass?'PASS ':'FAIL ')+t.name+(t.error?' '+t.error:''));if(results.some(t=>!t.pass))process.exitCode=1;
