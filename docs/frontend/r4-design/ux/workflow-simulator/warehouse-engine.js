'use strict';
(function(root){
function initial(){return {positions:{A:{X:[10,3],Y:[5,1]},B:{X:[4,2],Y:[2,0]}},receipts:{},orders:{}}}
// Fixture authorization only. Reject malformed inputs before reading receipts.
function authorized(c,warehouses){return c!==null&&typeof c==='object'&&!Array.isArray(c)&&c.tenant==='DEMO'&&c.granted===true&&Array.isArray(c.scopes)&&warehouses.every(w=>c.scopes.includes(w));}
function transfer(s,c){
 if(!authorized(c,[c?.from,c?.to]))return {state:s,code:'DENIED'};
 if(!['A','B'].includes(c.from)||!['A','B'].includes(c.to)||c.from===c.to||!['X','Y'].includes(c.item)||!Number.isSafeInteger(c.qty)||c.qty<=0||c.qty>1000||typeof c.key!=='string'||!/^transfer-[a-z0-9-]{1,80}$/.test(c.key))return {state:s,code:'INVALID'};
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
 if(!authorized(c,[c?.warehouse]))return deny('DENIED');
 if(!['A','B'].includes(c.warehouse)||!['reserve','cancel','fulfill'].includes(c.action)||typeof c.orderId!=='string'||!/^order-[a-z0-9-]{1,60}$/.test(c.orderId)||typeof c.key!=='string'||!/^order-[a-z0-9-]{1,80}$/.test(c.key))return deny('INVALID');
 let lines=null;
 if(c.action==='reserve'){
  if(!Array.isArray(c.lines)||!c.lines.length||c.lines.length>2||c.lines.some(l=>!l||!['X','Y'].includes(l.item)||!Number.isSafeInteger(l.qty)||l.qty<1||l.qty>1000)||new Set(c.lines.map(l=>l.item)).size!==c.lines.length)return deny('INVALID');
  lines=c.lines.map(l=>({item:l.item,qty:l.qty})).sort((a,b)=>a.item.localeCompare(b.item));
 }
 const mode=c.action==='reserve'?(c.mode??'STANDARD'):null;
 if(c.action==='reserve'&&!['STANDARD','PHYSICAL'].includes(mode))return deny('INVALID');
 const fp=JSON.stringify([c.action,c.orderId,c.warehouse,lines,mode]);
 if(Object.hasOwn(s.receipts,c.key))return deny(s.receipts[c.key]===fp?'REPLAY':'KEY_CONFLICT');
 const old=s.orders[c.orderId];
 if(c.action==='reserve'){
  if(old)return deny('ORDER_EXISTS');
  if(lines.some(l=>{const [on,res]=s.positions[c.warehouse][l.item];return on-res<l.qty}))return deny('INSUFFICIENT');
 }else if(!old||old.mode==='PHYSICAL'||old.warehouse!==c.warehouse||old.status!=='CONFIRMED')return deny('INVALID_STATE');
 const n=JSON.parse(JSON.stringify(s));
 if(c.action==='reserve'){
  for(const l of lines)n.positions[c.warehouse][l.item][1]+=l.qty;
  n.orders[c.orderId]={warehouse:c.warehouse,lines,mode,status:'CONFIRMED',picked:[],reversed:[],returned:{X:0,Y:0},returns:{}};
 }else{
  for(const l of old.lines){const p=n.positions[c.warehouse][l.item];p[1]-=l.qty;if(c.action==='fulfill')p[0]-=l.qty;}
  n.orders[c.orderId].status=c.action==='fulfill'?'COMPLETED':'CANCELLED';
 }
 n.receipts[c.key]=fp;
 return {state:n,code:'POSTED'};
}

// Offline physical workflow; fixture permissions/proof, not actual wire contracts.
function physicalCommand(s,c){
 const deny=code=>({state:s,code});
 if(!authorized(c,[c?.warehouse]))return deny('DENIED');
 const actions=['start','pick','ready','handover','reverseStart','reverseLine','reverseComplete','returnReceive','returnInspect','returnPost'];
 if(!['A','B'].includes(c.warehouse)||!actions.includes(c.action)||typeof c.key!=='string'||!/^physical-[a-z0-9-]{1,80}$/.test(c.key)||typeof c.orderId!=='string'||!/^order-[a-z0-9-]{1,60}$/.test(c.orderId))return deny('INVALID');
 const a=c.action,o=s.orders[c.orderId];
 if(!o||o.mode!=='PHYSICAL'||o.warehouse!==c.warehouse)return deny('INVALID_STATE');
 const isReturn=a.startsWith('return');
 if(isReturn&&(typeof c.returnId!=='string'||!/^return-[a-z0-9-]{1,60}$/.test(c.returnId)))return deny('INVALID');
 if(a==='handover'&&c.confirm!==true)return deny('CONFIRM_REQUIRED');
 const line=o.lines.find(l=>l.item===c.item);
 if(['pick','reverseLine','returnReceive'].includes(a)&&!line)return deny('INVALID');
 if(a==='returnReceive'&&(!Number.isSafeInteger(c.qty)||c.qty<1))return deny('INVALID');
 const fp=JSON.stringify([a,c.orderId,c.warehouse,c.item??null,c.qty??null,c.returnId??null,c.disposition??null,c.confirm??null]);
 if(Object.hasOwn(s.receipts,c.key))return deny(s.receipts[c.key]===fp?'REPLAY':'KEY_CONFLICT');
 const r=isReturn?o.returns[c.returnId]:null;
 if(a==='start'&&o.status!=='CONFIRMED')return deny('INVALID_STATE');
 if(a==='pick'&&(o.status!=='PICKING'||o.picked.includes(c.item)))return deny('INVALID_STATE');
 if(a==='ready'&&(o.status!=='PICKING'||o.picked.length!==o.lines.length))return deny('PICK_INCOMPLETE');
 if(a==='handover'&&o.status!=='READY_FOR_PICKUP')return deny('INVALID_STATE');
 if(a==='reverseStart'&&!['PICKING','READY_FOR_PICKUP'].includes(o.status))return deny('INVALID_STATE');
 if(a==='reverseLine'&&(o.status!=='REVERSE_PICK_PENDING'||!o.picked.includes(c.item)||o.reversed.includes(c.item)))return deny('INVALID_STATE');
 if(a==='reverseComplete'&&(o.status!=='REVERSE_PICK_PENDING'||o.reversed.length!==o.picked.length))return deny('REVERSE_INCOMPLETE');
 if(isReturn&&o.status!=='COMPLETED')return deny('INVALID_STATE');
 if(a==='returnReceive'){
  if(r)return deny('INVALID_STATE');
  const pending=Object.values(o.returns).filter(x=>x.item===c.item&&x.status!=='POSTED').reduce((sum,x)=>sum+x.qty,0);
  if(o.returned[c.item]+pending+c.qty>line.qty)return deny('RETURN_LIMIT');
 }
 if(a==='returnInspect'&&(!r||r.status!=='RECEIVED'||c.disposition!=='RESTOCK'))return deny('INVALID_STATE');
 if(a==='returnPost'&&(!r||r.status!=='INSPECTED'))return deny('INVALID_STATE');
 const n=JSON.parse(JSON.stringify(s)),p=n.orders[c.orderId];
 switch(a){
 case 'start':p.status='PICKING';break;
 case 'pick':p.picked.push(c.item);break;
 case 'ready':p.status='READY_FOR_PICKUP';break;
 case 'reverseStart':p.status='REVERSE_PICK_PENDING';break;
 case 'reverseLine':p.reversed.push(c.item);break;
 case 'reverseComplete':case 'handover':
  for(const l of p.lines){const b=n.positions[p.warehouse][l.item];b[1]-=l.qty;if(a==='handover')b[0]-=l.qty;}
  p.status=a==='handover'?'COMPLETED':'CANCELLED';break;
 case 'returnReceive':p.returns[c.returnId]={item:c.item,qty:c.qty,status:'RECEIVED'};break;
 case 'returnInspect':p.returns[c.returnId].status='INSPECTED';break;
 case 'returnPost':{const t=p.returns[c.returnId];n.positions[p.warehouse][t.item][0]+=t.qty;p.returned[t.item]+=t.qty;t.status='POSTED';break;}
 }
 n.receipts[c.key]=fp;
 return {state:n,code:'POSTED'};
}
const api=Object.freeze({initial,transfer,availability,orderCommand,physicalCommand});
if(typeof module==='object'&&module.exports)module.exports=api;else root.RMWarehouseEngine=api;
})(globalThis);
