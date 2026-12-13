import test from 'node:test';
import assert from 'node:assert/strict';
import {createSessionCoordinator,qualificationEnabled} from '../src/session/coordinator.ts';
import {IamFailure} from '../src/api/nativeIam.ts';
const a={tenantId:'a',organizationId:'oa',displayName:'A',membershipRole:'OWNER',rbacEnforced:true};
const b={...a,tenantId:'b',organizationId:'ob',displayName:'B'};
const api=(over={})=>({login:async()=>{},logout:async()=>{},tenants:async()=>[a,b],selectTenant:async id=>id==='a'?a:b,...over});
function deferred(){let resolve;const promise=new Promise(r=>{resolve=r});return {promise,resolve};}
test('qualification route requires explicit build flag, HTTPS, loopback and exact hash',()=>{
  const url=new URL('https://localhost:8443/app/#iam-qualification');
  assert.equal(qualificationEnabled(url,'true',false),true);
  for(const u of ['http://localhost/app/#iam-qualification','https://example.test/app/#iam-qualification','https://localhost/app/#WP-01','https://localhost/other/#iam-qualification'])assert.equal(qualificationEnabled(new URL(u),'true',false),false);
  assert.equal(qualificationEnabled(url,undefined,false),false);assert.equal(qualificationEnabled(url,'true',true),false);
});
test('login is not sufficient; server list is read and context starts unselected',async()=>{
  const calls=[];const c=createSessionCoordinator(api({login:async()=>{calls.push('login')},tenants:async()=>{calls.push('read');return [a,b]}}));
  await c.login('demo@example.test','fixture');assert.deepEqual(calls,['login','read']);assert.equal(c.getSnapshot().phase,'ready');assert.equal(c.getSnapshot().selected,null);
  await c.select('a');assert.equal(c.getSnapshot().selected.tenantId,'a');await c.select('b');assert.equal(c.getSnapshot().selected.tenantId,'b');
  await c.logout();assert.equal(c.getSnapshot().phase,'anonymous');assert.deepEqual(c.getSnapshot().tenants,[]);
});
test('foreign tenant never selected; revocation before and after selection fails closed',async()=>{
  let list=[a,b],calls=0;const c=createSessionCoordinator(api({tenants:async()=>list,selectTenant:async()=>{calls++;list=[];return a}}));
  await c.refresh();await c.select('foreign');assert.equal(calls,0);await c.select('a');assert.equal(calls,1);assert.equal(c.getSnapshot().failure,'denied');assert.equal(c.getSnapshot().selected,null);
  list=[a];await c.refresh();list=[];await c.select('a');assert.equal(calls,1);assert.deepEqual(c.getSnapshot().tenants,[]);
});
test('late read after logout cannot restore tenant data even when abort ignored',async()=>{
  const d=deferred();let signal;const c=createSessionCoordinator(api({tenants:async s=>{signal=s;return d.promise}}));
  const read=c.refresh();await c.logout();assert.equal(signal.aborted,true);d.resolve([a]);await read;assert.equal(c.getSnapshot().phase,'anonymous');assert.deepEqual(c.getSnapshot().tenants,[]);
});
test('latest refresh wins against out-of-order response',async()=>{
  const d=deferred();let n=0;const c=createSessionCoordinator(api({tenants:async()=>++n===1?d.promise:[b]}));const one=c.refresh();await c.refresh();d.resolve([a]);await one;assert.deepEqual(c.getSnapshot().tenants,[b]);
});
test('invalidation during login suppresses data publication and keeps mutation barrier',async()=>{
  const d=deferred();let calls=0,reads=0;const c=createSessionCoordinator(api({login:async()=>d.promise,logout:async()=>{calls++},tenants:async()=>{reads++;return [a]}}));
  const first=c.login('demo@example.test','fixture');c.invalidate();await c.logout();assert.equal(calls,0);assert.equal(c.getSnapshot().busy,true);d.resolve();await first;assert.equal(reads,0);assert.equal(c.getSnapshot().phase,'idle');assert.equal(c.getSnapshot().busy,false);await c.logout();assert.equal(calls,1);
});
test('unknown logout outcome clears data immediately and never retries automatically',async()=>{
  const d=deferred();let calls=0;const c=createSessionCoordinator(api({logout:async()=>{calls++;await d.promise;throw new IamFailure('unknown-outcome')}}));await c.refresh();await c.select('a');const out=c.logout();assert.equal(c.getSnapshot().selected,null);assert.deepEqual(c.getSnapshot().tenants,[]);d.resolve();await out;assert.equal(calls,1);assert.equal(c.getSnapshot().failure,'unknown-outcome');assert.equal(c.getSnapshot().busy,false);
});
test('401 and failed read after login do not grant a context; snapshots are immutable',async()=>{
  const c=createSessionCoordinator(api({tenants:async()=>{throw new IamFailure('unauthenticated',401)}}));await c.login('demo@example.test','fixture');assert.equal(c.getSnapshot().phase,'anonymous');assert.equal(c.getSnapshot().selected,null);
  const good=createSessionCoordinator(api());await good.refresh();assert.throws(()=>{good.getSnapshot().tenants[0].displayName='changed'});assert.equal(good.getSnapshot().tenants[0].displayName,'A');
});

const details={legalName:'Example LLP',displayName:'Example',countryCode:'KZ',additional:false};
test('first enterprise uses fresh stable UUID and confirms membership without selecting',async()=>{
  let list=[],calls=0,request;
  const c=createSessionCoordinator(api({tenants:async()=>list,createTenant:async draft=>{
    calls++;request=draft;list=[{...a,tenantId:draft.tenantId,displayName:draft.displayName}];
    return {tenantId:draft.tenantId,organizationId:a.organizationId,ownerUserId:'owner'};
  }}));
  await c.refresh();await c.createEnterprise(details);
  assert.match(request.tenantId,/^[0-9a-f-]{36}$/i);assert.equal(request.additional,false);
  assert.equal(calls,1);assert.equal(c.getSnapshot().creationPending,false);
  assert.equal(c.getSnapshot().selected,null);assert.equal(c.getSnapshot().tenants[0].tenantId,request.tenantId);
});
test('unknown creation never retries or creates new UUID while absent, then reconciles by OWNER',async()=>{
  let list=[],calls=0,request;
  const c=createSessionCoordinator(api({tenants:async()=>list,createTenant:async draft=>{calls++;request=draft;throw new IamFailure('unknown-outcome')}}));
  await c.refresh();await c.createEnterprise(details);
  assert.equal(c.getSnapshot().creationPending,true);assert.equal(c.getSnapshot().failure,'unknown-outcome');
  await c.refresh();await c.createEnterprise(details);assert.equal(calls,1);
  list=[{...a,tenantId:request.tenantId,displayName:'Example',membershipRole:'MEMBER'}];
  await c.refresh();assert.equal(c.getSnapshot().creationPending,true);
  list=[{...list[0],membershipRole:'OWNER'}];await c.refresh();
  assert.equal(c.getSnapshot().creationPending,false);assert.equal(c.getSnapshot().selected,null);assert.equal(calls,1);
});
test('additional creation requires fresh nonempty list; post-read failure retains fence',async()=>{
  let list=[a],reads=0,calls=0;
  const c=createSessionCoordinator(api({tenants:async()=>{if(++reads===3)throw new IamFailure('unavailable');return list},createTenant:async draft=>{calls++;assert.equal(draft.additional,true);return {tenantId:draft.tenantId,organizationId:'org',ownerUserId:'owner'}}}));
  await c.refresh();await c.createEnterprise({...details,additional:true});assert.equal(calls,1);
  assert.equal(c.getSnapshot().creationPending,true);await c.refresh();assert.equal(c.getSnapshot().creationPending,true);
  await c.logout();assert.equal(c.getSnapshot().creationPending,false);
});
test('changed membership prevents submitting wrong first/additional command',async()=>{
  let list=[],calls=0;
  const c=createSessionCoordinator(api({tenants:async()=>list,createTenant:async()=>{calls++;throw Error('unexpected')}}));
  await c.refresh();list=[a];await c.createEnterprise(details);assert.equal(calls,0);assert.equal(c.getSnapshot().failure,'conflict');
});
test('invalidation during create cannot publish old enterprise or restore pending state',async()=>{
  const d=deferred();let calls=0,request;
  const c=createSessionCoordinator(api({tenants:async()=>[],createTenant:async draft=>{calls++;request=draft;return d.promise}}));
  await c.refresh();const work=c.createEnterprise(details);await Promise.resolve();await Promise.resolve();
  assert.equal(calls,1);c.invalidate();d.resolve({tenantId:request.tenantId,organizationId:'org',ownerUserId:'owner'});await work;
  assert.equal(c.getSnapshot().phase,'idle');assert.equal(c.getSnapshot().creationPending,false);assert.equal(c.getSnapshot().busy,false);
});

const anon=()=>{throw new IamFailure('unauthenticated',401)};
test('identity lifecycle requires explicit anonymous check and does not grant a session',async()=>{
  let calls=0;const c=createSessionCoordinator(api({tenants:async()=>anon(),register:async()=>{calls++},verifyRegistration:async()=>{calls++},requestPasswordReset:async()=>{calls++},confirmPasswordReset:async()=>{calls++}}));
  await c.identity('register','demo@example.test');assert.equal(calls,0);
  await c.refresh();await c.identity('register','demo@example.test');assert.equal(c.getSnapshot().identityResult,'request-accepted');
  const proof={challengeId:'fixture',proof:'fixture',password:'fixture'};
  await c.identity('verifyRegistration',proof);assert.equal(c.getSnapshot().identityResult,'registration-confirmed');
  await c.identity('requestPasswordReset','demo@example.test');await c.identity('confirmPasswordReset',proof);
  assert.equal(c.getSnapshot().identityResult,'reset-confirmed');assert.equal(c.getSnapshot().phase,'anonymous');assert.equal(c.getSnapshot().selected,null);assert.equal(calls,4);
});
test('identity preflight detects new authenticated session and does not send POST',async()=>{
  let authenticated=false,calls=0;
  const c=createSessionCoordinator(api({tenants:async()=>authenticated?[a]:anon(),register:async()=>{calls++}}));
  await c.refresh();authenticated=true;await c.identity('register','demo@example.test');
  assert.equal(calls,0);assert.equal(c.getSnapshot().phase,'ready');assert.equal(c.getSnapshot().failure,'conflict');
});
test('identity unknown outcome and invalidation never publish success or retry',async()=>{
  let calls=0;const c=createSessionCoordinator(api({tenants:async()=>anon(),register:async()=>{calls++;throw new IamFailure('unknown-outcome')}}));
  await c.refresh();await c.identity('register','demo@example.test');assert.equal(calls,1);assert.equal(c.getSnapshot().identityResult,null);assert.equal(c.getSnapshot().failure,'unknown-outcome');
  const d=deferred();const other=createSessionCoordinator(api({tenants:async()=>anon(),register:async()=>d.promise}));
  await other.refresh();const run=other.identity('register','demo@example.test');await Promise.resolve();other.invalidate();d.resolve();await run;
  assert.equal(other.getSnapshot().phase,'idle');assert.equal(other.getSnapshot().identityResult,null);
});

const inv={invitationId:'i',tenantId:'b',userId:'user',generation:1,status:'PENDING',rowVersion:0,createdAt:'2026-12-12T00:00:00Z',decidedAt:null,expiresAt:'2026-12-13T00:00:00Z'};
test('versioned inbox rejects changed generation before POST',async()=>{
  let list=[inv],calls=0;const c=createSessionCoordinator(api({invitations:async()=>list,acceptInvitation:async()=>{calls++}}));
  await c.refresh();await c.loadInvitations();list=[{...inv,generation:2}];await c.acceptInvitation('i');
  assert.equal(calls,0);assert.equal(c.getSnapshot().failure,'conflict');assert.equal(c.getSnapshot().admin.inbox,null);
});
test('accept requires membership read and never selects implicitly',async()=>{
  let list=[a],calls=0;const c=createSessionCoordinator(api({tenants:async()=>list,invitations:async()=>[inv],acceptInvitation:async()=>{calls++;list=[a,b]}}));
  await c.refresh();await c.loadInvitations();await c.acceptInvitation('i');assert.equal(calls,1);
  assert.equal(c.getSnapshot().admin.result,'invitation-accepted');assert.equal(c.getSnapshot().selected,null);assert.equal(c.getSnapshot().tenants.length,2);
});
test('member read and invite require selected context; invalidation suppresses stale page',async()=>{
  const d=deferred();let calls=0;const c=createSessionCoordinator(api({members:async()=>{calls++;return d.promise}}));
  await c.refresh();await c.loadMembers();assert.equal(calls,0);await c.select('a');
  const work=c.loadMembers();await Promise.resolve();await Promise.resolve();assert.equal(calls,1);
  c.invalidate();d.resolve({items:[],page:0,size:20,totalElements:0,totalPages:0});await work;
  assert.equal(c.getSnapshot().admin.members,null);assert.equal(c.getSnapshot().selected,null);
});

const rbRole={id:'role',code:'CRM_OPERATOR',displayName:'CRM',active:true};
const rbMy={tenantId:'a',membershipRole:'OWNER',rbacEnforced:true,functionalRoles:[],permissions:['TENANT_RBAC_MANAGE']};
const rbMembers={items:[],page:0,size:20,totalElements:0,totalPages:0};
test('RBAC non-admin sees own projection only; no management call',async()=>{
  let reads=0;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:[]}),roles:async()=>{reads++;return []}}));
  await c.refresh();await c.select('a');await c.loadRbac();assert.equal(reads,0);assert.equal(c.getSnapshot().rbac.my.permissions.length,0);
});
test('RBAC grant is verified by fresh read and cleared on tenant switch',async()=>{
  let grants=[],calls=0;const c=createSessionCoordinator(api({myAccess:async()=>rbMy,roles:async()=>[rbRole],roleAssignments:async()=>[],members:async()=>rbMembers,rolePermissions:async()=>grants,roleCommand:async()=>{calls++;grants=['CRM_READ']}}));
  await c.refresh();await c.select('a');await c.loadRbac('role');await c.changeRole({kind:'permission',roleId:'role',permission:'CRM_READ',grant:true});
  assert.equal(calls,1);assert.equal(c.getSnapshot().rbac.result,true);assert.deepEqual(c.getSnapshot().rbac.grants,['CRM_READ']);
  await c.select('b');assert.equal(c.getSnapshot().rbac,null);
});
test('RBAC mutation without observed effect reports unknown outcome and no snapshot',async()=>{
  const c=createSessionCoordinator(api({myAccess:async()=>rbMy,roles:async()=>[rbRole],roleAssignments:async()=>[],members:async()=>rbMembers,rolePermissions:async()=>[],roleCommand:async()=>{}}));
  await c.refresh();await c.select('a');await c.loadRbac('role');await c.changeRole({kind:'permission',roleId:'role',permission:'CRM_READ',grant:true});
  assert.equal(c.getSnapshot().failure,'unknown-outcome');assert.equal(c.getSnapshot().rbac,null);
});

test('share code memory-only projection clears on invalidation',async()=>{
  const c=createSessionCoordinator(api({issueShareCode:async()=>({token:'fixture',expiresAt:new Date(Date.now()+600000).toISOString()})}));
  await c.refresh();await c.issueShareCode('b');assert.equal(c.getSnapshot().share.token,'fixture');
  c.invalidate();assert.equal(c.getSnapshot().share,null);
});
test('warehouse selector requires both independent server permissions',async()=>{
  let calls=0;const c=createSessionCoordinator(api({myAccess:async()=>rbMy,warehouses:async()=>{calls++;return rbMembers}}));
  await c.refresh();await c.select('a');await c.loadWarehouse();assert.equal(calls,0);assert.equal(c.getSnapshot().failure,'denied');
});
test('warehouse assignment verifies exact scope then clears on tenant change',async()=>{
  const page=items=>({items,page:0,size:20,totalElements:items.length,totalPages:items.length?1:0});
  let rows=[],calls=0;
  const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['TENANT_RBAC_MANAGE','ORGANIZATION_LOCATION_READ']}),warehouses:async()=>page([{id:'w',name:'W',status:'ACTIVE',rowVersion:0}]),members:async()=>page([{userId:'u',membershipRole:'MEMBER',status:'ACTIVE',rowVersion:0,joinedAt:'fixture'}]),warehouseStaff:async()=>page(rows),memberScopes:async()=>page(rows),changeWarehouseScope:async()=>{calls++;rows=[{warehouseId:'w',userId:'u',state:'ACTIVE',warehouseStatus:'ACTIVE',rowVersion:0}]}}));
  await c.refresh();await c.select('a');await c.loadWarehouse(0,0,'w','u');await c.changeWarehouse(true);
  assert.equal(calls,1);assert.equal(c.getSnapshot().warehouse.confirmed,true);
  await c.select('b');assert.equal(c.getSnapshot().warehouse,null);
});

const businessPage=(items=[])=>({items,page:0,size:20,totalElements:items.length,totalPages:items.length?1:0});
const businessCompany={tenantId:'a',id:'c',type:'COMPANY',name:'Company',regionZoneId:null,katoCode:null,status:'ACTIVE',rowVersion:0,primaryCategoryId:null};
test('CRM fresh access required and business projection cleared by tenant switch',async()=>{
  let reads=0;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['CRM_READ']}),customers:async()=>{reads++;return businessPage()}}));
  await c.refresh();await c.select('a');await c.loadCrm();assert.equal(reads,1);assert.equal(c.getSnapshot().business.kind,'crm');
  await c.select('b');assert.equal(c.getSnapshot().business,null);
});
test('CRM unknown create is fenced after refresh and never automatically retried',async()=>{
  let writes=0;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['CRM_READ','CRM_WRITE']}),customers:async()=>businessPage(),saveCompany:async()=>{writes++;throw new IamFailure('unknown-outcome')}}));
  await c.refresh();await c.select('a');await c.loadCrm();await c.saveCompany('Company');assert.equal(c.getSnapshot().failure,'unknown-outcome');
  await c.refresh();await c.select('a');await c.loadCrm();assert.equal(c.getSnapshot().businessWriteHold,true);await c.saveCompany('Company');assert.equal(writes,1);
});
test('business result is discarded when epoch invalidated during read',async()=>{
  const d=deferred();let started=false;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['CRM_READ']}),customers:async()=>{started=true;return d.promise}}));
  await c.refresh();await c.select('a');const pending=c.loadCrm();while(!started)await new Promise(r=>setImmediate(r));
  c.invalidate();d.resolve(businessPage());await pending;assert.equal(c.getSnapshot().business,null);
});
test('task list keeps read-only access and never requests arbitrary employee IDs',async()=>{
  let identity=0;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['TASK_READ']}),tasks:async()=>[],myUserId:async()=>{identity++;return 'u'}}));
  await c.refresh();await c.select('a');await c.loadTasks();assert.equal(c.getSnapshot().business.kind,'tasks');assert.equal(identity,0);assert.equal(c.getSnapshot().business.userId,null);
});

test('person PII must be freshly admitted before detail reads',async()=>{
 let detail=0;
 const person={id:'p',type:'PERSON',status:'ACTIVE',companyLabel:null,rowVersion:0};
 const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['CRM_READ']}),customers:async()=>businessPage([person]),customer:async()=>{detail++;return {...businessCompany,type:'PERSON'}}}));
 await c.refresh();await c.select('a');await c.loadCrm();await c.loadCrm(0,{},'p');
 assert.equal(detail,0);assert.equal(c.getSnapshot().business,null);assert.equal(c.getSnapshot().failure,'denied');
});

test('catalog is gated by fresh permission and cleared on context change',async()=>{
 let reads=0;const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['CATALOG_READ']}),catalog:async()=>{reads++;return businessPage()}}));
 await c.refresh();await c.select('a');await c.loadCatalog();assert.equal(reads,1);assert.equal(c.getSnapshot().business.kind,'catalog');await c.select('b');assert.equal(c.getSnapshot().business,null);
});

test('receipt selector intersects active own scope with active warehouse and published product',async()=>{
 const product={id:'sku',tenantId:'a',sku:'SKU',kind:'PRODUCT',state:'PUBLISHED',sourceLocale:'ru',modelCode:null,rowVersion:2};
 const c=createSessionCoordinator(api({myAccess:async()=>({...rbMy,permissions:['INVENTORY_STOCK_READ','INVENTORY_RECEIVE','CATALOG_READ','ORGANIZATION_LOCATION_READ','TENANT_RBAC_MANAGE']}),stock:async()=>businessPage(),myUserId:async()=>'owner',warehouses:async()=>businessPage([{id:'w',name:'Warehouse',status:'ACTIVE',rowVersion:0},{id:'other',name:'Other',status:'ACTIVE',rowVersion:0}]),catalog:async(t,p,f)=>{assert.deepEqual(f,{kind:'PRODUCT',state:'PUBLISHED'});return businessPage([product])},memberScopes:async()=>businessPage([{warehouseId:'w',userId:'owner',state:'ACTIVE',warehouseStatus:'ACTIVE',rowVersion:0},{warehouseId:'other',userId:'owner',state:'REVOKED',warehouseStatus:'ACTIVE',rowVersion:1}])}));
 await c.refresh();await c.select('a');await c.loadInventory(0,false,null,null,null,0);
 assert.deepEqual(c.getSnapshot().business.eligibleLocations,['w']);assert.equal(c.getSnapshot().business.products.items[0].id,'sku');
});

const operationalPermissions=['SALES_ORDER_READ','INVENTORY_STOCK_READ','ORGANIZATION_LOCATION_READ'];
function ordinaryWarehouseFixture(probe){
 const worker={...a,membershipRole:'MEMBER'};
 return createSessionCoordinator(api({tenants:async()=>[worker],selectTenant:async()=>worker,
   myAccess:async()=>({...rbMy,membershipRole:'MEMBER',permissions:[...operationalPermissions]}),
   orders:async()=>businessPage(),warehouses:async()=>businessPage([
     {id:'w',name:'Warehouse',status:'ACTIVE',rowVersion:0},
     {id:'other',name:'Other',status:'ACTIVE',rowVersion:0},
     {id:'closed',name:'Closed',status:'ARCHIVED',rowVersion:1}]),
   memberScopes:async()=>{throw Error('ordinary staff must not call IAM administration')},
   pickingQueue:probe}));
}
test('ordinary warehouse selector admits an empty authorized queue, excludes denied and inactive locations',async()=>{
 const calls=[];const c=ordinaryWarehouseFixture(async(t,w,page)=>{
   calls.push([t,w,page]);if(w==='other')throw new IamFailure('denied',403);return [];
 });
 await c.refresh();await c.select('a');await c.loadSales();await c.loadSalesWarehouses();
 assert.equal(c.getSnapshot().phase,'selected');assert.deepEqual(c.getSnapshot().business.warehouses.eligible,['w']);
 assert.deepEqual(calls,[['a','w',0],['a','other',0]]);
});
test('ordinary warehouse selector propagates rate limits instead of presenting incomplete discovery as success',async()=>{
 const c=ordinaryWarehouseFixture(async()=>{throw new IamFailure('rate-limit',429)});
 await c.refresh();await c.select('a');await c.loadSales();await c.loadSalesWarehouses();
 assert.equal(c.getSnapshot().failure,'rate-limit');assert.equal(c.getSnapshot().business,null);
});
test('ordinary warehouse selector checks revocation again before opening cached eligible warehouse',async()=>{
 let active=true,calls=0;const c=ordinaryWarehouseFixture(async(t,w)=>{
   calls++;if(w!=='w'||!active)throw new IamFailure('denied',403);return [];
 });
 await c.refresh();await c.select('a');await c.loadSales();await c.loadSalesWarehouses();
 assert.deepEqual(c.getSnapshot().business.warehouses.eligible,['w']);active=false;
 await c.loadSalesWarehouses(0,'w');
 assert.equal(c.getSnapshot().failure,'denied');assert.equal(c.getSnapshot().business,null);
 assert.equal(calls,4);
});

function manualPriceFixture({race=false,unknown=false}={}){
 const offer={tenantId:'a',id:'o',catalogItemId:'sku',title:'Offer',unitPrice:50,currency:'KZT',state:'PUBLISHED',rowVersion:1};
 const product={tenantId:'a',id:'sku',kind:'PRODUCT',state:'PUBLISHED',sku:'SKU',rowVersion:1};
 const contact={id:'contact',name:'Contact',status:'ACTIVE',email:'fixture@example.test',rowVersion:1};
 let live={...offer};const writes=[];
 const c=createSessionCoordinator(api({
   myAccess:async()=>({...rbMy,permissions:['SALES_ORDER_READ','SALES_ORDER_CREATE','CRM_READ','CRM_PII_READ','CATALOG_READ','STOREFRONT_OFFER_MANAGE']}),
   orders:async()=>businessPage(),customers:async()=>businessPage([businessCompany]),catalog:async()=>businessPage([product]),
   contacts:async()=>businessPage([contact]),storeOffers:async()=>businessPage([offer]),storefronts:async()=>[{state:'PUBLISHED'}],
   catalogDetail:async()=>({item:product}),storeOffer:async()=>({...live}),
   createManualOrder:async(t,c,contact,v,lines,key)=>{
     writes.push({lines,key});
     if(unknown)throw new IamFailure('unknown-outcome');
     if(race&&writes.length===1){live={...live,unitPrice:55,rowVersion:2};throw new IamFailure('conflict',409,'PRICE_RECONFIRM_REQUIRED');}
     return 'order';
   },
   order:async()=>({order:{id:'order',status:'PLACED',totalAmount:live.unitPrice*2,currency:'KZT',rowVersion:0},lines:[{id:'l',offerId:'o',catalogItemId:'sku',titleSnapshot:'Offer',quantity:2,unitPriceSnapshot:live.unitPrice,currency:'KZT'}]}),
   orderEvents:async()=>[]}));
 return {c,writes,price:(unitPrice,rowVersion)=>{live={...live,unitPrice,rowVersion}}};
}
async function openManualCart(c){
 await c.refresh();await c.select('a');await c.loadSales();await c.prepareManualOrder();
 await c.prepareManualOrder(0,0,'c','sku');c.addManualLine('o',2);
}
test('manual order requires independent consent for every new quote and never silently updates cart',async()=>{
 const {c,writes,price}=manualPriceFixture();await openManualCart(c);price(55,2);
 await c.createManualOrder('contact',null);assert.equal(writes.length,0);
 let q=c.getSnapshot().business.manual.reconfirmation;
 assert.equal(q.previous[0].offer.unitPrice,50);assert.equal(q.current[0].offer.unitPrice,55);assert.equal(q.current[0].quantity,2);
 await c.createManualOrder('contact',null);assert.equal(writes.length,0);
 price(60,3);await c.createManualOrder('contact',null,0,true);assert.equal(writes.length,0);
 q=c.getSnapshot().business.manual.reconfirmation;assert.equal(q.previous[0].offer.unitPrice,55);assert.equal(q.current[0].offer.unitPrice,60);
 await c.createManualOrder('contact',null,0,true);assert.equal(writes.length,1);assert.equal(writes[0].lines[0].expectedOfferVersion,3);
 assert.equal(c.getSnapshot().business.detail.order.status,'PLACED');assert.equal(c.getSnapshot().business.manual,null);
});
test('typed server price race returns a new quote without automatic retry; decline discards it',async()=>{
 const {c,writes}=manualPriceFixture({race:true});await openManualCart(c);
 await c.createManualOrder('contact',null);assert.equal(writes.length,1);
 assert.equal(c.getSnapshot().business.manual.reconfirmation.current[0].offer.unitPrice,55);
 assert.equal(c.getSnapshot().businessWriteHold,false);c.declineManualReconfirmation();
 assert.equal(c.getSnapshot().business.manual.reconfirmation,undefined);assert.equal(c.getSnapshot().business.manual.cart.length,0);
 await c.createManualOrder('contact',null,0,true);assert.equal(writes.length,1);
});
test('unknown checkout outcome does not become a new quote or permit resubmission',async()=>{
 const {c,writes}=manualPriceFixture({unknown:true});await openManualCart(c);
 await c.createManualOrder('contact',null);assert.equal(writes.length,1);assert.equal(c.getSnapshot().failure,'unknown-outcome');
 await c.refresh();await c.select('a');await c.loadSales();await c.prepareManualOrder();assert.equal(c.getSnapshot().businessWriteHold,true);assert.equal(writes.length,1);
});
