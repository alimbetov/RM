'use strict';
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

const el=id=>document.getElementById(id);let state=initial(),seq=0,last=null;
function command(){const dir=el('direction').value;return {tenant:el('tenant').value,granted:el('grant').checked,scopes:['A','B'].filter(x=>el('scope'+x).checked),from:dir[0],to:dir[1],item:el('sku').value,qty:Number(el('qty').value),key:'transfer-'+(++seq)}}
function render(){const b=el('balances');b.replaceChildren();for(const [w,items] of Object.entries(state.positions)){for(const [sku,[on,res]] of Object.entries(items)){const d=document.createElement('div');d.className='metric';const h=document.createElement('strong');h.textContent=w+' / '+sku;const t=document.createElement('span');t.textContent='On hand '+on+' · Reserved '+res+' · Available '+(on-res);d.append(h,t);b.append(d)}}const qty=Number(el('qty').value),sku=el('sku').value;el('availability').textContent=Number.isSafeInteger(qty)&&qty>0&&qty<=1000?(Object.values(state.positions).some(p=>p[sku][0]-p[sku][1]>=qty)?'INDICATIVE_AVAILABLE':'INSUFFICIENT_STOCK'):'INVALID_QUANTITY';el('replay').disabled=!last}
function apply(c){const r=transfer(state,c);state=r.state;el('status').textContent=r.code;const li=document.createElement('li');li.textContent=c.key+' · '+c.from+' → '+c.to+' · '+c.item+' × '+c.qty+' · '+r.code;el('history').prepend(li);render()}
el('transfer').addEventListener('click',()=>{const c=command();if(!Number.isSafeInteger(c.qty)||c.qty<1||c.qty>1000){el('status').textContent='INVALID_QUANTITY';return}last=c;apply(c)});
el('replay').addEventListener('click',()=>{if(last)apply({...last,tenant:el('tenant').value,granted:el('grant').checked,scopes:['A','B'].filter(x=>el('scope'+x).checked)})});
el('reset').addEventListener('click',()=>{state=initial();seq=0;last=null;el('history').replaceChildren();el('status').textContent='RESET';render()});
for(const id of ['qty','sku'])el(id).addEventListener('input',render);render();
