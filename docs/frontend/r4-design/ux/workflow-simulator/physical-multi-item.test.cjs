'use strict';
const assert=require('node:assert/strict');
const {initial,orderCommand,physicalCommand}=require('./warehouse-engine.js');
const base={tenant:'DEMO',granted:true,scopes:['A','B'],warehouse:'A',orderId:'order-physical'};
const reserve=()=>orderCommand(initial(),{...base,action:'reserve',key:'order-physical-reserve',mode:'PHYSICAL',lines:[{item:'X',qty:3},{item:'Y',qty:2}]}).state;
const cmd=(action,extra={})=>({...base,action,key:'physical-'+action.toLowerCase()+(extra.item?'-'+extra.item.toLowerCase():''),...extra});
function run(s,c,code='POSTED'){const before=JSON.stringify(s),r=physicalCommand(s,c);assert.equal(r.code,code);assert.equal(JSON.stringify(s),before);if(code!=='POSTED')assert.equal(r.state,s);for(const items of Object.values(r.state.positions))for(const [on,res] of Object.values(items))assert(on>=res&&res>=0);return r.state}
const go=(s,a,e={})=>run(s,cmd(a,e));
const picking=()=>go(reserve(),'start');
const picked=()=>go(go(picking(),'pick',{item:'X'}),'pick',{item:'Y'});
const ready=()=>go(picked(),'ready');
const sold=()=>go(ready(),'handover',{confirm:true});
const reversed=()=>go(picked(),'reverseStart');
const order=s=>s.orders[base.orderId];
const ret=(item,qty,returnId)=>cmd('returnReceive',{item,qty,returnId,key:'physical-'+returnId+'-receive'});
const inspect=id=>cmd('returnInspect',{returnId:id,disposition:'RESTOCK',key:'physical-'+id+'-inspect'});
const post=id=>cmd('returnPost',{returnId:id,key:'physical-'+id+'-post'});
const cases=[
 ['physical reserve mode',()=>assert.equal(order(reserve()).mode,'PHYSICAL')],
 ['generic fulfill denied',()=>assert.equal(orderCommand(reserve(),{...base,action:'fulfill',key:'order-generic-fulfill'}).code,'INVALID_STATE')],
 ['generic cancel denied',()=>assert.equal(orderCommand(reserve(),{...base,action:'cancel',key:'order-generic-cancel'}).code,'INVALID_STATE')],
 ['picking start preserves stock',()=>assert.deepEqual(picking().positions,reserve().positions)],
 ['ready before any pick denied',()=>run(picking(),cmd('ready'),'PICK_INCOMPLETE')],
 ['ready after only X denied',()=>run(go(picking(),'pick',{item:'X'}),cmd('ready'),'PICK_INCOMPLETE')],
 ['unknown line rejected',()=>run(picking(),cmd('pick',{item:'Z'}),'INVALID')],
 ['pick replay and duplicate',()=>{const c=cmd('pick',{item:'X'}),s=run(picking(),c);run(s,c,'REPLAY');run(s,{...c,key:'physical-new-pick'},'INVALID_STATE')}],
 ['ready after both lines',()=>{const s=ready();assert.equal(order(s).status,'READY_FOR_PICKUP');assert.deepEqual(s.positions,reserve().positions)}],
 ['explicit handover required',()=>run(ready(),cmd('handover'),'CONFIRM_REQUIRED')],
 ['handover once',()=>{const s=sold();assert.deepEqual(s.positions.A,{X:[7,3],Y:[3,1]});run(s,cmd('handover',{confirm:true}),'REPLAY')}],
 ['reverse keeps all reserves',()=>assert.deepEqual(reversed().positions,reserve().positions)],
 ['reverse incomplete denied',()=>run(go(reversed(),'reverseLine',{item:'X'}),cmd('reverseComplete'),'REVERSE_INCOMPLETE')],
 ['reverse complete releases only order reserves',()=>{const s=go(go(go(reversed(),'reverseLine',{item:'X'}),'reverseLine',{item:'Y'}),'reverseComplete');assert.deepEqual(s.positions,initial().positions);assert.equal(order(s).status,'CANCELLED')}],
 ['handover blocked during reverse',()=>run(reversed(),cmd('handover',{confirm:true}),'INVALID_STATE')],
 ['revocation denies replay',()=>{const c=cmd('pick',{item:'X'}),s=run(picking(),c);run(s,{...c,scopes:['B']},'DENIED')}],
 ['return receive and inspect do not change stock',()=>{const s=sold(),t=run(run(s,ret('X',2,'return-x')),inspect('return-x'));assert.deepEqual(t.positions,s.positions)}],
 ['return limit includes unposted claims',()=>{const s=run(sold(),ret('X',2,'return-x'));run(s,ret('X',2,'return-y'),'RETURN_LIMIT')}],
 ['post requires inspected evidence',()=>run(run(sold(),ret('X',1,'return-x')),post('return-x'),'INVALID_STATE')],
 ['two SKU restock and replay',()=>{let s=sold();for(const [item,qty,id] of [['X',2,'return-x'],['Y',1,'return-y']]){s=run(run(run(s,ret(item,qty,id)),inspect(id)),post(id));run(s,post(id),'REPLAY');run(s,{...post(id),key:'physical-new-'+id},'INVALID_STATE')}assert.deepEqual(s.positions.A,{X:[9,3],Y:[4,1]});run(s,ret('X',2,'return-z'),'RETURN_LIMIT')}]
];for(const [name,test] of cases){test();console.log('PASS '+name)}console.log(cases.length+'/'+cases.length+' synthetic cases');
