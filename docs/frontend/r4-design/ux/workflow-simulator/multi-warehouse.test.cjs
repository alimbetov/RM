'use strict';
// Offline invariant model, not an HTTP or PostgreSQL test.
const assert=require('node:assert/strict');
const {initial,transfer,availability}=require('./warehouse-engine.js');
const cmd=(extra={})=>({tenant:'DEMO',granted:true,scopes:['A','B'],from:'A',to:'B',item:'X',qty:4,key:'transfer-one',...extra});
function invariant(s){for(const item of ['X','Y']){const a=s.positions.A[item],b=s.positions.B[item],orig=initial();assert(a[0]>=a[1]&&b[0]>=b[1]&&a[1]>=0&&b[1]>=0);assert.equal(a[0]+b[0],orig.positions.A[item][0]+orig.positions.B[item][0]);assert.equal(a[1],orig.positions.A[item][1]);assert.equal(b[1],orig.positions.B[item][1]);}}
const cases=[
 ['transfer and replay',()=>{const r=transfer(initial(),cmd());assert.equal(r.code,'POSTED');invariant(r.state);assert.equal(transfer(r.state,cmd()).code,'REPLAY');assert.equal(transfer(r.state,cmd({qty:3})).code,'KEY_CONFLICT');assert.equal(transfer(r.state,cmd({scopes:['A']})).code,'DENIED')}],
 ['reserved stock protected',()=>assert.equal(transfer(initial(),cmd({qty:8})).code,'INSUFFICIENT')],
 ['tenant and scope denial',()=>{for(const c of [cmd({tenant:'OTHER'}),cmd({granted:false}),cmd({scopes:['B']})]){const s=initial(),r=transfer(s,c);assert.equal(r.code,'DENIED');assert.equal(r.state,s)}}],
 ['opposite directions serial permutations',()=>{const a=cmd(),b=cmd({from:'B',to:'A',qty:2,key:'transfer-two'});for(const seq of [[a,b],[b,a]]){let s=initial();for(const c of seq){const r=transfer(s,c);assert.equal(r.code,'POSTED');s=r.state;invariant(s)}assert.deepEqual(s.positions.A.X,[8,3])}}],
 ['competing withdrawals serial permutations',()=>{const a=cmd({qty:5}),b=cmd({qty:5,key:'transfer-two'});for(const seq of [[a,b],[b,a]]){const r=transfer(initial(),seq[0]);assert.equal(r.code,'POSTED');const t=transfer(r.state,seq[1]);assert.equal(t.code,'INSUFFICIENT');assert.equal(t.state,r.state);invariant(t.state)}}],
 ['second SKU independent',()=>{const r=transfer(initial(),cmd({item:'Y',qty:3}));assert.equal(r.code,'POSTED');assert.deepEqual(r.state.positions.A.X,[10,3]);invariant(r.state)}],
 ['no cross-warehouse aggregation for public availability',()=>{const s=initial();assert.equal(availability(s,'X',8),'INSUFFICIENT_STOCK');assert.equal(availability(s,'X',7),'INDICATIVE_AVAILABLE')}]
];for(const [name,test] of cases){test();console.log('PASS '+name)}console.log(cases.length+'/'+cases.length+' synthetic cases');
