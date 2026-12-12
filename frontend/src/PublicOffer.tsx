import {useEffect,useState} from 'react';
import {publicOfferPath} from './api/nativeIam';
export type Card={publicRef:string;storeSlug:string;sku:string;title:string;description:string|null;locale:string;sourceLocale:string;unitPrice:number;currency:string;availabilityBand:string;itemKind:string;checkoutAllowed:boolean;offerRowVersion:number};
export function publicPreviewRef(location:URL,flag:unknown,dev:boolean):string|null{
 if(flag!=='true'||dev||location.protocol!=='https:'||!['localhost','127.0.0.1','[::1]'].includes(location.hostname)||location.username||location.password||!(location.pathname.endsWith('/app/')||location.pathname.endsWith('/app/index.html')))return null;
 return /^#public-offer\/([A-Za-z0-9_-]{32})$/.exec(location.hash)?.[1]??null;
}
export function cardValue(x:unknown,ref:string):Card|null{
 if(!x||typeof x!=='object')return null;const c=x as Record<string,unknown>;
 if(c.publicRef!==ref||typeof c.storeSlug!=='string'||typeof c.sku!=='string'||typeof c.title!=='string'||!(c.description===null||typeof c.description==='string')||typeof c.locale!=='string'||typeof c.sourceLocale!=='string'||typeof c.unitPrice!=='number'||!Number.isFinite(c.unitPrice)||c.unitPrice<=0||c.unitPrice>9999999999.9999||c.currency!=='KZT'||typeof c.availabilityBand!=='string'||(c.itemKind!=='PRODUCT'&&c.itemKind!=='SERVICE')||typeof c.checkoutAllowed!=='boolean'||typeof c.offerRowVersion!=='number'||!Number.isSafeInteger(c.offerRowVersion)||c.offerRowVersion<0)return null;
 return {publicRef:ref,storeSlug:c.storeSlug,sku:c.sku,title:c.title,description:c.description,locale:c.locale,sourceLocale:c.sourceLocale,unitPrice:c.unitPrice,currency:c.currency,availabilityBand:c.availabilityBand,itemKind:c.itemKind,checkoutAllowed:c.checkoutAllowed,offerRowVersion:c.offerRowVersion};
}
export function PublicOffer({reference}:{reference:string}){
 const [card,setCard]=useState<Card|null>(null),[status,setStatus]=useState('loading');
 useEffect(()=>{const abort=new AbortController();setCard(null);setStatus('loading');
 const clear=()=>{abort.abort();setCard(null);setStatus('unavailable');};
 window.addEventListener('hashchange',clear);window.addEventListener('pagehide',clear);
 void(async()=>{try{const r=await fetch(publicOfferPath(new URL(window.location.href),reference),{credentials:'omit',cache:'no-store',redirect:'error',mode:'same-origin',signal:abort.signal,headers:{Accept:'application/json'}});const c=r.ok?cardValue(await r.json(),reference):null;if(!abort.signal.aborted){setCard(c);setStatus(c?'ready':'unavailable');}}catch{if(!abort.signal.aborted)setStatus('unavailable');}})();
 return()=>{abort.abort();window.removeEventListener('hashchange',clear);window.removeEventListener('pagehide',clear);};
 },[reference]);
 return <main className="iam-qualification" aria-label="Публичная карточка предложения"><header><p className="eyebrow">RM · Публичная витрина · Qualification</p><h1>{card?.title??'Предложение'}</h1></header>
 {status==='loading'&&<p role="status">Загрузка предложения…</p>}{status==='unavailable'&&<p role="alert">Предложение недоступно.</p>}
 {card&&<section className="rm-panel"><p>{card.storeSlug} · {card.sku}</p><h2>{card.unitPrice} {card.currency}</h2>{card.description&&<p>{card.description}</p>}<p>{card.itemKind} · {card.availabilityBand}</p>{card.checkoutAllowed&&card.itemKind==='PRODUCT'&&<a href={'#buyer/'+card.publicRef} target="_blank" rel="noopener noreferrer">Перейти к оформлению заказа</a>}<p>Оформление заказа — после входа. Оплата не подключена.</p></section>}
 </main>;
}
