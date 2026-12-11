'use strict';
(function(root){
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
function availability(s,item,qty){if(!['X','Y'].includes(item)||!Number.isSafeInteger(qty)||qty<1||qty>1000)return 'INVALID_QUANTITY';return Object.values(s.positions).some(p=>p[item][0]-p[item][1]>=qty)?'INDICATIVE_AVAILABLE':'INSUFFICIENT_STOCK';}
const api=Object.freeze({initial,transfer,availability});
if(typeof module==='object'&&module.exports)module.exports=api;else root.RMWarehouseEngine=api;
})(globalThis);
