'use strict';
const {initial,transfer,availability}=globalThis.RMWarehouseEngine;
const el=id=>document.getElementById(id);let state=initial(),seq=0,last=null;
function command(){const dir=el('direction').value;return {tenant:el('tenant').value,granted:el('grant').checked,scopes:['A','B'].filter(x=>el('scope'+x).checked),from:dir[0],to:dir[1],item:el('sku').value,qty:Number(el('qty').value),key:'transfer-'+(++seq)}}
function render(){const b=el('balances');b.replaceChildren();for(const [w,items] of Object.entries(state.positions)){for(const [sku,[on,res]] of Object.entries(items)){const d=document.createElement('div');d.className='metric';const h=document.createElement('strong');h.textContent=w+' / '+sku;const t=document.createElement('span');t.textContent='On hand '+on+' · Reserved '+res+' · Available '+(on-res);d.append(h,t);b.append(d)}}const qty=Number(el('qty').value),sku=el('sku').value;el('availability').textContent=availability(state,sku,qty);el('replay').disabled=!last}
function apply(c){const r=transfer(state,c);state=r.state;el('status').textContent=r.code;const li=document.createElement('li');li.textContent=c.key+' · '+c.from+' → '+c.to+' · '+c.item+' × '+c.qty+' · '+r.code;el('history').prepend(li);render()}
el('transfer').addEventListener('click',()=>{const c=command();if(!Number.isSafeInteger(c.qty)||c.qty<1||c.qty>1000){el('status').textContent='INVALID_QUANTITY';return}last=c;apply(c)});
el('replay').addEventListener('click',()=>{if(last)apply({...last,tenant:el('tenant').value,granted:el('grant').checked,scopes:['A','B'].filter(x=>el('scope'+x).checked)})});
el('reset').addEventListener('click',()=>{state=initial();seq=0;last=null;el('history').replaceChildren();el('status').textContent='RESET';render()});
for(const id of ['qty','sku'])el(id).addEventListener('input',render);render();
