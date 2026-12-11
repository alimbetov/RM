'use strict';
const assert=require('node:assert/strict');
const {initial,orderCommand,transfer}=require('./warehouse-engine.js');
const cmd=(extra={})=>({tenant:'DEMO',granted:true,scopes:['A','B'],warehouse:'A',action:'reserve',orderId:'order-one',key:'order-reserve-one',lines:[{item:'X',qty:3},{item:'Y',qty:2}],...extra});
const run=(s,c,code)=>{const before=JSON.stringify(s);const r=orderCommand(s,c);assert.equal(r.code,code);assert.equal(JSON.stringify(s),before);if(code!=='POSTED')assert.equal(r.state,s);for(const items of Object.values(r.state.positions))for(const [on,res] of Object.values(items))assert(on>=res&&res>=0);return r.state};
const terminal=(action)=>cmd({action,key:'order-'+action+'-one'});
const cases=[
 ['atomic reserve',()=>{const s=run(initial(),cmd(),'POSTED');assert.deepEqual(s.positions.A,{X:[10,6],Y:[5,3]});assert.equal(s.orders['order-one'].status,'CONFIRMED')}],
 ['rollback second line',()=>run(initial(),cmd({lines:[{item:'X',qty:3},{item:'Y',qty:5}]}),'INSUFFICIENT')],
 ['rollback first line',()=>run(initial(),cmd({lines:[{item:'X',qty:8},{item:'Y',qty:2}]}),'INSUFFICIENT')],
 ['duplicate SKU rejected',()=>run(initial(),cmd({lines:[{item:'X',qty:1},{item:'X',qty:2}]}),'INVALID')],
 ['canonical replay and conflict',()=>{const s=run(initial(),cmd(),'POSTED');run(s,cmd({lines:[...cmd().lines].reverse()}),'REPLAY');run(s,cmd({lines:[{item:'X',qty:1}]}),'KEY_CONFLICT');run(s,cmd({scopes:['B']}),'DENIED')}],
 ['cancel all lines',()=>{const s=run(run(initial(),cmd(),'POSTED'),terminal('cancel'),'POSTED');assert.deepEqual(s.positions,initial().positions);assert.equal(s.orders['order-one'].status,'CANCELLED')}],
 ['fulfill once',()=>{const s=run(run(initial(),cmd(),'POSTED'),terminal('fulfill'),'POSTED');assert.deepEqual(s.positions.A,{X:[7,3],Y:[3,1]});run(s,terminal('fulfill'),'REPLAY');run(s,terminal('cancel'),'INVALID_STATE')}],
 ['cancel vs fulfill both serial orders',()=>{for(const [a,b] of [['cancel','fulfill'],['fulfill','cancel']]){const s=run(run(initial(),cmd(),'POSTED'),terminal(a),'POSTED');run(s,terminal(b),'INVALID_STATE')}}],
 ['competing multi-item reservations both serial orders',()=>{const a=cmd({lines:[{item:'X',qty:4},{item:'Y',qty:3}]}),b={...a,orderId:'order-two',key:'order-reserve-two'};for(const [first,second] of [[a,b],[b,a]]){const s=run(initial(),first,'POSTED');run(s,second,'INSUFFICIENT');assert.equal(Object.keys(s.orders).length,1)}}],
 ['transfer cannot consume newly reserved units',()=>{const s=run(initial(),cmd(),'POSTED');const r=transfer(s,{tenant:'DEMO',granted:true,scopes:['A','B'],from:'A',to:'B',item:'X',qty:5,key:'transfer-one'});assert.equal(r.code,'INSUFFICIENT');assert.equal(r.state,s)}]
];for(const [name,test] of cases){test();console.log('PASS '+name)}console.log(cases.length+'/'+cases.length+' synthetic cases');
