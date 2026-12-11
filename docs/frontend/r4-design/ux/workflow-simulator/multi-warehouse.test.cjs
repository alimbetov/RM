'use strict';
// Offline invariant model, not an HTTP or PostgreSQL test.
const assert=require('node:assert/strict');
function initial(){return {positions:{A:{X:[10,3],Y:[5,1]},B:{X:[4,2],Y:[2,0]}},receipts:{}}}
function transfer(s,c){
 if(c.tenant!=='DEMO'||!c.granted||!c.scopes.includes(c.from)||!c.scopes.includes(c.to))return {state:s,code:'DENIED'};
 if(!['A','B'].includes(c.from)||!['A','B'].includes(c.to)||c.from===c.to||!['X','Y'].includes(c.item)||!Number.isSafeInteger(c.qty)||c.qty<=0||!c.key)return {state:s,code:'INVALID'};
 const fp=JSON.stringify([c.from,c.to,c.item,c.qty]);
 if(Object.hasOwn(s.receipts,c.key))return {state:s,code:s.receipts[c.key]===fp?'REPLAY':'KEY_CONFLICT'};
 const [on,res]=s.positions[c.from][c.item];
 if(on-res<c.qty)return {state:s,code:'INSUFFICIENT'};
 const n=JSON.parse(JSON.stringify(s));n.positions[c.from][c.item][0]-=c.qty;n.positions[c.to][c.item][0]+=c.qty;n.receipts[c.key]=fp;
 return {state:n,code:'POSTED'};
}
const cmd=(extra={})=>({tenant:'DEMO',granted:true,scopes:['A','B'],from:'A',to:'B',item:'X',qty:4,key:'transfer-one',...extra});
function invariant(s){for(const item of ['X','Y']){const a=s.positions.A[item],b=s.positions.B[item],orig=initial();assert(a[0]>=a[1]&&b[0]>=b[1]&&a[1]>=0&&b[1]>=0);assert.equal(a[0]+b[0],orig.positions.A[item][0]+orig.positions.B[item][0]);assert.equal(a[1],orig.positions.A[item][1]);assert.equal(b[1],orig.positions.B[item][1]);}}
const cases=[
 ['transfer and replay',()=>{const r=transfer(initial(),cmd());assert.equal(r.code,'POSTED');invariant(r.state);assert.equal(transfer(r.state,cmd()).code,'REPLAY');assert.equal(transfer(r.state,cmd({qty:3})).code,'KEY_CONFLICT');assert.equal(transfer(r.state,cmd({scopes:['A']})).code,'DENIED')}],
 ['reserved stock protected',()=>assert.equal(transfer(initial(),cmd({qty:8})).code,'INSUFFICIENT')],
 ['tenant and scope denial',()=>{for(const c of [cmd({tenant:'OTHER'}),cmd({granted:false}),cmd({scopes:['B']})]){const s=initial(),r=transfer(s,c);assert.equal(r.code,'DENIED');assert.equal(r.state,s)}}],
 ['opposite directions serial permutations',()=>{const a=cmd(),b=cmd({from:'B',to:'A',qty:2,key:'transfer-two'});for(const seq of [[a,b],[b,a]]){let s=initial();for(const c of seq){const r=transfer(s,c);assert.equal(r.code,'POSTED');s=r.state;invariant(s)}assert.deepEqual(s.positions.A.X,[8,3])}}],
 ['competing withdrawals serial permutations',()=>{const a=cmd({qty:5}),b=cmd({qty:5,key:'transfer-two'});for(const seq of [[a,b],[b,a]]){const r=transfer(initial(),seq[0]);assert.equal(r.code,'POSTED');const t=transfer(r.state,seq[1]);assert.equal(t.code,'INSUFFICIENT');assert.equal(t.state,r.state);invariant(t.state)}}],
 ['second SKU independent',()=>{const r=transfer(initial(),cmd({item:'Y',qty:3}));assert.equal(r.code,'POSTED');assert.deepEqual(r.state.positions.A.X,[10,3]);invariant(r.state)}],
 ['no cross-warehouse aggregation for public availability',()=>{const s=initial();const fits=q=>Object.values(s.positions).some(p=>p.X[0]-p.X[1]>=q);assert.equal(fits(8),false);assert.equal(fits(7),true)}]
];for(const [name,test] of cases){test();console.log('PASS '+name)}console.log(cases.length+'/'+cases.length+' synthetic cases');
