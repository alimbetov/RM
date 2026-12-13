import {useEffect,useRef,useState} from 'react';
import {createNativeIamCandidate,publicOfferPath,IamFailure,buyerPriceConflict} from './api/nativeIam';
import type {BuyerDetail,BuyerOrder,BuyerProof,ReturnSummary,IamPage} from './api/nativeIam';
import {cardValue} from './PublicOffer';
import type {Card} from './PublicOffer';
import {buyerQuoteDecision,buyerQuoteTotal} from './buyerPrice';

export function buyerRoute(location:URL,flag:unknown,dev:boolean):{reference:string|null}|null{
 if(flag!=='true'||dev||location.protocol!=='https:'||!['localhost','127.0.0.1','[::1]'].includes(location.hostname)||location.username||location.password||!(location.pathname.endsWith('/app/')||location.pathname.endsWith('/app/index.html')))return null;
 if(location.hash==='#buyer')return {reference:null};
 const match=/^#buyer\/([A-Za-z0-9_-]{32})$/.exec(location.hash);
 return match?.[1]?{reference:match[1]}:null;
}
export function BuyerWorkspace({reference}:{reference:string|null}){
 const [api]=useState(()=>createNativeIamCandidate(new URL(window.location.href)));
 const [actor,setActor]=useState<string|null>(null),[anonymous,setAnonymous]=useState(false),[profileMissing,setProfileMissing]=useState(false),[busy,setBusy]=useState(false),[message,setMessage]=useState('Проверьте сессию.'),[hold,setHold]=useState(false);
 const [orders,setOrders]=useState<IamPage<BuyerOrder>|null>(null),[detail,setDetail]=useState<BuyerDetail|null>(null),[proof,setProof]=useState<BuyerProof|null>(null),[card,setCard]=useState<Card|null>(null),[returns,setReturns]=useState<ReturnSummary[]|null>(null),[returnPage,setReturnPage]=useState(0),[returnProof,setReturnProof]=useState<BuyerProof|null>(null);
 const [quote,setQuote]=useState<{previous:Card;current:Card;quantity:number}|null>(null),[quantityDraft,setQuantityDraft]=useState(1);
 const epoch=useRef(0),pending=useRef(false),fence=useRef(false),closed=useRef(false);
 function clearPrivate(){setOrders(null);setDetail(null);setProof(null);setReturnProof(null);setReturns(null);setQuote(null);setQuantityDraft(1);}
 function invalidate(){epoch.current++;setActor(null);setAnonymous(false);setProfileMissing(false);clearPrivate();}
 useEffect(()=>{
   closed.current=false;
   const close=()=>{closed.current=true;invalidate();setCard(null);setMessage('Контекст закрыт. Перезагрузите страницу.');};
   const hide=()=>{setProof(null);setReturnProof(null);};
   const visibility=()=>{if(document.visibilityState==='hidden'){invalidate();setMessage('Повторно проверьте сессию.');}};
   window.addEventListener('hashchange',close);window.addEventListener('pagehide',close);window.addEventListener('blur',hide);document.addEventListener('visibilitychange',visibility);
   return()=>{closed.current=true;epoch.current++;window.removeEventListener('hashchange',close);window.removeEventListener('pagehide',close);window.removeEventListener('blur',hide);document.removeEventListener('visibilitychange',visibility);};
 },[]);
 useEffect(()=>{
   if(!reference)return;
   const controller=new AbortController();
   void(async()=>{try{const r=await fetch(publicOfferPath(new URL(window.location.href),reference),{credentials:'omit',cache:'no-store',redirect:'error',mode:'same-origin',signal:controller.signal});const c=r.ok?cardValue(await r.json(),reference):null;if(!controller.signal.aborted&&!closed.current)setCard(c);}catch{if(!controller.signal.aborted)setCard(null);}})();
   return()=>controller.abort();
 },[reference]);
 useEffect(()=>{if(!proof)return;const timer=window.setTimeout(()=>setProof(null),Math.max(0,Date.parse(proof.expiresAt)-Date.now()));return()=>window.clearTimeout(timer);},[proof]);
 useEffect(()=>{if(!returnProof)return;const timer=window.setTimeout(()=>setReturnProof(null),Math.max(0,Date.parse(returnProof.expiresAt)-Date.now()));return()=>window.clearTimeout(timer);},[returnProof]);
 async function run(work:(valid:()=>boolean)=>Promise<void>,mutation=false){
   if(pending.current||closed.current||mutation&&fence.current)return;
   pending.current=true;setBusy(true);setProof(null);setReturnProof(null);const k=++epoch.current;const valid=()=>k===epoch.current&&!closed.current;
   try{await work(valid);}catch(e){if(mutation){fence.current=true;setHold(true);}if(valid()){invalidate();setMessage(e instanceof IamFailure&&e.kind==='unauthenticated'?'Необходимо заново войти.':mutation?'Команда не подтверждена. Повтор заблокирован до сверки.':'Сервер не подтвердил чтение. Проверьте сессию.');}}
   finally{pending.current=false;setBusy(false);}
 }
 async function readActor(){return api.myUserId();}
 async function establish(valid:()=>boolean){
   try{const a=await readActor();if(valid()){setActor(a);setAnonymous(false);setProfileMissing(false);setMessage('Сессия подтверждена.');}}
   catch(e){if(e instanceof IamFailure&&e.kind==='not-found'){if(valid()){setAnonymous(false);setProfileMissing(true);setMessage('Для покупателя необходимо создать собственный профиль.');}}else throw e;}
 }
 async function check(){
   await run(async valid=>{
     clearPrivate();setActor(null);setAnonymous(false);setProfileMissing(false);
     try{await establish(valid);}
     catch(e){if(e instanceof IamFailure&&e.kind==='unauthenticated'){if(valid()){setAnonymous(true);setMessage('Войдите в подтверждённую учётную запись.');}}else throw e;}
   });
 }
 async function owned<T>(work:()=>Promise<T>,valid:()=>boolean):Promise<T>{
   if(!actor||await readActor()!==actor||!valid())throw new Error('actor changed');
   const result=await work();if(await readActor()!==actor||!valid())throw new Error('actor changed');return result;
 }
 async function list(page=0){await run(async valid=>{setDetail(null);setReturns(null);setOrders(null);const rows=await owned(()=>api.buyerOrders(page),valid);if(valid()){setOrders(rows);setMessage('История получена от сервера.');}});}
 async function open(order:BuyerOrder){
   await run(async valid=>{setDetail(null);
     const d=await owned(async()=>{const ref=await api.buyerReference(order.tenantId,order.orderId);return api.buyerDetail(ref.publicRef,order);},valid);
     if(valid()){setDetail(d);setMessage('Заказ подтверждён сервером.');}
   });
 }
 async function checkout(quantity:number,accepted:boolean,reconfirm=false){
   const shown=quote?.current??card;
   if(!shown||!shown.checkoutAllowed||shown.itemKind!=='PRODUCT'||!accepted||!Number.isSafeInteger(quantity)||quantity<1||quantity>1000||reconfirm!==!!quote||quote&&quantity!==quote.quantity)return;
   await run(async valid=>{
     async function readCurrent():Promise<Card|null>{
       return owned(async()=>{
         const r=await fetch(publicOfferPath(new URL(window.location.href),shown!.publicRef),{credentials:'omit',cache:'no-store',redirect:'error',mode:'same-origin',headers:{Accept:'application/json'}});
         if(r.status===404||r.status===410)return null;
         if(!r.ok)throw new Error('offer read failed');
         return cardValue(await r.json(),shown!.publicRef);
       },valid);
     }
     function present(current:Card|null,requireChange=false):boolean{
       if(!valid())return false;
       const decision=buyerQuoteDecision(shown!,current);
       if(decision==='unavailable'||requireChange&&decision==='same'){
         setCard(null);setQuote(null);setMessage('Предложение недоступно. Оформление заблокировано; откройте актуальную карточку.');return false;
       }
       if(decision==='changed'&&current){
         setCard(current);setQuote({previous:shown!,current,quantity});setQuantityDraft(quantity);
         setMessage('Цена или версия предложения изменилась. Заказ не создан.');return false;
       }
       return true;
     }
     // Reads cannot create an order. A failed preflight must not leave a usable old quote.
     let fresh:Card|null;
     try{fresh=await readCurrent();}catch{if(valid()){invalidate();setCard(null);setMessage('Не удалось подтвердить актуальность предложения.');}return;}
     if(!present(fresh))return;
     let saved:BuyerOrder;
     try{saved=await owned(()=>api.checkoutBuyer(shown.publicRef,quantity,shown.offerRowVersion,shown.unitPrice,crypto.randomUUID()),valid);}
     catch(error){
       if(!buyerPriceConflict(error))throw error;
       // Definitive server rejection only: read a new quote, never replay the POST.
       try{present(await readCurrent(),true);}catch{if(valid()){invalidate();setCard(null);setMessage('Заказ отклонён. Актуальная цена не подтверждена.');}}
       return;
     }
     const d=await owned(async()=>{const ref=await api.buyerReference(saved.tenantId,saved.orderId);return api.buyerDetail(ref.publicRef,saved);},valid);
     if(d.status!=='PLACED'||d.lines.length!==1||d.lines[0]?.quantity!==quantity||d.lines[0]?.unitPrice!==shown.unitPrice||d.lines[0]?.currency!==shown.currency)throw new Error('unconfirmed checkout');
     if(valid()){setQuote(null);setQuantityDraft(1);setDetail(d);setOrders(null);setMessage('Заказ создан и подтверждён чтением.');}
   },true);
 }
 async function issue(){
   const d=detail;if(!d||d.status!=='READY_FOR_PICKUP')return;
   await run(async valid=>{
     const result=await owned(async()=>{const fresh=await api.buyerDetail(d.publicRef,d);if(fresh.rowVersion!==d.rowVersion)throw new Error('version changed');return api.issueBuyerProof(d.publicRef,crypto.randomUUID());},valid);
     if(valid()&&document.visibilityState==='visible'&&document.hasFocus()&&Date.parse(result.expiresAt)>Date.now()){setProof(result);setMessage('Код получен. Передайте лично сотруднику выдачи.');}
   },true);
 }
 async function requestReturn(line:string,quantity:number,reason:string){
   const d=detail;if(!d||d.status!=='COMPLETED')return;
   await run(async valid=>{
     await owned(async()=>{const fresh=await api.buyerDetail(d.publicRef,d);if(fresh.rowVersion!==d.rowVersion)throw new Error('version changed');const id=await api.requestBuyerReturn(fresh,line,quantity,reason,crypto.randomUUID());if(!await api.buyerReturnMatches(fresh,id,line,quantity,reason))throw new Error('unconfirmed return');},valid);
     if(valid()){setReturns(null);setMessage('Запрос возврата зарегистрирован. Ожидается рассмотрение продавцом.');}
   },true);
 }
 async function issueReception(row:ReturnSummary){
   if(row.state!=='APPROVED'||row.policyVersion!=='UAT_1')return;
   await run(async valid=>{
     const result=await owned(async()=>{const rows=await api.buyerReturns(returnPage);const fresh=rows.find(r=>r.returnId===row.returnId&&r.tenantId===row.tenantId&&r.orderId===row.orderId&&r.warehouseId===row.warehouseId&&r.rowVersion===row.rowVersion&&r.state==='APPROVED'&&r.policyVersion==='UAT_1');if(!fresh)throw new Error('return changed');return api.issueReturnProof(fresh,crypto.randomUUID());},valid);
     if(valid()&&document.visibilityState==='visible'&&document.hasFocus()&&Date.parse(result.expiresAt)>Date.now()){setReturnProof(result);setMessage('Код приёма возврата получен.');}
   },true);
 }
 async function loadReturns(page:number){await run(async valid=>{setReturns(null);const rows=await owned(()=>api.buyerReturns(page),valid);if(valid()){setReturns(rows);setReturnPage(page);setMessage('Возвраты получены от сервера.');}});}
 return <main className="iam-qualification" aria-label="Рабочее место покупателя">
 <header><h1>Мои заказы</h1><p>Локальная HTTPS квалификация. Оплата и коммерческая политика возвратов не подключены.</p></header>
 <p role="status">{message}</p>{hold&&<p role="alert">Повтор команд заблокирован в текущей вкладке. Требуется сверка серверного результата; не перезагружайте страницу для обхода блокировки.</p>}
 <button disabled={busy||closed.current} onClick={()=>void check()}>Проверить сессию покупателя</button>
 {anonymous&&<form aria-label="Вход покупателя" onSubmit={e=>{e.preventDefault();const f=e.currentTarget,d=new FormData(f),email=String(d.get('email')??''),password=String(d.get('password')??'');f.reset();void run(async valid=>{try{await readActor();throw new Error('session already active');}catch(err){if(!(err instanceof IamFailure&&err.kind==='unauthenticated'))throw err;}await api.login(email,password);await establish(valid);});}}><label>Email<input type="email" name="email" required autoComplete="username" maxLength={320}/></label><label>Пароль<input type="password" name="password" required autoComplete="current-password" maxLength={256}/></label><button disabled={busy} type="submit">Войти покупателем</button></form>}
 {profileMissing&&<form aria-label="Создание профиля покупателя" onSubmit={e=>{e.preventDefault();const name=String(new FormData(e.currentTarget).get('name')??'');void run(async valid=>{try{await readActor();throw new Error('profile exists');}catch(err){if(!(err instanceof IamFailure&&err.kind==='not-found'))throw err;}const a=await api.initializeBuyerProfile(name);if(await readActor()!==a)throw new Error('profile readback');if(valid()){setActor(a);setProfileMissing(false);setMessage('Профиль подтверждён сервером.');}},true);}}><label>Имя покупателя<input name="name" maxLength={200} required/></label><button disabled={busy||hold} type="submit">Создать профиль покупателя</button></form>}
 {actor&&<><button disabled={busy} onClick={()=>void run(async valid=>{setActor(null);setAnonymous(false);clearPrivate();await api.logout();if(valid()){setMessage('Выход выполнен. Проверьте сессию.');setAnonymous(true);}})}>Выйти покупателем</button>
 {card&&<section aria-label="Предложение для заказа" className="rm-panel"><h2>{card.title}</h2><p>{card.unitPrice} {card.currency} · версия {card.offerRowVersion}</p>{card.checkoutAllowed&&card.itemKind==='PRODUCT'&&(quote?<section aria-label="Согласование цены покупателем" key={quote.current.offerRowVersion+':'+quote.current.unitPrice+':'+quote.current.title}><h3>Обновлённые условия заказа</h3><p>{quote.previous.title===quote.current.title?quote.current.title:quote.previous.title+' → '+quote.current.title}</p><p>Количество: {quote.quantity}</p><p>Было: {quote.previous.unitPrice} KZT · v{quote.previous.offerRowVersion}</p><p>Стало: {quote.current.unitPrice} KZT · v{quote.current.offerRowVersion}</p><p>Итого ранее: {buyerQuoteTotal(quote.previous.unitPrice,quote.quantity)} KZT</p><p>Итого сейчас: {buyerQuoteTotal(quote.current.unitPrice,quote.quantity)} KZT</p><form aria-label="Подтверждение цены покупателем" onSubmit={e=>{e.preventDefault();const form=e.currentTarget,accepted=new FormData(form).get('ack')==='on';form.reset();void checkout(quote.quantity,accepted,true);}}><label><input name="ack" type="checkbox" required/>Согласен с новой ценой и версией предложения</label><button disabled={busy||hold} type="submit">Подтвердить новую цену и оформить QR заказ</button></form><button disabled={busy} onClick={()=>{setQuote(null);setQuantityDraft(1);setMessage('Новые условия не приняты. Заказ не создан.');}}>Отказаться от новых условий</button></section>:<form key={card.offerRowVersion+':'+card.unitPrice+':'+card.title} aria-label="QR Checkout" onSubmit={e=>{e.preventDefault();const form=e.currentTarget,d=new FormData(form);form.reset();void checkout(Number(d.get('qty')),d.get('ack')==='on');}}><label>Количество<input name="qty" type="number" min={1} max={1000} step={1} defaultValue={quantityDraft} required/></label><label><input name="ack" type="checkbox" required/>Подтверждаю показанную цену и версию предложения</label><button disabled={busy||hold} type="submit">Оформить QR заказ</button></form>)}</section>}
 <button disabled={busy} onClick={()=>void list()}>Загрузить мои заказы</button>
 {orders&&<section aria-label="История заказов">{orders.items.map(o=><div key={o.orderId}><p>{o.orderId} · {o.status}</p><button disabled={busy} onClick={()=>void open(o)}>Открыть мой заказ {o.orderId}</button></div>)}<button disabled={busy||orders.page===0} onClick={()=>void list(orders.page-1)}>Предыдущие заказы</button><button disabled={busy||orders.page+1>=orders.totalPages} onClick={()=>void list(orders.page+1)}>Следующие заказы</button></section>}
 {detail&&<section aria-label="Мой заказ" className="rm-panel"><h2>{detail.orderId}</h2><p>{detail.status} · {detail.totalAmount} {detail.currency}</p>{detail.lines.map(l=><p key={l.orderLineId}>{l.title} · {l.quantity} × {l.unitPrice} {l.currency}</p>)}
 {detail.status==='READY_FOR_PICKUP'&&<button disabled={busy||hold||!!proof} onClick={()=>void issue()}>Получить код выдачи</button>}
 {proof&&<section aria-label="Одноразовый код выдачи"><p>Действует до {proof.expiresAt}. Не публикуйте код.</p><label>Код выдачи<input readOnly value={proof.rawProof} autoComplete="off"/></label><button onClick={()=>setProof(null)}>Скрыть код</button></section>}
 {detail.status==='COMPLETED'&&<form aria-label="Запрос возврата UAT" onSubmit={e=>{e.preventDefault();const d=new FormData(e.currentTarget);void requestReturn(String(d.get('line')??''),Number(d.get('qty')),String(d.get('reason')??'').trim());}}><p>Тестовая политика UAT_1, не коммерческие условия. Запрос не изменяет остаток и не возвращает деньги.</p><label>Строка заказа<select name="line">{detail.lines.map(l=><option value={l.orderLineId} key={l.orderLineId}>{l.title} · {l.quantity}</option>)}</select></label><label>Количество возврата<input name="qty" type="number" min={1} step={1} required defaultValue={1}/></label><label>Код причины<input name="reason" required maxLength={40}/></label><button disabled={busy||hold} type="submit">Запросить возврат</button></form>}</section>}
 <button disabled={busy} onClick={()=>void loadReturns(0)}>Загрузить мои возвраты</button>
 {returns&&<section aria-label="Мои возвраты">{returns.map(r=><div key={r.returnId}><p>{r.returnId} · {r.state} · {r.reasonCode}</p>{r.state==='APPROVED'&&r.policyVersion==='UAT_1'&&<button disabled={busy||hold||!!returnProof} onClick={()=>void issueReception(r)}>Получить код приёма возврата {r.returnId}</button>}</div>)}{returnProof&&<section aria-label="Одноразовый код приёма возврата"><p>Действует до {returnProof.expiresAt}. Передайте лично сотруднику склада.</p><label>Код приёма<input readOnly value={returnProof.rawProof} autoComplete="off"/></label><button onClick={()=>setReturnProof(null)}>Скрыть код приёма</button></section>}<button disabled={busy||returnPage===0} onClick={()=>void loadReturns(returnPage-1)}>Предыдущие возвраты</button><button disabled={busy||returns.length!==20} onClick={()=>void loadReturns(returnPage+1)}>Следующие возвраты</button></section>}</>}
 </main>;
}
