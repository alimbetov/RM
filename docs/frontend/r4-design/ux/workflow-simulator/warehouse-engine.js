'use strict';
(function(root){
function initial(){return {positions:{A:{X:[10,3],Y:[5,1]},B:{X:[4,2],Y:[2,0]}},receipts:{},orders:{}}}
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

// Synthetic standard fulfillment only; not secure pickup or wire DTOs.
function orderCommand(s,c){
 const deny=code=>({state:s,code});
 if(c.tenant!=='DEMO'||!c.granted||!Array.isArray(c.scopes)||!c.scopes.includes(c.warehouse))return deny('DENIED');
 if(!['A','B'].includes(c.warehouse)||!['reserve','cancel','fulfill'].includes(c.action)||typeof c.orderId!=='string'||!/^order-[a-z0-9-]{1,60}$/.test(c.orderId)||typeof c.key!=='string'||!/^order-[a-z0-9-]{1,80}$/.test(c.key))return deny('INVALID');
 let lines=null;
 if(c.action==='reserve'){
  if(!Array.isArray(c.lines)||!c.lines.length||c.lines.length>2||c.lines.some(l=>!l||!['X','Y'].includes(l.item)||!Number.isSafeInteger(l.qty)||l.qty<1||l.qty>1000)||new Set(c.lines.map(l=>l.item)).size!==c.lines.length)return deny('INVALID');
  lines=c.lines.map(l=>({item:l.item,qty:l.qty})).sort((a,b)=>a.item.localeCompare(b.item));
 }
 const fp=JSON.stringify([c.action,c.orderId,c.warehouse,lines]);
 if(Object.hasOwn(s.receipts,c.key))return deny(s.receipts[c.key]===fp?'REPLAY':'KEY_CONFLICT');
 const old=s.orders[c.orderId];
 if(c.action==='reserve'){
  if(old)return deny('ORDER_EXISTS');
  if(lines.some(l=>{const [on,res]=s.positions[c.warehouse][l.item];return on-res<l.qty}))return deny('INSUFFICIENT');
 }else if(!old||old.warehouse!==c.warehouse||old.status!=='CONFIRMED')return deny('INVALID_STATE');
 const n=JSON.parse(JSON.stringify(s));
 if(c.action==='reserve'){
  for(const l of lines)n.positions[c.warehouse][l.item][1]+=l.qty;
  n.orders[c.orderId]={warehouse:c.warehouse,lines,status:'CONFIRMED'};
 }else{
  for(const l of old.lines){const p=n.positions[c.warehouse][l.item];p[1]-=l.qty;if(c.action==='fulfill')p[0]-=l.qty;}
  n.orders[c.orderId].status=c.action==='fulfill'?'COMPLETED':'CANCELLED';
 }
 n.receipts[c.key]=fp;
 return {state:n,code:'POSTED'};
}
const api=Object.freeze({initial,transfer,availability,orderCommand});
if(typeof module==='object'&&module.exports)module.exports=api;else root.RMWarehouseEngine=api;
})(globalThis);
