import test from 'node:test';
import assert from 'node:assert/strict';
import {createNativeIamCandidate,iamBase} from '../src/api/nativeIam.ts';
const location=new URL('https://rm.example.test/rm/app/#WP-01/IAM-P01');
const id='00000000-0000-4000-8000-000000000001';
const org='00000000-0000-4000-8000-000000000002';
const tenant={tenantId:id,organizationId:org,displayName:'Demo',membershipRole:'OWNER',rbacEnforced:true};
const json=(v,status=200)=>Response.json(v,{status});
const csrf=()=>json({headerName:'X-RM-CSRF',token:'fixture-token'});
function fixture(responses){const calls=[];const client=createNativeIamCandidate(location,async(path,init)=>{calls.push({path,init});const next=responses.shift();if(next instanceof Error)throw next;if(!next)throw Error('unexpected request');return next;});return {client,calls};}
test('canonical HTTPS prefix and rejection of HTTP',()=>{assert.equal(iamBase(location),'/rm/api/v1/iam/');assert.throws(()=>iamBase(new URL('http://localhost/app/')));assert.throws(()=>iamBase(new URL('https://rm.example.test/other')));});
test('login and logout bootstrap fresh CSRF and use same-origin only',async()=>{const {client,calls}=fixture([csrf(),new Response(null,{status:204}),csrf(),new Response(null,{status:204})]);await client.login('demo@example.test','fixture');await client.logout();assert.deepEqual(calls.map(c=>c.path),['/rm/api/v1/iam/auth/csrf','/rm/api/v1/iam/auth/login','/rm/api/v1/iam/auth/csrf','/rm/api/v1/iam/auth/logout']);assert.ok(calls.every(c=>c.init.credentials==='same-origin'&&c.init.mode==='same-origin'&&c.init.redirect==='error'&&c.init.cache==='no-store'));assert.equal(calls[1].init.headers['X-RM-CSRF'],'fixture-token');assert.equal(calls[3].init.body,undefined);});
test('read own tenants and select exact returned identity',async()=>{const {client,calls}=fixture([json([tenant]),csrf(),json(tenant)]);assert.deepEqual(await client.tenants(),[tenant]);assert.deepEqual(await client.selectTenant(id),tenant);assert.equal(calls[2].path,'/rm/api/v1/iam/me/tenants/'+id+'/select');assert.equal(calls[2].init.body,undefined);});
test('invalid selector ID never fetches; foreign response is unknown',async()=>{const {client,calls}=fixture([csrf(),json({...tenant,tenantId:org})]);await assert.rejects(client.selectTenant('../auth/logout'),{kind:'invalid'});assert.equal(calls.length,0);await assert.rejects(client.selectTenant(id),{kind:'unknown-outcome'});});
test('create sends additional and stable caller-supplied identity, no automatic retry',async()=>{const {client,calls}=fixture([csrf(),new Error('lost response')]);const draft={tenantId:id,legalName:'Demo',displayName:'Demo',countryCode:'KZ',additional:false};await assert.rejects(client.createTenant(draft),{kind:'unknown-outcome'});assert.equal(calls.length,2);assert.deepEqual(JSON.parse(calls[1].init.body),draft);});
test('missing CSRF, denial, malformed DTO and rate limit fail closed',async()=>{let f=fixture([json({headerName:'wrong',token:'x'})]);await assert.rejects(f.client.logout(),{kind:'invalid-response'});assert.equal(f.calls.length,1);f=fixture([json({status:'UP'})]);await assert.rejects(f.client.tenants(),{kind:'invalid-response'});f=fixture([new Response(null,{status:401})]);await assert.rejects(f.client.tenants(),{kind:'unauthenticated'});f=fixture([csrf(),new Response(null,{status:403})]);await assert.rejects(f.client.selectTenant(id),{kind:'denied'});f=fixture([csrf(),new Response(null,{status:429})]);await assert.rejects(f.client.login('demo@example.test','fixture'),{kind:'rate-limit'});});
test('concurrent mutations do not interleave CSRF requests',async()=>{let release;const calls=[];const wait=new Promise(r=>{release=r});const client=createNativeIamCandidate(location,async(path)=>{calls.push(path);await wait;return path.endsWith('/csrf')?csrf():new Response(null,{status:204});});const first=client.logout();await assert.rejects(client.logout(),{kind:'conflict'});release();await first;assert.equal(calls.length,2);});

test('identity commands use exact paths, status and fresh CSRF with no implicit login',async()=>{
  const {client,calls}=fixture([csrf(),new Response(null,{status:202}),csrf(),new Response(null,{status:204}),csrf(),new Response(null,{status:202}),csrf(),new Response(null,{status:204})]);
  const proof={challengeId:id,proof:'p'.repeat(32),password:'p'.repeat(15)};
  await client.register('demo@example.test');await client.verifyRegistration(proof);
  await client.requestPasswordReset('demo@example.test');await client.confirmPasswordReset(proof);
  assert.deepEqual(calls.filter(c=>c.init.method==='POST').map(c=>c.path),['/rm/api/v1/iam/auth/registrations','/rm/api/v1/iam/auth/registrations/verify','/rm/api/v1/iam/auth/password-reset-requests','/rm/api/v1/iam/auth/password-reset-confirmations']);
  assert.equal(calls.length,8);assert.deepEqual(JSON.parse(calls[3].init.body),proof);
  assert.ok(calls.every(c=>c.init.credentials==='same-origin'&&c.init.cache==='no-store'&&c.init.redirect==='error'));
});
test('identity invalid input never fetches; lost response is never retried',async()=>{
  const {client,calls}=fixture([csrf(),new Error('lost response')]);
  await assert.rejects(client.verifyRegistration({challengeId:'bad',proof:'p'.repeat(32),password:'p'.repeat(15)}),{kind:'invalid'});
  await assert.rejects(client.confirmPasswordReset({challengeId:id,proof:'p'.repeat(31),password:'p'.repeat(15)}),{kind:'invalid'});
  assert.equal(calls.length,0);await assert.rejects(client.register('demo@example.test'),{kind:'unknown-outcome'});assert.equal(calls.length,2);
});
test('identity wrong success status and 429 are not accepted',async()=>{
  let f=fixture([csrf(),new Response(null,{status:204})]);await assert.rejects(f.client.register('demo@example.test'),{kind:'unknown-outcome'});
  f=fixture([csrf(),new Response(null,{status:429})]);await assert.rejects(f.client.requestPasswordReset('demo@example.test'),{kind:'rate-limit'});
});

const invitationFixture={invitationId:'00000000-0000-4000-8000-000000000003',tenantId:id,userId:org,generation:2,status:'PENDING',rowVersion:3,createdAt:'2026-12-12T00:00:00Z',decidedAt:null,expiresAt:'2026-12-13T00:00:00Z'};
test('versioned invitation issue and acceptance preserve prefix, identity and version',async()=>{
  const {client,calls}=fixture([json([invitationFixture]),csrf(),json(invitationFixture),csrf(),json({userId:org,membershipRole:'MEMBER',status:'ACTIVE'})]);
  const [i]=await client.invitations();await client.inviteMember(id,org);await client.acceptInvitation(i);
  assert.equal(calls[0].path,'/rm/api/v1/iam/me/invitations/versioned');
  assert.equal(calls[2].path,'/rm/api/v1/tenants/'+id+'/iam/invitations/versioned');
  assert.equal(calls[4].path,'/rm/api/v1/tenants/'+id+'/iam/invitations/'+i.invitationId+'/accept');
  assert.deepEqual(JSON.parse(calls[4].init.body),{generation:2,expectedVersion:3});
});
test('invitation foreign response and invalid UUID fail closed',async()=>{
  const {client,calls}=fixture([csrf(),json({...invitationFixture,tenantId:org})]);
  await assert.rejects(client.inviteMember('../bad',org),{kind:'invalid'});assert.equal(calls.length,0);
  await assert.rejects(client.inviteMember(id,org),{kind:'unknown-outcome'});assert.equal(calls.length,2);
});
test('member page validates version and strips unrelated response fields',async()=>{
  const row={userId:org,membershipRole:'MEMBER',status:'ACTIVE',joinedAt:'2026-12-12T00:00:00Z',rowVersion:0};
  const {client,calls}=fixture([json({items:[{...row,avatar:{ignored:true}}],page:0,size:20,totalElements:1,totalPages:1})]);
  assert.deepEqual((await client.members(id,0)).items,[row]);assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/iam/members/search?page=0&size=20');
});

const roleFixture={id:'00000000-0000-4000-8000-000000000004',code:'CRM_OPERATOR',displayName:'CRM',active:true};
test('RBAC grants and assignments use exact PUT DELETE routes with fresh CSRF',async()=>{
  const {client,calls}=fixture([csrf(),new Response(null,{status:204}),csrf(),new Response(null,{status:204}),csrf(),new Response(null,{status:204})]);
  await client.roleCommand(id,{kind:'permission',roleId:roleFixture.id,permission:'CRM_READ',grant:true});
  await client.roleCommand(id,{kind:'assignment',roleId:roleFixture.id,userId:org,grant:false});
  await client.roleCommand(id,{kind:'own',roleId:roleFixture.id,grant:true});
  assert.deepEqual(calls.filter(c=>c.init.method!=='GET').map(c=>[c.init.method,c.path]),[['PUT','/rm/api/v1/tenants/'+id+'/iam/roles/'+roleFixture.id+'/permissions/CRM_READ'],['DELETE','/rm/api/v1/tenants/'+id+'/iam/roles/'+roleFixture.id+'/members/'+org],['PUT','/rm/api/v1/tenants/'+id+'/iam/roles/'+roleFixture.id+'/own-working-role']]);
  assert.ok(calls.filter(c=>c.init.method!=='GET').every(c=>c.init.headers['X-RM-CSRF']==='fixture-token'));
});
test('RBAC forbids management and worker grant paths and treats lost PUT as unknown',async()=>{
  const {client,calls}=fixture([csrf(),new Error('lost')]);
  for(const permission of ['TENANT_RBAC_MANAGE','EVT_WORKER_DISCOVER','../CRM_READ'])await assert.rejects(client.roleCommand(id,{kind:'permission',roleId:roleFixture.id,permission,grant:true}),{kind:'invalid'});
  assert.equal(calls.length,0);await assert.rejects(client.roleCommand(id,{kind:'active',roleId:roleFixture.id,active:false}),{kind:'unknown-outcome'});assert.equal(calls.length,2);
});
test('effective access rejects foreign tenant and mismatched employee',async()=>{
  const access={tenantId:id,membershipRole:'OWNER',rbacEnforced:true,functionalRoles:[],permissions:['TENANT_RBAC_MANAGE']};
  const {client}=fixture([json({...access,tenantId:org}),json({userId:id,membershipStatus:'ACTIVE',eligible:true,effective:access}),json({userId:org,membershipStatus:'LEFT',eligible:false,effective:null})]);
  await assert.rejects(client.myAccess(id),{kind:'invalid-response'});await assert.rejects(client.employeeAccess(id,org),{kind:'invalid-response'});
  assert.equal((await client.employeeAccess(id,org)).effective,null);
});
test('role create validates canonical response and GET role list',async()=>{
  const {client,calls}=fixture([csrf(),json(roleFixture),json([roleFixture])]);
  await client.roleCommand(id,{kind:'create',code:'CRM_OPERATOR',displayName:'CRM'});
  assert.deepEqual(await client.roles(id),[roleFixture]);assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/iam/roles');
});

test('share code issue revoke redeem use scoped paths and exact secret body',async()=>{
  const token='a'.repeat(43),expiresAt='2027-01-01T00:00:00Z';
  const {client,calls}=fixture([csrf(),json({token,expiresAt}),csrf(),new Response(null,{status:204}),csrf(),json({userId:org,membershipRole:'MEMBER',status:'INVITED'})]);
  assert.deepEqual(await client.issueShareCode(id),{token,expiresAt});await client.revokeShareCode();await client.redeemShareCode(id,token);
  assert.deepEqual(calls.filter(c=>c.init.method!=='GET').map(c=>[c.init.method,c.path]),[['POST','/rm/api/v1/iam/me/invitation-code'],['DELETE','/rm/api/v1/iam/me/invitation-code'],['POST','/rm/api/v1/tenants/'+id+'/iam/invitations/redeem-code']]);
  assert.deepEqual(JSON.parse(calls[5].init.body),{token});assert.ok(calls.every(c=>!c.path.includes(token)));
});
test('share code invalid input never fetches; ACTIVE response is not invite success',async()=>{
  const {client,calls}=fixture([csrf(),json({userId:org,membershipRole:'MEMBER',status:'ACTIVE'})]);
  await assert.rejects(client.redeemShareCode(id,'short'),{kind:'invalid'});assert.equal(calls.length,0);
  await assert.rejects(client.redeemShareCode(id,'a'.repeat(43)),{kind:'unknown-outcome'});
});
test('warehouse selectors use real org route and reject cross-tenant records',async()=>{
  const row={id:org,workspaceId:id,type:'WAREHOUSE',name:'W',status:'ACTIVE',rowVersion:0};
  const page=x=>({items:[x],page:0,size:20,totalElements:1,totalPages:1});
  const {client,calls}=fixture([json(page(row)),json(page({...row,workspaceId:org}))]);
  assert.equal((await client.warehouses(id,0)).items[0].name,'W');
  assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/organization/locations?type=WAREHOUSE&page=0&size=20');
  await assert.rejects(client.warehouses(id,0),{kind:'invalid-response'});
});
test('scope reads require exact warehouse and user; writes use PUT DELETE',async()=>{
  const row={warehouseId:org,userId:id,state:'ACTIVE',warehouseStatus:'ACTIVE',rowVersion:0};
  const page=x=>({items:[x],page:0,size:20,totalElements:1,totalPages:1});
  const {client,calls}=fixture([json(page(row)),json(page({...row,userId:org})),csrf(),new Response(null,{status:204}),csrf(),new Response(null,{status:204})]);
  assert.equal((await client.warehouseStaff(id,org,0)).items[0].state,'ACTIVE');
  await assert.rejects(client.memberScopes(id,id,0),{kind:'invalid-response'});
  await client.changeWarehouseScope(id,org,id,true);await client.changeWarehouseScope(id,org,id,false);
  assert.deepEqual(calls.filter(c=>c.init.method!=='GET').map(c=>c.init.method),['PUT','DELETE']);
});

const companyFixture={tenantId:id,id:org,type:'COMPANY',name:'Company',regionZoneId:null,katoCode:null,status:'ACTIVE',rowVersion:0,primaryCategoryId:null};
const taskFixture={tenantId:id,id:org,title:'Review order',assigneeUserId:id,createdBy:id,state:'OPEN',dueAt:'2027-01-01T10:00:00Z',version:0};
test('CRM company page preserves masked person and uses exact encoded query',async()=>{
  const person={id:org,type:'PERSON',companyLabel:null,regionZoneId:null,status:'ACTIVE',createdAt:'2026-12-01T00:00:00Z',rowVersion:0};
  const {client,calls}=fixture([json({items:[person],page:0,size:20,totalElements:1,totalPages:1}),json({items:[{...person,companyLabel:'PII'}],page:0,size:20,totalElements:1,totalPages:1})]);
  assert.equal((await client.customers(id,0,{status:'ACTIVE'})).items[0].companyLabel,null);
  assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/crm/customers?page=0&size=20&status=ACTIVE');
  await assert.rejects(client.customers(id,0),{kind:'invalid-response'});
});
test('CRM create and versioned update use CSRF and preserve optional KATO',async()=>{
  const {client,calls}=fixture([csrf(),json(companyFixture,201),csrf(),json({...companyFixture,name:'Updated',rowVersion:1})]);
  const created=await client.saveCompany(id,'Company',null);
  await client.saveCompany(id,'Updated',created);
  assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/crm/customers/companies');
  assert.equal(calls[3].init.method,'PUT');
  assert.deepEqual(JSON.parse(calls[3].init.body),{name:'Updated',katoCode:null,expectedVersion:0});
});
test('CRM rejects foreign company and malformed write response',async()=>{
  const {client}=fixture([json({...companyFixture,tenantId:org}),csrf(),json({...companyFixture,id:'bad'},201)]);
  await assert.rejects(client.company(id,org),{kind:'invalid-response'});
  await assert.rejects(client.saveCompany(id,'Company',null),{kind:'unknown-outcome'});
});
test('task list and self creation use closed title vocabulary and request key',async()=>{
  const {client,calls}=fixture([json([taskFixture]),csrf(),json(taskFixture)]);
  assert.equal((await client.tasks(id,0,'OPEN'))[0].id,org);
  await assert.rejects(client.createOwnTask(id,id,'Free text',taskFixture.dueAt,'stable-key'),{kind:'invalid'});
  await client.createOwnTask(id,id,'Review order',taskFixture.dueAt,'stable-key');
  assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/tasks?limit=20&offset=0&state=OPEN');
  assert.deepEqual(JSON.parse(calls[2].init.body),{title:'Review order',assigneeUserId:id,dueAt:taskFixture.dueAt,requestKey:'stable-key'});
});
test('task transitions validate state and use versioned payload without retry',async()=>{
  const {client,calls}=fixture([csrf(),json({...taskFixture,state:'IN_PROGRESS',version:1}),csrf(),new Error('lost')]);
  await assert.rejects(client.moveTask(id,taskFixture,'complete','stable-key'),{kind:'invalid'});
  const moved=await client.moveTask(id,taskFixture,'start','stable-key');
  assert.deepEqual(JSON.parse(calls[1].init.body),{expectedVersion:0,requestKey:'stable-key'});
  await assert.rejects(client.moveTask(id,moved,'complete','another-key'),{kind:'unknown-outcome'});
  assert.equal(calls.length,4);
});

test('CRM detail person typed; contact page rejects foreign parent',async()=>{
 const p={...companyFixture,type:'PERSON',name:'Synthetic'};
 const c={id:org,customerId:id,name:'Fixture',email:null,phone:null,status:'ACTIVE',rowVersion:0,primary:false};
 const pg=x=>({items:[x],page:0,size:20,totalElements:1,totalPages:1});
 const {client}=fixture([json(p),json(pg(c)),json(pg({...c,customerId:org}))]);
 assert.equal((await client.customer(id,org,'PERSON')).type,'PERSON');
 assert.equal((await client.contacts(id,id)).items[0].name,'Fixture');
 await assert.rejects(client.contacts(id,id),{kind:'invalid-response'});
});
test('customer archive is versioned and status reads have exact enum',async()=>{
 const {client,calls}=fixture([csrf(),new Response(null,{status:204}),json('ARCHIVED')]);
 await client.customerLifecycle(id,{id:org,status:'ACTIVE',rowVersion:4},false);
 assert.deepEqual(JSON.parse(calls[1].init.body),{expectedVersion:4});
 assert.equal(await client.customerStatus(id,org),'ARCHIVED');
});
test('manager task history and reschedule validate exact object',async()=>{
 const h={id,taskId:org,action:'DUE_DATE_CHANGED',previousVersion:0,newVersion:1,occurredAt:taskFixture.dueAt};
 const due='2027-01-02T10:00:00Z';
 const {client,calls}=fixture([json([h]),csrf(),json({...taskFixture,dueAt:due,version:1})]);
 assert.equal((await client.taskHistory(id,org,true))[0].newVersion,1);
 await client.rescheduleTask(id,taskFixture,due,'stable-key');
 assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/tasks/manager/'+org+'/history?limit=20');
 assert.equal(calls[2].init.method,'PUT');
});
test('follow-up uses interaction owner endpoint and stable request key',async()=>{
 const i={tenantId:id,id:org,status:'OPEN'};
 const {client,calls}=fixture([csrf(),json(taskFixture),json({tenantId:id,taskId:org,interactionId:id})]);
 await client.createFollowup(id,i,id,'Review order',taskFixture.dueAt,'stable-key');
 assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/crm/interactions/'+org+'/tasks');
 assert.equal((await client.taskLink(id,org)).interactionId,id);
});

const skuFixture={tenantId:id,id:org,sku:'SKU-1',modelCode:null,kind:'PRODUCT',sourceLocale:'ru',state:'DRAFT',rowVersion:0};
test('catalog create and detail validate tenant and exact route',async()=>{
 const d={sku:'SKU-1',kind:'PRODUCT',locale:'ru',sourceName:'Fixture',modelCode:null};
 const {client,calls}=fixture([csrf(),json(skuFixture,201),json({item:skuFixture,sourceName:'Fixture',effectivePrice:null,groupAssignment:null}),json({item:{...skuFixture,tenantId:org},sourceName:'Fixture',effectivePrice:null,groupAssignment:null})]);
 const saved=await client.createCatalog(id,d);assert.equal(saved.sku,'SKU-1');
 assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/catalog/items');
 assert.equal((await client.catalogDetail(id,org,taskFixture.dueAt)).sourceName,'Fixture');
 await assert.rejects(client.catalogDetail(id,org,taskFixture.dueAt),{kind:'invalid-response'});
});
test('price writes use explicit version and reject unsafe decimal range',async()=>{
 const {client,calls}=fixture([csrf(),json({...skuFixture,rowVersion:1})]);
 await assert.rejects(client.addCatalogPrice(id,skuFixture,'999999999999999.9999','KZT',taskFixture.dueAt),{kind:'invalid'});
 await client.addCatalogPrice(id,skuFixture,'12.3456','KZT',taskFixture.dueAt);
 assert.deepEqual(JSON.parse(calls[1].init.body),{amount:12.3456,currency:'KZT',validFrom:taskFixture.dueAt,expectedVersion:0});
});
test('KATO regions are global authenticated reference, not IAM or tenant path',async()=>{
 const {client,calls}=fixture([json([{code:'750000000',nameRus:'Алматы',nameKaz:'Алматы',level:1}])]);
 assert.equal((await client.katoRegions())[0].code,'750000000');
 assert.equal(calls[0].path,'/rm/api/v1/reference/kato/regions');
});
test('manager QUEUED keyset validates state and cursor',async()=>{
 const {client,calls}=fixture([json({items:[{...taskFixture,state:'QUEUED'}],nextAfterId:org}),json({items:[taskFixture],nextAfterId:null})]);
 assert.equal((await client.taskQueue(id)).nextAfterId,org);
 assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/tasks/manager/queue?limit=20');
 await assert.rejects(client.taskQueue(id,org),{kind:'invalid-response'});
});
test('contract create binds customer and asOf',async()=>{
 const row={id:org,tenantId:id,customerId:id,contractCode:'C-1',startsOn:'2027-01-01',endsOn:null,status:'DRAFT',expiryIndicator:'DRAFT',rowVersion:0};
 const {client,calls}=fixture([csrf(),json(row,201)]);
 await client.createContract(id,id,'C-1','2027-01-01',null,'2026-12-12');
 assert.deepEqual(JSON.parse(calls[1].init.body),{customerId:id,code:'C-1',startsOn:'2027-01-01',endsOn:null,asOf:'2026-12-12'});
});

test('catalog publication and source translation retain version and locale',async()=>{
 const {client,calls}=fixture([csrf(),json({...skuFixture,rowVersion:1}),csrf(),json({...skuFixture,rowVersion:2,state:'PUBLISHED'})]);
 const renamed=await client.changeCatalog(id,skuFixture,{kind:'source-name',name:'Updated'});
 await client.changeCatalog(id,renamed,{kind:'publish'});
 assert.deepEqual(JSON.parse(calls[1].init.body),{locale:'ru',name:'Updated',expectedVersion:0});
 assert.equal(calls[3].path,'/rm/api/v1/tenants/'+id+'/catalog/items/'+org+'/publish');
});
test('catalog group assignment has independent revision',async()=>{
 const detail={item:skuFixture,sourceName:'Fixture',effectivePrice:null,groupAssignment:null};
 const group={id,kind:'PRODUCT',code:'GROUP',label:'Group',revision:1,parentId:null};
 const {client,calls}=fixture([csrf(),json({itemId:org,groupId:id,revision:1})]);
 await client.assignCatalogGroup(id,detail,group);
 assert.deepEqual(JSON.parse(calls[1].init.body),{groupId:id,expectedRevision:0});
});
test('QR issue/revoke/reissue uses generation and respective version',async()=>{
 const offer={tenantId:id,id:org,catalogItemId:id,title:'Fixture',unitPrice:12,currency:'KZT',state:'PUBLISHED',rowVersion:4};
 const first={offerId:org,publicRef:'A'.repeat(32),generation:1,state:'ACTIVE',rowVersion:0,issuedAt:taskFixture.dueAt};
 const revoked={...first,state:'REVOKED',rowVersion:1};
 const second={...first,publicRef:'B'.repeat(32),generation:2};
 const {client,calls}=fixture([csrf(),json(first),csrf(),json(revoked),csrf(),json(second)]);
 await client.changeOfferQr(id,offer,null,'issue','stable-key');
 await client.changeOfferQr(id,offer,first,'revoke','revoke-key');
 await client.changeOfferQr(id,offer,revoked,'reissue','reissue-key');
 assert.deepEqual(JSON.parse(calls[3].init.body),{expectedVersion:0,expectedGeneration:1,requestKey:'revoke-key'});
 assert.deepEqual(JSON.parse(calls[5].init.body),{expectedVersion:4,expectedGeneration:1,requestKey:'reissue-key'});
});
test('contract terminal transition and renew enforce owner semantics',async()=>{
 const row={id:org,tenantId:id,customerId:id,contractCode:'C-1',startsOn:'2027-01-01',endsOn:'2027-02-01',status:'ACTIVE',expiryIndicator:'VALID',rowVersion:1};
 const {client,calls}=fixture([csrf(),json({...row,endsOn:'2027-03-01',rowVersion:2})]);
 await assert.rejects(client.changeContract(id,row,'2027-01-01',{kind:'status',status:'DRAFT'}),{kind:'invalid'});
 await client.changeContract(id,row,'2027-01-01',{kind:'renew',extendedEnd:'2027-03-01'});
 assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/crm/contracts/'+org+'/renew');
});

test('catalog detail accepts exact unassigned revision zero sentinel',async()=>{
 const {client}=fixture([json({item:skuFixture,sourceName:'Fixture',effectivePrice:null,groupAssignment:{itemId:org,revision:0,groupId:null}}),json({item:skuFixture,sourceName:'Fixture',effectivePrice:null,groupAssignment:{itemId:org,revision:0,groupId:id}})]);
 assert.equal((await client.catalogDetail(id,org,taskFixture.dueAt)).groupAssignment,null);
 await assert.rejects(client.catalogDetail(id,org,taskFixture.dueAt),{kind:'invalid-response'});
});
test('stock receipts bind exact tenant, location and item',async()=>{
 const row={tenantId:id,locationId:org,itemId:id,onHand:2,reserved:0,available:2,rowVersion:0};
 const {client,calls}=fixture([json(row),csrf(),json({id:org,tenantId:id,locationId:org,itemId:id,delta:2,before:0,after:2})]);
 assert.equal((await client.stockPosition(id,org,id)).onHand,2);
 assert.equal(await client.receiveStock(id,org,id,'2','stable-key'),org);
 assert.deepEqual(JSON.parse(calls[2].init.body),{locationId:org,itemId:id,quantity:2,requestKey:'stable-key'});
});
test('sales order detail excludes unrelated buyer data and rejects foreign id',async()=>{
 const order={id:org,status:'PLACED',totalAmount:12,currency:'KZT',createdAt:taskFixture.dueAt,rowVersion:0,buyerEmail:'private'};
 const {client}=fixture([json({order,lines:[]}),json({order:{...order,id},lines:[]})]);
 assert.equal((await client.order(id,org)).order.buyerEmail,undefined);
 await assert.rejects(client.order(id,org),{kind:'invalid-response'});
});

test('manual order sends selected contact and offer versions with request key',async()=>{
 const {client,calls}=fixture([csrf(),json({order:{orderId:org,tenantId:id,status:'PLACED'}})]);
 assert.equal(await client.createManualOrder(id,id,org,3,{offerId:org,quantity:2,expectedOfferVersion:4},'stable-key'),org);
 assert.deepEqual(JSON.parse(calls[1].init.body),{customerId:id,contactId:org,expectedContactVersion:3,requestKey:'stable-key',lines:[{offerId:org,quantity:2,expectedOfferVersion:4}]});
});
test('sales commands verify status and reserve receipt, do not use invented version payload',async()=>{
 const order={id:org,status:'PLACED',totalAmount:12,currency:'KZT',createdAt:taskFixture.dueAt,rowVersion:0};
 const {client,calls}=fixture([csrf(),json({orderId:org,status:'CONFIRMED',affectedLines:1}),csrf(),json({orderId:org,status:'CANCELLED',affectedLines:1})]);
 await client.changeOrder(id,order,'confirm',id);
 await client.changeOrder(id,{...order,status:'CONFIRMED'},'cancel',null);
 assert.deepEqual(JSON.parse(calls[1].init.body),{warehouseId:id});
 assert.equal(calls[3].init.body,undefined);
});
test('reservation list validates order and tenant rather than trusting selected filter',async()=>{
 const r={id:org,tenantId:id,orderId:org,orderLineId:id,locationId:org,itemId:id,quantity:2,state:'ACTIVE',createdAt:taskFixture.dueAt,updatedAt:taskFixture.dueAt};
 const page=items=>({items,page:0,size:20,totalElements:items.length,totalPages:1});
 const {client}=fixture([json(page([r])),json(page([{...r,orderId:id}]))]);
 assert.equal((await client.orderReservations(id,org)).items[0].quantity,2);
 await assert.rejects(client.orderReservations(id,org),{kind:'invalid-response'});
});
test('picking queue is warehouse-scoped and rejects terminal orders',async()=>{
 const row={orderId:org,status:'CONFIRMED',rowVersion:1,generation:0,assignee:null};
 const {client,calls}=fixture([json([row]),json([{...row,status:'COMPLETED'}])]);
 assert.equal((await client.pickingQueue(id,org))[0].orderId,org);
 assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/sales/warehouses/'+org+'/picking/queue?page=0&size=20');
 await assert.rejects(client.pickingQueue(id,org),{kind:'invalid-response'});
});

test('picking progress and versioned commands use exact warehouse, quantity and generation',async()=>{
 const line={orderLineId:org,itemId:id,quantity:2,picked:false,reversePicked:false,sku:'SKU-1'};
 const work={generation:0,assignee:id,rowVersion:2,status:'PREPARING'};
 const {client,calls}=fixture([json({work,lines:[line],incident:null}),csrf(),json({orderId:org,warehouseId:id,status:'PREPARING',rowVersion:3})]);
 const p=await client.pickingProgress(id,id,org);
 await assert.rejects(client.changePicking(id,id,org,p,{kind:'pick',lineId:org,quantity:1},'stable-key'),{kind:'invalid'});
 await assert.rejects(client.changePicking(id,id,org,p,{kind:'ready'},'stable-key'),{kind:'invalid'});
 assert.equal((await client.changePicking(id,id,org,p,{kind:'pick',lineId:org,quantity:2},'stable-key')).rowVersion,3);
 assert.equal(calls[2].path,'/rm/api/v1/tenants/'+id+'/sales/warehouses/'+id+'/orders/'+org+'/picking/lines/'+org+'/confirm');
 assert.deepEqual(JSON.parse(calls[2].init.body),{expectedVersion:2,requestKey:'stable-key',quantity:2});
});
test('picking incident fences commands and reverse picked lines',async()=>{
 const work={generation:1,assignee:id,rowVersion:3,status:'PREPARING'};
 const line={orderLineId:org,itemId:id,quantity:2,picked:true,reversePicked:false,sku:'SKU'};
 const {client}=fixture([json({work,lines:[line],incident:{id:org}})]);
 const p=await client.pickingProgress(id,id,org);assert.equal(p.incidentOpen,true);
 await assert.rejects(client.changePicking(id,id,org,p,{kind:'ready'},'stable-key'),{kind:'invalid'});
});

test('pickup preview is bound to order and warehouse, completion requires explicit confirmation',async()=>{
 const proof='A'.repeat(43), preview={orderId:org,warehouseId:id,status:'READY_FOR_PICKUP',lines:1,expiresAt:taskFixture.dueAt,rowVersion:5};
 const {client,calls}=fixture([csrf(),json(preview),csrf(),json({handoverId:id,orderId:org,warehouseId:id,status:'COMPLETED',fulfilledLines:1,completedAt:taskFixture.dueAt})]);
 const p=await client.previewPickup(id,id,org,proof);
 await assert.rejects(client.completePickup(id,p,proof,false,'stable-key'),{kind:'invalid'});
 const receipt=await client.completePickup(id,p,proof,true,'stable-key');
 assert.equal(receipt.status,'COMPLETED');assert.equal(calls[3].path,'/rm/api/v1/tenants/'+id+'/sales/warehouses/'+id+'/handover/complete');
 assert.deepEqual(JSON.parse(calls[3].init.body),{rawProof:proof,explicitConfirm:true,expectedVersion:5,requestKey:'stable-key'});
 assert.equal(Object.hasOwn(p,'rawProof'),false);
});
test('buyer checkout uses native buyer namespace and exact accepted version and price',async()=>{
 const ref='A'.repeat(32);const {client,calls}=fixture([csrf(),json({order:{orderId:org,tenantId:id,status:'PLACED'}})]);
 const r=await client.checkoutBuyer(ref,2,4,125.5,'stable-key');assert.equal(r.orderId,org);
 assert.equal(calls[1].path,'/rm/api/v1/buyer/checkout/qr');
 assert.deepEqual(JSON.parse(calls[1].init.body),{publicRef:ref,quantity:2,acceptedOfferVersion:4,acceptedUnitPrice:125.5,currency:'KZT',requestKey:'stable-key'});
});
test('buyer proof must be exact opaque credential',async()=>{
 const ref='A'.repeat(32);const {client,calls}=fixture([csrf(),json({rawProof:'B'.repeat(43),expiresAt:taskFixture.dueAt,generation:1}),csrf(),json({rawProof:'bad',expiresAt:taskFixture.dueAt,generation:2})]);
 assert.equal((await client.issueBuyerProof(ref,'stable-key')).generation,1);
 assert.equal(calls[1].path,'/rm/api/v1/buyer/orders/by-qr/'+ref+'/pickup-proof');
 await assert.rejects(client.issueBuyerProof(ref,'another-key'),{kind:'unknown-outcome'});
});

test('buyer detail binds order ownership and immutable line snapshots',async()=>{
 const ref='A'.repeat(32),order={tenantId:id,orderId:org,status:'COMPLETED'};
 const row={...order,publicRef:ref,rowVersion:5,totalAmount:251,currency:'KZT',lines:[{orderLineId:id,title:'Product',quantity:2,unitPrice:125.5,currency:'KZT'}]};
 const {client}=fixture([json(row),json({...row,tenantId:org})]);
 assert.equal((await client.buyerDetail(ref,order)).lines[0].quantity,2);
 await assert.rejects(client.buyerDetail(ref,order),{kind:'invalid-response'});
});
test('buyer return is bounded to completed own line and explicit UAT policy',async()=>{
 const order={tenantId:id,orderId:org,status:'COMPLETED',publicRef:'A'.repeat(32),rowVersion:5,totalAmount:251,currency:'KZT',lines:[{orderLineId:id,title:'Product',quantity:2,unitPrice:125.5,currency:'KZT'}]};
 const {client,calls}=fixture([csrf(),json({tenantId:id,requestId:org,orderId:org,orderLineId:id,quantity:1,state:'REQUESTED'})]);
 await assert.rejects(client.requestBuyerReturn(order,id,3,'DEFECT','stable-key'),{kind:'invalid'});
 assert.equal(await client.requestBuyerReturn(order,id,1,'DEFECT','stable-key'),org);
 assert.deepEqual(JSON.parse(calls[1].init.body),{orderLineId:id,quantity:1,reasonCode:'DEFECT',policyVersion:'UAT_1',requestKey:'stable-key'});
});

test('buyer profile initialization uses native exact version and CSRF',async()=>{
 const {client,calls}=fixture([csrf(),json({userId:id,displayName:'Buyer',phoneE164:null,rowVersion:0})]);
 assert.equal(await client.initializeBuyerProfile('Buyer'),id);
 assert.equal(calls[1].path,'/rm/api/v1/iam/me/profile');
 assert.equal(calls[1].init.method,'PUT');
 assert.deepEqual(JSON.parse(calls[1].init.body),{displayName:'Buyer',phoneE164:null,expectedVersion:0});
});
test('return reception proof requires approved UAT return and correct opaque format',async()=>{
 const row={tenantId:id,returnId:org,orderId:org,warehouseId:id,state:'APPROVED',rowVersion:2,reasonCode:'DEFECT',policyVersion:'UAT_1',createdAt:taskFixture.dueAt};
 const {client,calls}=fixture([csrf(),json({rawProof:'C'.repeat(43),expiresAt:taskFixture.dueAt,generation:1})]);
 await assert.rejects(client.issueReturnProof({...row,state:'REQUESTED'},'stable-key'),{kind:'invalid'});
 assert.equal((await client.issueReturnProof(row,'stable-key')).generation,1);
 assert.equal(calls[1].path,'/rm/api/v1/buyer/tenants/'+id+'/returns/'+org+'/reception-proof');
});

test('staff return transport binds tenant warehouse and versioned receive transition',async()=>{
 const row={tenantId:id,returnId:org,orderId:id,warehouseId:org,state:'APPROVED',rowVersion:2,reasonCode:'DEFECT',policyVersion:'UAT_1',createdAt:taskFixture.dueAt};
 const {client,calls}=fixture([json([row]),json({summary:row,lines:[{orderLineId:id,quantity:1}],events:[]}),csrf(),json({returnId:org,state:'RECEIVED',version:4,evidenceId:id})]);
 assert.equal((await client.staffReturns(id,org))[0].returnId,org);
 const detail=await client.staffReturn(id,org,org);
 assert.equal((await client.changeReturn(id,org,detail.summary,{kind:'receive',proof:'A'.repeat(43)},'stable-key')).rowVersion,4);
 assert.deepEqual(JSON.parse(calls[3].init.body),{expectedVersion:2,requestKey:'stable-key',rawProof:'A'.repeat(43)});
});
test('return review disallows unapproved transitions and non-UAT policy',async()=>{
 const row={tenantId:id,returnId:org,orderId:id,warehouseId:org,state:'REQUESTED',rowVersion:0,reasonCode:'DEFECT',policyVersion:'UAT_1',createdAt:taskFixture.dueAt};
 const {client,calls}=fixture([csrf(),json({tenantId:id,returnId:org,state:'UNDER_REVIEW',rowVersion:1,decisionEventId:id})]);
 await assert.rejects(client.changeReturn(id,null,row,{kind:'approve'},'stable-key'),{kind:'invalid'});
 await assert.rejects(client.changeReturn(id,null,{...row,policyVersion:'OTHER'},{kind:'review'},'stable-key'),{kind:'invalid'});
 assert.equal((await client.changeReturn(id,null,row,{kind:'review'},'stable-key')).state,'UNDER_REVIEW');
 assert.deepEqual(JSON.parse(calls[1].init.body),{expectedVersion:0,requestKey:'stable-key',policyVersion:'UAT_1'});
});

test('manual basket validates distinct offers and sends each version atomically',async()=>{
 const lines=[{offerId:org,quantity:2,expectedOfferVersion:4},{offerId:id,quantity:3,expectedOfferVersion:7}];
 const {client,calls}=fixture([csrf(),json({order:{orderId:org,tenantId:id,status:'PLACED'}})]);
 await assert.rejects(client.createManualOrder(id,id,org,3,[lines[0],lines[0]],'stable-key'),{kind:'invalid'});
 await assert.rejects(client.createManualOrder(id,id,org,3,[],'stable-key'),{kind:'invalid'});
 assert.equal(await client.createManualOrder(id,id,org,3,lines,'stable-key'),org);
 assert.deepEqual(JSON.parse(calls[1].init.body).lines,lines);
});
test('ordinary picker reassignment sends recipient and expected version without restarting picking',async()=>{
 const progress={work:{generation:0,assignee:id,rowVersion:3,status:'PREPARING'},lines:[{orderLineId:org,itemId:id,quantity:2,picked:true,reversePicked:false,sku:'SKU'}],incidentOpen:false};
 const {client,calls}=fixture([csrf(),json({orderId:org,warehouseId:id,status:'PREPARING',rowVersion:4})]);
 await assert.rejects(client.changePicking(id,id,org,progress,{kind:'assign',recipientId:id},'stable-key'),{kind:'invalid'});
 assert.equal((await client.changePicking(id,id,org,progress,{kind:'assign',recipientId:org},'stable-key')).rowVersion,4);
 assert.equal(calls[1].init.method,'PUT');
 assert.deepEqual(JSON.parse(calls[1].init.body),{expectedVersion:3,requestKey:'stable-key',recipientId:org});
});

test('quarantine resolution requires exact state and action-specific movement evidence',async()=>{
 const row={tenantId:id,returnId:org,orderId:id,warehouseId:org,state:'QUARANTINED',rowVersion:6,reasonCode:'DEFECT',policyVersion:'UAT_1',createdAt:taskFixture.dueAt};
 const {client,calls}=fixture([csrf(),json({returnId:org,resolutionId:id,state:'RESTOCKED',version:7,stockMovementId:org}),csrf(),json({returnId:org,resolutionId:id,state:'DISPOSED',version:7,stockMovementId:null})]);
 const restock={kind:'resolve',action:'RESTOCK',evidence:'UAT_INSPECTION'};
 await assert.rejects(client.changeReturn(id,org,{...row,state:'INSPECTED'},restock,'stable-key'),{kind:'invalid'});
 await assert.rejects(client.changeReturn(id,null,row,restock,'stable-key'),{kind:'invalid'});
 assert.equal((await client.changeReturn(id,org,row,restock,'stable-key')).stockMovementId,org);
 assert.equal(calls[1].path,'/rm/api/v1/tenants/'+id+'/sales/warehouses/'+org+'/returns/'+org+'/quarantine/resolve');
 assert.deepEqual(JSON.parse(calls[1].init.body),{expectedVersion:6,requestKey:'stable-key',action:'RESTOCK',evidence:'UAT_INSPECTION'});
 assert.equal((await client.changeReturn(id,org,row,{...restock,action:'DISPOSE'},'second-key')).stockMovementId,null);
});
test('quarantine restock rejects missing movement and mismatched receipt as unknown outcome',async()=>{
 const row={tenantId:id,returnId:org,orderId:id,warehouseId:org,state:'QUARANTINED',rowVersion:6,reasonCode:'DEFECT',policyVersion:'UAT_1',createdAt:taskFixture.dueAt};
 const {client}=fixture([csrf(),json({returnId:org,resolutionId:id,state:'RESTOCKED',version:7,stockMovementId:null})]);
 await assert.rejects(client.changeReturn(id,org,row,{kind:'resolve',action:'RESTOCK',evidence:'UAT'},'stable-key'),{kind:'unknown-outcome'});
});

test('only typed problem+json price conflict carries reconfirmation code; no automatic retry',async()=>{
 for(const [body,media,code] of [
  [{code:'PRICE_RECONFIRM_REQUIRED'},'application/problem+json','PRICE_RECONFIRM_REQUIRED'],
  [{code:'PRICE_RECONFIRM_REQUIRED'},'application/json',null],
  [{code:'OTHER_CONFLICT'},'application/problem+json',null]]){
  const {client,calls}=fixture([csrf(),new Response(JSON.stringify(body),{status:409,headers:{'content-type':media}})]);
  await assert.rejects(client.createManualOrder(id,id,org,3,{offerId:org,quantity:2,expectedOfferVersion:4},'stable-key'),{kind:'conflict',status:409,code});
  assert.equal(calls.length,2);
 }
});

test('buyer price quote validates identity, lifecycle, monotonic version and consent amount',async()=>{
 const {buyerQuoteDecision,buyerQuoteTotal}=await import('../src/buyerPrice.ts');
 const card={publicRef:'r'.repeat(32),storeSlug:'shop',sku:'SKU',title:'Offer',unitPrice:125.5,currency:'KZT',itemKind:'PRODUCT',checkoutAllowed:true,offerRowVersion:1};
 assert.equal(buyerQuoteDecision(card,{...card}),'same');
 assert.equal(buyerQuoteDecision(card,{...card,unitPrice:130,offerRowVersion:2}),'changed');
 assert.equal(buyerQuoteDecision(card,{...card,offerRowVersion:2}),'changed');
 for(const other of [null,{...card,offerRowVersion:0},{...card,sku:'OTHER'},{...card,publicRef:'x'.repeat(32)},{...card,checkoutAllowed:false},{...card,itemKind:'SERVICE'}])assert.equal(buyerQuoteDecision(card,other),'unavailable');
 assert.equal(buyerQuoteTotal(125.5,2),'251');assert.equal(buyerQuoteTotal(0.1234,3),'0.3702');
});
test('buyer price recovery admits only typed definitive server conflict',async()=>{
 const {buyerPriceConflict}=await import('../src/api/nativeIam.ts');
 for(const [status,body,expected] of [[409,{code:'PRICE_RECONFIRM_REQUIRED'},true],[409,{code:'OTHER_CONFLICT'},false],[500,{code:'PRICE_RECONFIRM_REQUIRED'},false]]){
   const {client,calls}=fixture([csrf(),new Response(JSON.stringify(body),{status,headers:{'content-type':'application/problem+json'}})]);
   await assert.rejects(client.checkoutBuyer('r'.repeat(32),2,1,125.5,'stable-key'),err=>buyerPriceConflict(err)===expected);
   assert.equal(calls.length,2);
 }
});


test('commercial context typed absence is distinct from generic 404 and CAS preserves offer version',async()=>{
 const context={id,offerId:org,revision:1,unitCode:'PCS',taxBasis:'NONE',approvedBy:id,approvedAt:taskFixture.dueAt};
 const offer={tenantId:id,id:org,catalogItemId:id,title:'Offer',unitPrice:125.5,currency:'KZT',state:'PUBLISHED',rowVersion:3};
 const {client,calls}=fixture([new Response(JSON.stringify({code:'COMMERCIAL_CONTEXT_NOT_CONFIGURED'}),{status:404,headers:{'content-type':'application/problem+json'}}),json({},404),csrf(),json(context),json(context),csrf(),json(context)]);
 assert.equal(await client.offerCommercialContext(id,org),null);
 await assert.rejects(client.offerCommercialContext(id,org),{kind:'not-found'});
 assert.deepEqual(await client.confirmCommercialContext(id,offer,null,'PCS','NONE'),context);
 assert.equal(calls[3].init.method,'PUT');assert.deepEqual(JSON.parse(calls[3].init.body),{expectedOfferVersion:3,expectedContextRevision:0,unitCode:'PCS',taxBasis:'NONE'});
 assert.deepEqual(await client.offerCommercialContext(id,org),context);
 assert.deepEqual(await client.confirmCommercialContext(id,offer,context,'PCS','NONE'),context);
 assert.equal(JSON.parse(calls[6].init.body).expectedContextRevision,1);
});

test('QR reprint is read-only and rejects revoked or mismatched references',async()=>{
 const q={offerId:org,publicRef:'a'.repeat(32),generation:2,state:'ACTIVE',rowVersion:0,issuedAt:taskFixture.dueAt};
 const {client,calls}=fixture([json(q),json({...q,state:'REVOKED'}),json({...q,offerId:id})]);
 assert.deepEqual(await client.reprintOfferQr(id,org),q);assert.equal(calls[0].init.method,'GET');assert.equal(calls[0].path,'/rm/api/v1/tenants/'+id+'/storefront/offers/'+org+'/qr');
 await assert.rejects(client.reprintOfferQr(id,org),{kind:'invalid-response'});await assert.rejects(client.reprintOfferQr(id,org),{kind:'invalid-response'});
});
test('printable QR encodes canonical qualification URL with independent standard matrix and quiet zone',async()=>{
 const {printableOfferQr,qualificationOfferUrl}=await import('../src/printableQr.ts');
 const {createHash}=await import('node:crypto');
 const {readFile}=await import('node:fs/promises');
 const source=await readFile(new URL('../src/vendor/qrcode-generator.mjs',import.meta.url));
 const license=await readFile(new URL('../src/vendor/LICENSE-qrcode-generator.txt',import.meta.url));
 const gitBlob=bytes=>createHash('sha1').update('blob '+bytes.length+'\0').update(bytes).digest('hex');
 assert.equal(gitBlob(source),'444522524987df3a4e37c2a5150dc5c8a052bd44');
 assert.equal(gitBlob(license),'150770c0fc2994865ccdbef6662735cc083e780d');
 const ref='A'.repeat(32),location=new URL('https://localhost:8443/rm/app/#iam-qualification');
 const q=printableOfferQr(location,ref);
 assert.equal(q.url,'https://localhost:8443/rm/app/#public-offer/'+ref);
 assert.equal(q.count,37);assert.equal(q.size,45);assert.equal(q.bits.length,37*37);
 // Independently generated Python qrcode, byte mode, ECC M, masks 0..7.
 const expected=['96bf9d0b46e8a9e1cea84a216efb646021ae50658ec4e7c1facce1ab8ce1193a','b0d7268d6218db220cfc43c56ef404eeb6f25b4af0ca795a3227bf494ba8d644','c71e27b111df13d11854b091a33046b5351900db223067cb446767ff2b5026df','ba186cf32aca75d7d0269720bdbaa7872cfba9453fc469e73d7805b631c9779a','256673a05c3b227bd1481f4d27a64029eae3849023303935172f372f1b2f54ff','9e3e6c48f376c29340d4ef2948aa31e993ed72f82f53d8da47982c152819b881','18d96906d586ebac819313547e9520a2cb43beb483e361df86bc7513f715339e','4756285ec252febbd4a1f69d1e97064ebf8d16bcfde593b486f7707e0bc5232a'];
 assert.ok(expected.includes(createHash('sha256').update(q.bits).digest('hex')));
 assert.match(q.svg,/QUALIFICATION ONLY/);assert.match(q.svg,/viewBox="0 0 45 50"/);assert.ok(!q.svg.includes('<script'));
 for(const bad of ['http://localhost/rm/app/#iam-qualification','https://rm.example.test/rm/app/#iam-qualification','https://localhost/rm/app/#other','https://user@localhost/rm/app/#iam-qualification'])assert.throws(()=>qualificationOfferUrl(new URL(bad),ref));
 assert.throws(()=>qualificationOfferUrl(location,'../bad'));
});
