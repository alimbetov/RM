import type { Tenant, TenantDraft, Invitation, MemberPage, FunctionalRole, RoleAssignment, EffectiveAccess, EmployeeAccess, RoleCommand, CustomerSummary, Company, CustomerFilter, ContactRow, HistoryRow, Interaction, InteractionKind, TaskLink, CatalogKind, CatalogItem, CatalogFilter, CatalogDetails, CatalogGroup, CatalogPrice, CatalogDraft, CatalogChange, CatalogEvent, Storefront, StoreOffer, OfferQr, CommercialContext, TaxBasis, KatoRegion, ContractRow, ContractChange, StockPosition, Receipt, OrderSummary, OrderDetail, OrderState, OrderEvent, Reservation, PickingQueueRow, PickProgress, PickCommand, PickupPreview, PickupReceipt, ReturnSummary, StaffReturnDetail, ReturnCommand, ReturnResult, NativeTask, TaskState, TaskTitle, TaskMove, ShareCode, Warehouse, WarehouseScope, IamPage, IdentityProof, IamFailureKind, createNativeIamCandidate } from '../api/nativeIam';
export type SessionApi = Pick<ReturnType<typeof createNativeIamCandidate>, 'login'|'logout'|'tenants'|'selectTenant'|'createTenant'|'register'|'verifyRegistration'|'requestPasswordReset'|'confirmPasswordReset'|'invitations'|'inviteMember'|'acceptInvitation'|'members'|'roles'|'roleAssignments'|'rolePermissions'|'myAccess'|'employeeAccess'|'roleCommand'|'issueShareCode'|'revokeShareCode'|'redeemShareCode'|'warehouses'|'warehouseStaff'|'memberScopes'|'changeWarehouseScope'|'customers'|'company'|'saveCompany'|'myUserId'|'tasks'|'task'|'createOwnTask'|'moveTask'|'customer'|'savePerson'|'customerHistory'|'customerLifecycle'|'customerStatus'|'contacts'|'saveContact'|'contactLifecycle'|'interactions'|'recordInteraction'|'createFollowup'|'taskLink'|'taskHistory'|'managerTasks'|'managerTask'|'rescheduleTask'|'reportingLine'|'createAssignedTask'|'katoRegions'|'saveCustomerRegion'|'contracts'|'createContract'|'contract'|'taskQueue'|'catalog'|'catalogDetail'|'catalogPrices'|'catalogGroups'|'createCatalog'|'createRootGroup'|'catalogGroup'|'addCatalogPrice'|'catalogHistory'|'changeCatalog'|'assignCatalogGroup'|'storefronts'|'createStorefront'|'changeStorefront'|'storeOffers'|'storeOffer'|'createStoreOffer'|'changeStoreOffer'|'offerQrStatus'|'reprintOfferQr'|'changeOfferQr'|'offerCommercialContext'|'confirmCommercialContext'|'changeContract'|'stock'|'stockPosition'|'receipts'|'receipt'|'receiveStock'|'orders'|'order'|'orderEvents'|'createManualOrder'|'orderReservations'|'changeOrder'|'pickingQueue'|'pickingProgress'|'changePicking'|'previewPickup'|'completePickup'|'staffReturns'|'staffReturn'|'changeReturn'>;
export type SessionPhase = 'idle'|'checking'|'anonymous'|'ready'|'selected'|'working'|'error';
export type IdentityAction = 'register'|'verifyRegistration'|'requestPasswordReset'|'confirmPasswordReset';
export type IdentityResult = 'request-accepted'|'registration-confirmed'|'reset-confirmed';
export type AdminResult = 'invitation-issued'|'invitation-accepted'|'code-redeemed'|'code-revoked';
type Administration = Readonly<{inbox:readonly Readonly<Invitation>[]|null;members:Readonly<Omit<MemberPage,'items'>&{items:readonly Readonly<MemberPage['items'][number]>[]}>|null;result:AdminResult|null}>;
const emptyAdmin:Administration=Object.freeze({inbox:null,members:null,result:null});
function adminSnapshot(inbox:Invitation[]|null=null,members:MemberPage|null=null,result:AdminResult|null=null):Administration{
  return Object.freeze({inbox:inbox&&Object.freeze(inbox.map(i=>Object.freeze({...i}))),members:members&&Object.freeze({...members,items:Object.freeze(members.items.map(m=>Object.freeze({...m})))}),result});
}
type RbacSnapshot = Readonly<{roles:readonly Readonly<FunctionalRole>[];assignments:readonly Readonly<RoleAssignment>[];members:Administration['members'];my:Readonly<EffectiveAccess>|null;employee:Readonly<EmployeeAccess>|null;roleId:string|null;grants:readonly string[];result:boolean}>;
function freezeAccess(a:EffectiveAccess):Readonly<EffectiveAccess>{return Object.freeze({...a,functionalRoles:Object.freeze([...a.functionalRoles]) as unknown as string[],permissions:Object.freeze([...a.permissions]) as unknown as string[]});}
function rbacSnapshot(roles:FunctionalRole[],assignments:RoleAssignment[],members:MemberPage|null,my:EffectiveAccess|null,roleId:string|null,grants:string[],employee:EmployeeAccess|null,result=false):RbacSnapshot{
  return Object.freeze({roles:Object.freeze(roles.map(r=>Object.freeze({...r}))),assignments:Object.freeze(assignments.map(a=>Object.freeze({...a}))),members:adminSnapshot(null,members).members,my:my&&freezeAccess(my),roleId,grants:Object.freeze([...grants]),employee:employee&&Object.freeze({...employee,effective:employee.effective&&freezeAccess(employee.effective)}),result});
}
type ReadPage<T> = Readonly<Omit<IamPage<T>,'items'>&{items:readonly Readonly<T>[]}>;
function freezePage<T extends object>(p:IamPage<T>):ReadPage<T>{return Object.freeze({...p,items:Object.freeze(p.items.map(x=>Object.freeze({...x})))});}
type WarehouseView=Readonly<{locations:ReadPage<Warehouse>;members:ReadPage<MemberPage['items'][number]>;warehouseId:string|null;staff:ReadPage<WarehouseScope>|null;userId:string|null;scopes:ReadPage<WarehouseScope>|null;confirmed:boolean}>;
type CrmView=Readonly<{kind:'crm';permissions:readonly string[];list:ReadPage<CustomerSummary>;filter:Readonly<CustomerFilter>;detail:Readonly<Company>|null;history:readonly Readonly<HistoryRow>[];contacts:ReadPage<ContactRow>|null;interactions:ReadPage<Interaction>|null;followupId:string|null;regions:readonly Readonly<KatoRegion>[];contracts:ReadPage<ContractRow>|null;contractAsOf:string|null;confirmed:boolean}>;
type TaskView=Readonly<{kind:'tasks';permissions:readonly string[];items:readonly Readonly<NativeTask>[];offset:number;filter:TaskState|undefined;detail:Readonly<NativeTask>|null;userId:string|null;manager:boolean;history:readonly Readonly<HistoryRow>[];link:Readonly<TaskLink>|null;recipients:readonly string[];recipientPage:number;recipientPages:number;queue:boolean;nextAfterId:string|null;linkUnavailable:boolean;confirmed:boolean}>;
type StoreView=Readonly<{printQr?:Readonly<OfferQr>;context?:Readonly<CommercialContext>|null;store:Readonly<Storefront>|null;offers:ReadPage<StoreOffer>;offer:Readonly<StoreOffer>|null;qr:Readonly<OfferQr>|null}>;
type CatalogView=Readonly<{kind:'catalog';permissions:readonly string[];list:ReadPage<CatalogItem>;filter:Readonly<CatalogFilter>;detail:Readonly<CatalogDetails>|null;prices:ReadPage<CatalogPrice>|null;groups:ReadPage<CatalogGroup>|null;groupKind:CatalogKind;asOf:string;history:readonly Readonly<CatalogEvent>[];store:StoreView|null;confirmed:boolean}>;
type InventoryView=Readonly<{kind:'inventory';permissions:readonly string[];list:ReadPage<StockPosition>;availableOnly:boolean;detail:Readonly<StockPosition>|null;receipts:ReadPage<Receipt>|null;receipt:Readonly<Receipt>|null;warehouses:ReadPage<Warehouse>|null;products:ReadPage<CatalogItem>|null;eligibleLocations:readonly string[];confirmed:boolean}>;
type ManualContact=Readonly<{id:string;name:string|null;rowVersion:number}>;
type CartLine=Readonly<{offer:Readonly<StoreOffer>;quantity:number}>;
type PickerCandidates=Readonly<{page:number;totalPages:number;ids:readonly string[]}>;
type PriceReconfirmation=Readonly<{contactId:string;contactVersion:number;previous:readonly CartLine[];current:readonly CartLine[]}>;
type ManualSelector=Readonly<{reconfirmation?:PriceReconfirmation;cart:readonly CartLine[];customers:ReadPage<CustomerSummary>;products:ReadPage<CatalogItem>;customerId:string|null;itemId:string|null;contacts:ReadPage<ManualContact>|null;offers:ReadPage<StoreOffer>|null}>;
type SalesWarehouse=Readonly<{rows:ReadPage<Warehouse>;eligible:readonly string[]}>;
type SalesView=Readonly<{kind:'sales';permissions:readonly string[];list:ReadPage<OrderSummary>;status:OrderState|undefined;detail:Readonly<OrderDetail>|null;events:readonly Readonly<OrderEvent>[];eventPage:number;manual:ManualSelector|null;warehouses:SalesWarehouse|null;reservations:readonly Readonly<Reservation>[]|null;queue:readonly Readonly<PickingQueueRow>[]|null;queueWarehouse:string|null;queuePage:number;picking:Readonly<{orderId:string;warehouseId:string;actorId:string;progress:PickProgress;recipients?:PickerCandidates}>|null;pickup:Readonly<PickupPreview>|null;handover:Readonly<PickupReceipt>|null;confirmed:boolean}>;
type ReturnView=Readonly<{kind:'returns';permissions:readonly string[];mode:'seller'|'warehouse';page:number;filter:string|undefined;items:readonly Readonly<ReturnSummary>[];detail:Readonly<StaffReturnDetail>|null;warehouses:SalesWarehouse|null;warehouseId:string|null;result:Readonly<ReturnResult>|null}>;
type BusinessView=CrmView|TaskView|CatalogView|InventoryView|SalesView|ReturnView;
export type SessionSnapshot = Readonly<{phase:SessionPhase;tenants:readonly Readonly<Tenant>[];selected:Readonly<Tenant>|null;failure:IamFailureKind|null;epoch:number;busy:boolean;creationPending:boolean;identityResult:IdentityResult|null;admin:Administration;rbac:RbacSnapshot|null;share:Readonly<ShareCode & {tenantId:string}>|null;warehouse:WarehouseView|null;business:BusinessView|null;businessWriteHold:boolean}>;
const failures = new Set<string>(['invalid','unauthenticated','denied','not-found','conflict','rate-limit','unavailable','unknown-outcome','invalid-response']);
function failureOf(e:unknown):IamFailureKind {
  if(e instanceof Error && e.name==='IamFailure' && 'kind' in e && typeof e.kind==='string' && failures.has(e.kind))return e.kind as IamFailureKind;
  return 'unavailable';
}
export function qualificationEnabled(location:URL,flag:unknown,dev:boolean):boolean {
  return flag==='true' && !dev && location.protocol==='https:' && ['localhost','127.0.0.1','[::1]'].includes(location.hostname) && !location.username && !location.password && (location.pathname.endsWith('/app/')||location.pathname.endsWith('/app/index.html')) && location.hash==='#iam-qualification';
}
export function createSessionCoordinator(api:SessionApi) {
  let epoch=0, pending=false, read:AbortController|null=null;
  let creation:{tenantId:string;displayName:string;organizationId?:string}|null=null;
  // Memory-only ambiguity fence. No automatic command replay or new key after an unresolved outcome.
  const businessUnknown=new Set<string>();
  const listeners=new Set<()=>void>();
  let state:SessionSnapshot=Object.freeze({phase:'idle',tenants:Object.freeze([]),selected:null,failure:null,epoch,busy:false,creationPending:false,identityResult:null,admin:emptyAdmin,rbac:null,share:null,warehouse:null,business:null,businessWriteHold:false});
  function publish(phase:SessionPhase,tenants:readonly Tenant[]=[],selected:Tenant|null=null,failure:IamFailureKind|null=null,identityResult:IdentityResult|null=null,admin:Administration=emptyAdmin,rbac:RbacSnapshot|null=null,share:SessionSnapshot['share']=null,warehouse:WarehouseView|null=null,business:BusinessView|null=null) {
    state=Object.freeze({phase,tenants:Object.freeze(tenants.map(t=>Object.freeze({...t}))),selected:selected?Object.freeze({...selected}):null,failure,epoch,busy:pending,creationPending:creation!==null,identityResult,admin,rbac,share,warehouse,business,businessWriteHold:selected!==null&&businessUnknown.has(selected.tenantId)});
    listeners.forEach(listener=>listener());
  }
  function clear(phase:SessionPhase){epoch++;read?.abort();read=null;publish(phase);return epoch;}
  function rejected(e:unknown,token:number){if(token!==epoch)return;const kind=failureOf(e);publish(kind==='unauthenticated'?'anonymous':'error',[],null,kind);}
  async function mutate(work:(token:number)=>Promise<void>):Promise<void>{
    if(pending)return;
    pending=true;const token=clear('working');
    try{await work(token);}catch(e){rejected(e,token);}finally{pending=false;if(state.busy){state=Object.freeze({...state,busy:false});listeners.forEach(l=>l());}}
  }
  // Read-only reconciliation: absence is not proof that a lost POST failed.
  function publishList(list:Tenant[]) {
    if(creation){
      const match=list.find(t=>t.tenantId===creation?.tenantId&&t.membershipRole==='OWNER'&&
        t.displayName===creation?.displayName&&(!creation?.organizationId||t.organizationId===creation.organizationId));
      if(!match){publish('ready',list,null,'unknown-outcome');return;}
      creation=null;
    }
    publish('ready',list);
  }
  async function refresh():Promise<void>{
    if(pending)return;
    const token=clear('checking');const controller=new AbortController();read=controller;
    try{const list=await api.tenants(controller.signal);if(token===epoch)publishList(list);}
    catch(e){rejected(e,token);}finally{if(read===controller)read=null;}
  }
  async function scopedRbac(expected:Readonly<Tenant>,work:(tenantId:string,token:number)=>Promise<RbacSnapshot>){
    await mutate(async token=>{
      const before=await api.tenants();if(token!==epoch)return;
      if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId)){publish('error',[],null,'denied');return;}
      const view=await work(expected.tenantId,token);if(token!==epoch)return;
      const after=await api.tenants();if(token!==epoch)return;
      const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced);
      if(!current){publish('error',[],null,'denied');return;}
      publish('selected',after,current,null,null,emptyAdmin,view);
    });
  }
  async function readRbac(tenantId:string,token:number,roleId:string|null,userId:string|null,page:number,result=false):Promise<RbacSnapshot>{
    const stale=()=>rbacSnapshot([],[],null,null,null,[],null);
    const my=await api.myAccess(tenantId);if(token!==epoch)return stale();
    // Permission projection is for display only; every server endpoint reauthorizes.
    if(!my.permissions.includes('TENANT_RBAC_MANAGE'))return rbacSnapshot([],[],null,my,null,[],null);
    const roles=await api.roles(tenantId);if(token!==epoch)return stale();
    const assignments=await api.roleAssignments(tenantId);if(token!==epoch)return stale();
    const members=await api.members(tenantId,page);if(token!==epoch)return stale();
    const selected=roles.some(r=>r.id===roleId)?roleId:null;
    const grants=selected?await api.rolePermissions(tenantId,selected):[];if(token!==epoch)return stale();
    const employee=userId&&members.items.some(m=>m.userId===userId)?await api.employeeAccess(tenantId,userId):null;
    return rbacSnapshot(roles,assignments,members,my,selected,grants,employee,result);
  }
  async function scopedWarehouse(expected:Readonly<Tenant>,work:(tenantId:string,token:number)=>Promise<WarehouseView|null>){
    await mutate(async token=>{
      const before=await api.tenants();if(token!==epoch)return;
      if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId)){publish('error',[],null,'denied');return;}
      const my=await api.myAccess(expected.tenantId);if(token!==epoch)return;
      if(!my.permissions.includes('TENANT_RBAC_MANAGE')||!my.permissions.includes('ORGANIZATION_LOCATION_READ')){publish('error',[],null,'denied');return;}
      const view=await work(expected.tenantId,token);if(token!==epoch)return;
      const after=await api.tenants();if(token!==epoch)return;
      const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced);
      if(!current||!view){publish('error',[],null,'denied');return;}
      publish('selected',after,current,null,null,emptyAdmin,null,null,view);
    });
  }
  async function readWarehouse(tenantId:string,token:number,locationPage:number,memberPage:number,warehouseId:string|null,userId:string|null,staffPage=0,scopePage=0,confirmed=false):Promise<WarehouseView|null>{
    const locations=await api.warehouses(tenantId,locationPage);if(token!==epoch)return null;
    const members=await api.members(tenantId,memberPage);if(token!==epoch)return null;
    const w=locations.items.some(x=>x.id===warehouseId)?warehouseId:null;
    const u=members.items.some(x=>x.userId===userId)?userId:null;
    const staff=w?await api.warehouseStaff(tenantId,w,staffPage):null;if(token!==epoch)return null;
    const scopes=u?await api.memberScopes(tenantId,u,scopePage):null;if(token!==epoch)return null;
    return Object.freeze({locations:freezePage(locations),members:freezePage(members),warehouseId:w,staff:staff&&freezePage(staff),userId:u,scopes:scopes&&freezePage(scopes),confirmed});
  }
  async function scopedBusiness(expected:Readonly<Tenant>,permission:'CRM_READ'|'TASK_READ'|'CATALOG_READ'|'INVENTORY_STOCK_READ'|'SALES_ORDER_READ'|'SALES_RETURN_REVIEW',work:(tenantId:string,token:number,access:EffectiveAccess)=>Promise<BusinessView|null>){
    await mutate(async token=>{
      const before=await api.tenants();if(token!==epoch)return;
      if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const access=await api.myAccess(expected.tenantId);if(token!==epoch)return;
      if(!access.permissions.includes(permission))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const view=await work(expected.tenantId,token,access);if(token!==epoch||!view)return;
      const latest=await api.myAccess(expected.tenantId);if(token!==epoch)return;
      const after=await api.tenants();if(token!==epoch)return;
      const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced);
      if(!current||!latest.permissions.includes(permission)||(view.kind==='crm'&&(view.detail?.type==='PERSON'||view.contacts!==null)&&!latest.permissions.includes('CRM_PII_READ'))||(view.kind==='tasks'&&view.manager&&!latest.permissions.includes('TASK_MANAGE'))||(view.kind==='catalog'&&view.store!==null&&!latest.permissions.includes('STOREFRONT_OFFER_MANAGE'))||(view.kind==='inventory'&&view.warehouses!==null&&!['ORGANIZATION_LOCATION_READ','CATALOG_READ','TENANT_RBAC_MANAGE','INVENTORY_RECEIVE'].every(p=>latest.permissions.includes(p)))||(view.kind==='returns'&&view.mode==='warehouse'&&!warehousePermissions.every(p=>latest.permissions.includes(p)))||(view.kind==='sales'&&((view.manual!==null&&!manualPermissions.every(p=>latest.permissions.includes(p)))||(view.warehouses!==null&&!warehousePermissions.every(p=>latest.permissions.includes(p)))||(view.picking?.recipients!==undefined&&!['TENANT_RBAC_MANAGE','SALES_ORDER_CANCEL','INVENTORY_RELEASE'].every(p=>latest.permissions.includes(p)))||(view.reservations!==null&&!latest.permissions.includes('INVENTORY_STOCK_READ')))))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      publish('selected',after,current,null,null,emptyAdmin,null,null,null,Object.freeze({...view,permissions:Object.freeze([...latest.permissions])}));
    });
  }
  async function readCrm(tenantId:string,token:number,access:EffectiveAccess,page:number,filter:CustomerFilter,detailId:string|null,confirmed=false,detailType:'COMPANY'|'PERSON'='COMPANY',contactPage=0,interactionPage=0,followupId:string|null=null,regions:readonly Readonly<KatoRegion>[]=[],contractPage:number|null=null,contractAsOf:string|null=null):Promise<CrmView|null>{
    const list=await api.customers(tenantId,page,filter);if(token!==epoch)return null;
    const summary=list.items.find(x=>x.id===detailId);
    const type=summary?.type??detailType;
    if(detailId&&type==='PERSON'&&!access.permissions.includes('CRM_PII_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
    const detail=detailId?(type==='PERSON'?await api.customer(tenantId,detailId,'PERSON'):await api.company(tenantId,detailId)):null;if(token!==epoch)return null;
    const history=detail?await api.customerHistory(tenantId,detail.id):[];if(token!==epoch)return null;
    const contacts=detail&&access.permissions.includes('CRM_PII_READ')?await api.contacts(tenantId,detail.id,contactPage):null;if(token!==epoch)return null;
    const interactions=detail?await api.interactions(tenantId,detail.id,interactionPage):null;if(token!==epoch)return null;
    const contracts=detail&&contractPage!==null&&contractAsOf?await api.contracts(tenantId,detail.id,contractAsOf,contractPage):null;if(token!==epoch)return null;
    return Object.freeze({kind:'crm',permissions:Object.freeze([...access.permissions]),list:freezePage(list),filter:Object.freeze({...filter}),detail:detail&&Object.freeze({...detail}),history:Object.freeze(history.map(h=>Object.freeze({...h}))),contacts:contacts&&freezePage(contacts),interactions:interactions&&freezePage(interactions),followupId,regions:Object.freeze(regions.map(r=>Object.freeze({...r}))),contracts:contracts&&freezePage(contracts),contractAsOf,confirmed});
  }
  async function readTasks(tenantId:string,token:number,access:EffectiveAccess,offset:number,filter:TaskState|undefined,detailId:string|null,confirmed=false,manager=false,recipientPage:number|null=null,queue=false,after:string|null=null,loadLink=false):Promise<TaskView|null>{
    if(manager&&!access.permissions.includes('TASK_MANAGE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
    const queuePage=queue?await api.taskQueue(tenantId,after):null;if(token!==epoch)return null;
    const items=queuePage?queuePage.items:manager?await api.managerTasks(tenantId,offset,filter):await api.tasks(tenantId,offset,filter);if(token!==epoch)return null;
    let userId:string|null=null;
    if(access.permissions.includes('TASK_EXECUTE')||access.permissions.includes('TASK_MANAGE')){
      try{userId=await api.myUserId();}catch(e){if(failureOf(e)!=='not-found')throw e;}
      if(token!==epoch)return null;
    }
    const detail=detailId?(manager?await api.managerTask(tenantId,detailId):await api.task(tenantId,detailId)):null;if(token!==epoch)return null;
    const history=detail?await api.taskHistory(tenantId,detail.id,manager):[];if(token!==epoch)return null;
    let link:TaskLink|null=null,linkUnavailable=false;
    if(loadLink&&detail&&!manager&&access.permissions.includes('CRM_READ')){try{link=await api.taskLink(tenantId,detail.id);}catch(e){if(!['invalid','not-found'].includes(failureOf(e)))throw e;linkUnavailable=true;}}if(token!==epoch)return null;
    const recipients:string[]=[];let recipientPages=0;
    if(recipientPage!==null&&userId&&access.permissions.includes('TENANT_RBAC_MANAGE')&&access.permissions.includes('TASK_MANAGE')){
      const page=await api.members(tenantId,recipientPage);if(token!==epoch)return null;recipientPages=page.totalPages;
      for(const m of page.items){
        if(m.status!=='ACTIVE'||m.userId===userId)continue;
        const line=await api.reportingLine(tenantId,m.userId);if(token!==epoch)return null;
        if(line!==userId)continue;
        const effective=await api.employeeAccess(tenantId,m.userId);if(token!==epoch)return null;
        if(effective.eligible&&effective.effective?.permissions.includes('TASK_EXECUTE'))recipients.push(m.userId);
      }
    }
    return Object.freeze({kind:'tasks',permissions:Object.freeze([...access.permissions]),items:Object.freeze(items.map(t=>Object.freeze({...t}))),offset,filter,detail:detail&&Object.freeze({...detail}),userId,manager,history:Object.freeze(history.map(h=>Object.freeze({...h}))),link:link&&Object.freeze({...link}),recipients:Object.freeze(recipients),recipientPage:recipientPage??0,recipientPages,queue,nextAfterId:queuePage?.nextAfterId??null,linkUnavailable,confirmed});
  }
  async function readCatalog(t:string,k:number,a:EffectiveAccess,page=0,filter:CatalogFilter={},id:string|null=null,groupKind:CatalogKind='PRODUCT',groupPage:number|null=null,pricePage=0,confirmed=false,storePage:number|null=null,offerId:string|null=null):Promise<CatalogView|null>{
    const list=await api.catalog(t,page,filter);if(k!==epoch)return null;
    const asOf=new Date().toISOString();
    const detail=id?await api.catalogDetail(t,id,asOf):null;if(k!==epoch)return null;
    const prices=detail?await api.catalogPrices(t,detail.item.id,pricePage):null;if(k!==epoch)return null;
    const groups=groupPage!==null?await api.catalogGroups(t,groupKind,groupPage):null;if(k!==epoch)return null;
    const history=detail?await api.catalogHistory(t,detail.item.id):[];if(k!==epoch)return null;
    let store:StoreView|null=null;
    if(detail&&storePage!==null){if(!a.permissions.includes('STOREFRONT_OFFER_MANAGE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const fronts=await api.storefronts(t);if(k!==epoch)return null;const offers=await api.storeOffers(t,detail.item.id,storePage);if(k!==epoch)return null;
      const offer=offerId?await api.storeOffer(t,detail.item.id,offerId):null;if(k!==epoch)return null;
      const qr=offer?await api.offerQrStatus(t,offer.id):null;if(k!==epoch)return null;
      store=Object.freeze({store:fronts[0]?Object.freeze({...fronts[0]}):null,offers:freezePage(offers),offer:offer&&Object.freeze({...offer}),qr:qr&&Object.freeze({...qr})});}
    return Object.freeze({kind:'catalog',permissions:Object.freeze([...a.permissions]),list:freezePage(list),filter:Object.freeze({...filter}),detail:detail&&Object.freeze({...detail,item:Object.freeze({...detail.item}),effectivePrice:detail.effectivePrice&&Object.freeze({...detail.effectivePrice}),groupAssignment:detail.groupAssignment&&Object.freeze({...detail.groupAssignment})}),prices:prices&&freezePage(prices),groups:groups&&freezePage(groups),groupKind,asOf,history:Object.freeze(history.map(h=>Object.freeze({...h}))),store,confirmed});
  }
  async function readInventory(t:string,k:number,a:EffectiveAccess,page=0,availableOnly=false,pair:{locationId:string;itemId:string}|null=null,receiptPage:number|null=null,receiptId:string|null=null,warehousePage:number|null=null,productPage=0,confirmed=false):Promise<InventoryView|null>{
    const list=await api.stock(t,page,availableOnly);if(k!==epoch)return null;
    const detail=pair?await api.stockPosition(t,pair.locationId,pair.itemId):null;if(k!==epoch)return null;
    const receipts=receiptPage!==null?await api.receipts(t,receiptPage):null;if(k!==epoch)return null;
    const receipt=receiptId?await api.receipt(t,receiptId):null;if(k!==epoch)return null;
    let warehouses:IamPage<Warehouse>|null=null,products:IamPage<CatalogItem>|null=null;const eligibleLocations:string[]=[];
    if(warehousePage!==null){
      if(!['ORGANIZATION_LOCATION_READ','CATALOG_READ','TENANT_RBAC_MANAGE','INVENTORY_RECEIVE'].every(p=>a.permissions.includes(p)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const actor=await api.myUserId();if(k!==epoch)return null;
      warehouses=await api.warehouses(t,warehousePage);if(k!==epoch)return null;
      products=await api.catalog(t,productPage,{kind:'PRODUCT',state:'PUBLISHED'});if(k!==epoch)return null;
      const candidates=new Set(warehouses.items.filter(w=>w.status==='ACTIVE').map(w=>w.id));
      for(let p=0;p<100;p++){
        const scopes=await api.memberScopes(t,actor,p);if(k!==epoch)return null;
        for(const s of scopes.items)if(s.userId===actor&&s.state==='ACTIVE'&&s.warehouseStatus==='ACTIVE'&&candidates.has(s.warehouseId)&&!eligibleLocations.includes(s.warehouseId))eligibleLocations.push(s.warehouseId);
        if(p+1>=scopes.totalPages||eligibleLocations.length===candidates.size)break;
      }
    }
    return Object.freeze({kind:'inventory',permissions:Object.freeze([...a.permissions]),list:freezePage(list),availableOnly,detail:detail&&Object.freeze({...detail}),receipts:receipts&&freezePage(receipts),receipt:receipt&&Object.freeze({...receipt}),warehouses:warehouses&&freezePage(warehouses),products:products&&freezePage(products),eligibleLocations:Object.freeze(eligibleLocations),confirmed});
  }
  const manualPermissions=['SALES_ORDER_CREATE','CRM_READ','CRM_PII_READ','CATALOG_READ','STOREFRONT_OFFER_MANAGE'] as const;
  const warehousePermissions=['INVENTORY_STOCK_READ','ORGANIZATION_LOCATION_READ','SALES_ORDER_READ'] as const;
  async function allReservations(t:string,k:number,id:string):Promise<Reservation[]|null>{
    const rows:Reservation[]=[];let expectedTotal:number|null=null;
    for(let p=0;p<100;p++){
      const v=await api.orderReservations(t,id,p);if(k!==epoch)return null;
      if(expectedTotal===null)expectedTotal=v.totalElements;
      if(v.totalElements!==expectedTotal||v.totalPages>100)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
      rows.push(...v.items);
      if(p+1>=v.totalPages){
        if(rows.length!==expectedTotal||new Set(rows.map(r=>r.id)).size!==rows.length)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        return rows;
      }
    }
    throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
  }
  async function salesWarehouses(t:string,k:number,a:EffectiveAccess,page:number):Promise<SalesWarehouse|null>{
    if(!warehousePermissions.every(p=>a.permissions.includes(p)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
    const rows=await api.warehouses(t,page);if(k!==epoch)return null;
    const eligible=new Set<string>(),candidates=new Set(rows.items.filter(x=>x.status==='ACTIVE').map(x=>x.id));
    if(a.permissions.includes('TENANT_RBAC_MANAGE')){
      const actor=await api.myUserId();if(k!==epoch)return null;
      for(let p=0;p<100;p++){
        const scopes=await api.memberScopes(t,actor,p);if(k!==epoch)return null;
        for(const s of scopes.items)if(s.userId===actor&&s.state==='ACTIVE'&&s.warehouseStatus==='ACTIVE'&&candidates.has(s.warehouseId))eligible.add(s.warehouseId);
        if(p+1>=scopes.totalPages||eligible.size===candidates.size)break;
      }
    }else{
      // Ordinary workers have no IAM management read. The existing operational
      // queue enforces both domain permissions and current warehouse assignment,
      // including empty queues. Only a successful live read admits the location.
      for(const warehouse of candidates){
        try{await api.pickingQueue(t,warehouse,0);if(k!==epoch)return null;eligible.add(warehouse);}
        catch(error){if(k!==epoch)return null;if(failureOf(error)!=='denied')throw error;}
      }
    }
    return Object.freeze({rows:freezePage(rows),eligible:Object.freeze([...eligible])});
  }
  async function readSales(t:string,k:number,a:EffectiveAccess,page=0,status?:OrderState,id:string|null=null,eventPage=0,confirmed=false,reservationRead=false):Promise<SalesView|null>{
    const list=await api.orders(t,page,status);if(k!==epoch)return null;
    const detail=id?await api.order(t,id):null;if(k!==epoch)return null;
    const events=detail?await api.orderEvents(t,detail.order.id,eventPage):[];if(k!==epoch)return null;
    if(reservationRead&&!a.permissions.includes('INVENTORY_STOCK_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
    const reservations=detail&&reservationRead?await allReservations(t,k,detail.order.id):null;if(k!==epoch)return null;
    return Object.freeze({kind:'sales',permissions:Object.freeze([...a.permissions]),list:freezePage(list),status,detail:detail&&Object.freeze({order:Object.freeze({...detail.order}),lines:detail.lines.map(l=>Object.freeze({...l}))}),events:Object.freeze(events.map(x=>Object.freeze({...x}))),eventPage,manual:null,warehouses:null,reservations:reservations&&Object.freeze(reservations.map(r=>Object.freeze({...r}))),queue:null,queueWarehouse:null,queuePage:0,picking:null,pickup:null,handover:null,confirmed});
  }
  async function pickerCandidates(t:string,k:number,a:EffectiveAccess,warehouse:string,page:number):Promise<PickerCandidates|null>{
    if(!['TENANT_RBAC_MANAGE','SALES_ORDER_CANCEL','INVENTORY_RELEASE'].every(p=>a.permissions.includes(p)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
    const staff=await api.warehouseStaff(t,warehouse,page);if(k!==epoch)return null;
    const ids:string[]=[];
    for(const scope of staff.items){
      if(scope.state!=='ACTIVE'||scope.warehouseStatus!=='ACTIVE'||scope.warehouseId!==warehouse)continue;
      const access=await api.employeeAccess(t,scope.userId);if(k!==epoch)return null;
      if(access.eligible&&access.membershipStatus==='ACTIVE'&&access.effective&&['SALES_ORDER_CONFIRM','INVENTORY_STOCK_READ'].every(p=>access.effective!.permissions.includes(p)))ids.push(scope.userId);
    }
    return Object.freeze({page:staff.page,totalPages:staff.totalPages,ids:Object.freeze(ids)});
  }
  function freezePicking(progress:PickProgress):PickProgress{
    return Object.freeze({work:Object.freeze({...progress.work}),lines:progress.lines.map(l=>Object.freeze({...l})),incidentOpen:progress.incidentOpen});
  }
  function samePicking(a:PickProgress,b:PickProgress):boolean{
    return a.work.rowVersion===b.work.rowVersion&&a.work.status===b.work.status&&a.work.generation===b.work.generation&&a.work.assignee===b.work.assignee&&a.incidentOpen===b.incidentOpen&&a.lines.length===b.lines.length&&a.lines.every(l=>b.lines.some(x=>x.orderLineId===l.orderLineId&&x.itemId===l.itemId&&x.quantity===l.quantity&&x.sku===l.sku&&x.picked===l.picked&&x.reversePicked===l.reversePicked));
  }
  async function guardedWrite<T>(tenantId:string,work:()=>Promise<T>):Promise<T>{
    if(businessUnknown.has(tenantId))throw Object.assign(new Error('unknown-outcome'),{name:'IamFailure',kind:'unknown-outcome'});
    try{return await work();}catch(e){if(failureOf(e)==='unknown-outcome')businessUnknown.add(tenantId);throw e;}
  }
  function uncertain(tenantId:string):never{businessUnknown.add(tenantId);throw Object.assign(new Error('unknown-outcome'),{name:'IamFailure',kind:'unknown-outcome'});}
  return {
    getSnapshot:()=>state,
    subscribe(listener:()=>void){listeners.add(listener);return ()=>{listeners.delete(listener);};},
    invalidate(){creation=null;clear('idle');},
    refresh,
    async identity(action:IdentityAction,value:string|IdentityProof){
      if(pending||creation||state.phase!=='anonymous')return;
      await mutate(async token=>{
        // An earlier anonymous snapshot is not proof that another tab has not logged in.
        try {
          const list=await api.tenants();
          if(token===epoch)publish('ready',list,null,'conflict');
          return;
        }catch(e){
          if(token!==epoch)return;
          if(failureOf(e)!=='unauthenticated')throw e;
        }
        if(token!==epoch)return;
        try {
          if(action==='register'&&typeof value==='string')await api.register(value);
          else if(action==='requestPasswordReset'&&typeof value==='string')await api.requestPasswordReset(value);
          else if(action==='verifyRegistration'&&typeof value!=='string')await api.verifyRegistration(value);
          else if(action==='confirmPasswordReset'&&typeof value!=='string')await api.confirmPasswordReset(value);
          else {publish('anonymous',[],null,'invalid');return;}
          if(token===epoch)publish('anonymous',[],null,null,action==='verifyRegistration'?'registration-confirmed':action==='confirmPasswordReset'?'reset-confirmed':'request-accepted');
        }catch(e){
          if(token===epoch)publish('anonymous',[],null,failureOf(e));
        }
      });
    },
    async login(email:string,password:string){
      await mutate(async token=>{await api.login(email,password);if(token!==epoch)return;const list=await api.tenants();if(token===epoch)publishList(list);});
    },
    async createEnterprise(details:Omit<TenantDraft,'tenantId'>){
      if(pending||creation||!['ready','selected'].includes(state.phase))return;
      const draft:TenantDraft={tenantId:crypto.randomUUID(),legalName:details.legalName.trim(),displayName:details.displayName.trim(),countryCode:details.countryCode.trim().toUpperCase(),additional:details.additional};
      // Client hints are not eligibility predicates. Re-read before issuing the command.
      await mutate(async token=>{
        const before=await api.tenants();if(token!==epoch)return;
        if(draft.additional!== (before.length>0)){publish('ready',before,null,'conflict');return;}
        creation={tenantId:draft.tenantId,displayName:draft.displayName};
        try{
          const result=await api.createTenant(draft);
          if(token!==epoch)return;
          creation={...creation,organizationId:result.organizationId};
        }catch(e){
          if(token!==epoch)return;
          if(failureOf(e)!=='unknown-outcome'){creation=null;throw e;}
        }
        // Even a successful POST does not grant context or skip the membership read.
        try{const list=await api.tenants();if(token===epoch)publishList(list);}
        catch(e){if(token===epoch)publish('error',[],null,failureOf(e));}
      });
    },
    async loadInvitations(){
      if(pending||creation||!['ready','selected'].includes(state.phase))return;
      await mutate(async token=>{
        const inbox=await api.invitations();if(token!==epoch)return;
        const list=await api.tenants();if(token===epoch)publish('ready',list,null,null,null,adminSnapshot(inbox));
      });
    },
    async acceptInvitation(invitationId:string){
      if(pending||creation||!['ready','selected'].includes(state.phase))return;
      const expected=state.admin.inbox?.find(i=>i.invitationId===invitationId);
      if(!expected)return;
      await mutate(async token=>{
        const inbox=await api.invitations();if(token!==epoch)return;
        const current=inbox.find(i=>i.invitationId===expected.invitationId&&i.tenantId===expected.tenantId&&i.userId===expected.userId&&i.generation===expected.generation&&i.rowVersion===expected.rowVersion);
        if(!current){publish('error',[],null,'conflict');return;}
        await api.acceptInvitation(current);if(token!==epoch)return;
        const list=await api.tenants();if(token!==epoch)return;
        if(!list.some(t=>t.tenantId===current.tenantId)){publish('error',[],null,'unknown-outcome');return;}
        publish('ready',list,null,null,null,adminSnapshot(null,null,'invitation-accepted'));
      });
    },
    async loadMembers(page=0){
      const expected=state.selected;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      await mutate(async token=>{
        const before=await api.tenants();if(token!==epoch)return;
        if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId)){publish('error',[],null,'denied');return;}
        const members=await api.members(expected.tenantId,page);if(token!==epoch)return;
        const after=await api.tenants();if(token!==epoch)return;
        const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId);
        if(!current){publish('error',[],null,'denied');return;}
        publish('selected',after,current,null,null,adminSnapshot(null,members));
      });
    },
    async inviteMember(userId:string){
      const expected=state.selected;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      await mutate(async token=>{
        const before=await api.tenants();if(token!==epoch)return;
        if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId)){publish('error',[],null,'denied');return;}
        await api.inviteMember(expected.tenantId,userId);if(token!==epoch)return;
        const members=await api.members(expected.tenantId,0);if(token!==epoch)return;
        const after=await api.tenants();if(token!==epoch)return;
        const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId);
        if(!current){publish('error',[],null,'denied');return;}
        publish('selected',after,current,null,null,adminSnapshot(null,members,'invitation-issued'));
      });
    },
    async loadRbac(roleId:string|null=null,userId:string|null=null,page=0){
      const expected=state.selected;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      await scopedRbac(expected,(tenantId,token)=>readRbac(tenantId,token,roleId,userId,page));
    },
    async changeRole(command:RoleCommand){
      const expected=state.selected,previous=state.rbac;
      if(pending||creation||state.phase!=='selected'||!expected||!previous?.my?.permissions.includes('TENANT_RBAC_MANAGE'))return;
      const page=previous.members?.page??0;
      if(command.kind!=='create'&&!previous.roles.some(r=>r.id===command.roleId))return;
      if(command.kind==='assignment'&&!previous.members?.items.some(m=>m.userId===command.userId))return;
      await scopedRbac(expected,async(tenantId,token)=>{
        const before=await readRbac(tenantId,token,command.kind==='create'?null:command.roleId,command.kind==='assignment'?command.userId:null,page);
        if(token!==epoch)return before;
        if(!before.my?.permissions.includes('TENANT_RBAC_MANAGE')||(command.kind!=='create'&&!before.roles.some(r=>r.id===command.roleId))||(command.kind==='assignment'&&!before.members?.items.some(m=>m.userId===command.userId)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        await api.roleCommand(tenantId,command);if(token!==epoch)return before;
        const after=await readRbac(tenantId,token,command.kind==='create'?null:command.roleId,command.kind==='assignment'?command.userId:null,page,true);
        if(token!==epoch)return after;
        let confirmed=false;
        if(command.kind==='create')confirmed=after.roles.some(r=>r.code===command.code&&r.displayName===command.displayName.trim()&&r.active);
        else if(command.kind==='active')confirmed=after.roles.some(r=>r.id===command.roleId&&r.active===command.active);
        else if(command.kind==='permission')confirmed=after.roleId===command.roleId&&after.grants.includes(command.permission)===command.grant;
        else if(command.kind==='assignment')confirmed=after.assignments.some(a=>a.roleId===command.roleId&&a.userId===command.userId)===command.grant;
        else {const role=after.roles.find(r=>r.id===command.roleId);confirmed=!!role&&role.active&&!!after.my&&after.my.functionalRoles.includes(role.code)===command.grant;}
        if(!confirmed||!after.my?.permissions.includes('TENANT_RBAC_MANAGE'))throw Object.assign(new Error('unknown-outcome'),{name:'IamFailure',kind:'unknown-outcome'});
        return after;
      });
    },
    hideShareCode(){
      if(state.share){state=Object.freeze({...state,share:null});listeners.forEach(l=>l());}
    },
    async issueShareCode(tenantId:string){
      if(pending||creation||!['ready','selected'].includes(state.phase))return;
      await mutate(async token=>{
        await api.tenants();if(token!==epoch)return;
        const code=await api.issueShareCode(tenantId);if(token!==epoch)return;
        const list=await api.tenants();if(token!==epoch)return;
        if(Date.parse(code.expiresAt)<=Date.now()){publish('ready',list,null,'unknown-outcome');return;}
        publish('ready',list,null,null,null,emptyAdmin,null,Object.freeze({...code,tenantId}));
      });
    },
    async revokeShareCode(){
      if(pending||creation||!['ready','selected'].includes(state.phase))return;
      await mutate(async token=>{
        await api.revokeShareCode();if(token!==epoch)return;
        const list=await api.tenants();if(token===epoch)publish('ready',list,null,null,null,adminSnapshot(null,null,'code-revoked'));
      });
    },
    async redeemShareCode(code:string){
      const expected=state.selected;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      await mutate(async token=>{
        const before=await api.tenants();if(token!==epoch)return;
        if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId)){publish('error',[],null,'denied');return;}
        await api.redeemShareCode(expected.tenantId,code);if(token!==epoch)return;
        const members=await api.members(expected.tenantId,0);if(token!==epoch)return;
        const after=await api.tenants();if(token!==epoch)return;
        const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole);
        if(!current){publish('error',[],null,'denied');return;}
        publish('selected',after,current,null,null,adminSnapshot(null,members,'code-redeemed'));
      });
    },
    async loadWarehouse(locationPage=0,memberPage=0,warehouseId:string|null=null,userId:string|null=null,staffPage=0,scopePage=0){
      const expected=state.selected;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      await scopedWarehouse(expected,(tenantId,token)=>readWarehouse(tenantId,token,locationPage,memberPage,warehouseId,userId,staffPage,scopePage));
    },
    async changeWarehouse(grant:boolean){
      const expected=state.selected,prev=state.warehouse;
      if(pending||creation||state.phase!=='selected'||!expected||!prev?.warehouseId||!prev.userId)return;
      const w=prev.warehouseId,u=prev.userId;
      await scopedWarehouse(expected,async(tenantId,token)=>{
        const before=await readWarehouse(tenantId,token,prev.locations.page,prev.members.page,w,u);
        if(token!==epoch||!before)return before;
        if(before.warehouseId!==w||before.userId!==u||(grant&&(!before.locations.items.some(x=>x.id===w&&x.status==='ACTIVE')||!before.members.items.some(x=>x.userId===u&&x.status==='ACTIVE'))))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        await api.changeWarehouseScope(tenantId,w,u,grant);if(token!==epoch)return null;
        // Positive evidence: seek the exact pair across the member scope pages.
        let match:WarehouseScope|undefined;
        for(let p=0;p<1000;p++){
          const result=await api.memberScopes(tenantId,u,p);if(token!==epoch)return null;
          match=result.items.find(s=>s.warehouseId===w);if(match||p+1>=result.totalPages)break;
        }
        if(!match||match.state!==(grant?'ACTIVE':'REVOKED'))throw Object.assign(new Error('unknown-outcome'),{name:'IamFailure',kind:'unknown-outcome'});
        return readWarehouse(tenantId,token,prev.locations.page,prev.members.page,w,u,0,0,true);
      });
    },
    async loadCrm(page=0,filter:CustomerFilter={},detailId:string|null=null,contactPage=0,interactionPage=0){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      const row=previous?.kind==='crm'?previous.list.items.find(c=>c.id===detailId&&c.status==='ACTIVE'):null;
      const type=row?.type??(previous?.kind==='crm'&&previous.detail?.id===detailId?previous.detail.type:undefined);
      if(detailId&&!type)return;
      await scopedBusiness(expected,'CRM_READ',(tenantId,token,access)=>readCrm(tenantId,token,access,page,filter,detailId,false,type??'COMPANY',contactPage,interactionPage));
    },
    async saveCompany(name:string,edit=false){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected||previous?.kind!=='crm'||businessUnknown.has(expected.tenantId)||(edit&&previous.detail?.type!=='COMPANY'))return;
      const old=edit?previous.detail:null;
      await scopedBusiness(expected,'CRM_READ',async(tenantId,token,access)=>{
        if(!access.permissions.includes('CRM_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        if(old){const fresh=await api.company(tenantId,old.id);if(token!==epoch)return null;if(fresh.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});}
        const saved=await guardedWrite(tenantId,()=>api.saveCompany(tenantId,name,old));if(token!==epoch){businessUnknown.add(tenantId);return null;}
        try{
          const view=await readCrm(tenantId,token,access,0,{},saved.id,true);
          if(!view||!view.detail||view.detail.rowVersion!==saved.rowVersion||view.detail.name!==saved.name)uncertain(tenantId);
          return view;
        }catch{uncertain(tenantId);}
      });
    },
    async loadTasks(offset=0,filter?:TaskState,detailId:string|null=null,manager=false,recipientPage:number|null=null,queue=false,after:string|null=null,loadLink=false){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      if(detailId&&(previous?.kind!=='tasks'||!previous.items.some(t=>t.id===detailId)))return;
      await scopedBusiness(expected,'TASK_READ',(tenantId,token,access)=>readTasks(tenantId,token,access,offset,filter,detailId,false,manager,recipientPage,queue,after,loadLink));
    },
    async createOwnTask(title:TaskTitle,dueAt:string){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected||previous?.kind!=='tasks'||!previous.userId||businessUnknown.has(expected.tenantId))return;
      const requestKey=crypto.randomUUID();
      await scopedBusiness(expected,'TASK_READ',async(tenantId,token,access)=>{
        if(!access.permissions.includes('TASK_MANAGE')||!access.permissions.includes('TASK_EXECUTE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(token!==epoch)return null;
        if(actor!==previous.userId)throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(tenantId,()=>api.createOwnTask(tenantId,actor,title,dueAt,requestKey));if(token!==epoch){businessUnknown.add(tenantId);return null;}
        try{const view=await readTasks(tenantId,token,access,0,undefined,saved.id,true);if(!view||!view.detail||view.detail.version!==saved.version||view.detail.state!==saved.state)uncertain(tenantId);return view;}catch{uncertain(tenantId);}
      });
    },
    async moveTask(action:TaskMove){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected||previous?.kind!=='tasks'||!previous.detail||previous.userId!==previous.detail.assigneeUserId||businessUnknown.has(expected.tenantId))return;
      const old=previous.detail,requestKey=crypto.randomUUID();
      await scopedBusiness(expected,'TASK_READ',async(tenantId,token,access)=>{
        if(!access.permissions.includes('TASK_EXECUTE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(token!==epoch)return null;
        const fresh=await api.task(tenantId,old.id);if(token!==epoch)return null;
        if(actor!==fresh.assigneeUserId||actor!==previous.userId)throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        if(fresh.version!==old.version||fresh.state!==old.state)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(tenantId,()=>api.moveTask(tenantId,fresh,action,requestKey));if(token!==epoch){businessUnknown.add(tenantId);return null;}
        try{const view=await readTasks(tenantId,token,access,0,undefined,saved.id,true);if(!view||!view.detail||view.detail.version!==saved.version||view.detail.state!==saved.state)uncertain(tenantId);return view;}catch{uncertain(tenantId);}
      });
    },
    async savePerson(name:string,edit=false){
      const expected=state.selected,prev=state.business;
      if(pending||creation||!expected||prev?.kind!=='crm'||businessUnknown.has(expected.tenantId)||(edit&&prev.detail?.type!=='PERSON'))return;
      const old=edit?prev.detail:null;
      await scopedBusiness(expected,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE')||!a.permissions.includes('CRM_PII_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        if(old){const fresh=await api.customer(t,old.id,'PERSON');if(k!==epoch)return null;if(fresh.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});}
        const saved=await guardedWrite(t,()=>api.savePerson(t,name,old));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCrm(t,k,a,0,{},saved.id,true,'PERSON');if(!v?.detail||v.detail.rowVersion!==saved.rowVersion||v.detail.name!==saved.name)uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async customerLifecycle(id:string,restore:boolean){
      const expected=state.selected,prev=state.business;
      if(pending||creation||!expected||prev?.kind!=='crm'||businessUnknown.has(expected.tenantId))return;
      const row=prev.list.items.find(c=>c.id===id);if(!row)return;
      await scopedBusiness(expected,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        await guardedWrite(t,()=>api.customerLifecycle(t,row,restore));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const status=await api.customerStatus(t,id);if(k!==epoch||status!==(restore?'ACTIVE':'ARCHIVED'))uncertain(t);return await readCrm(t,k,a,prev.list.page,prev.filter,null,true);}catch{uncertain(t);}
      });
    },
    async contactCommand(action:'create'|'update'|'archive'|'restore',id:string|null,name='',email:string|null=null,phone:string|null=null){
      const expected=state.selected,prev=state.business;
      if(pending||creation||!expected||prev?.kind!=='crm'||!prev.detail||!prev.contacts||businessUnknown.has(expected.tenantId))return;
      const customer=prev.detail,old=prev.contacts.items.find(c=>c.id===id)??null;if(action!=='create'&&!old)return;
      await scopedBusiness(expected,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_PII_READ')||!a.permissions.includes('CRM_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.customer(t,customer.id,customer.type);if(k!==epoch)return null;
        if(fresh.status!=='ACTIVE')return null;
        let target=id,version=old?old.rowVersion+1:0;
        if(action==='create'||action==='update'){const saved=await guardedWrite(t,()=>api.saveContact(t,customer.id,name,email,phone,old));target=saved.id;version=saved.rowVersion;}
        else if(old)await guardedWrite(t,()=>api.contactLifecycle(t,old,action==='restore'));
        if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          let found=false,at=0;
          for(let p=0;p<100;p++){const rows=await api.contacts(t,customer.id,p);if(k!==epoch)uncertain(t);const match=rows.items.find(c=>c.id===target);
            if(match){found=match.rowVersion===version&&match.status===(action==='archive'?'ARCHIVED':'ACTIVE');at=p;break;}if(p+1>=rows.totalPages)break;}
          if(!found)uncertain(t);
          return await readCrm(t,k,a,prev.list.page,prev.filter,customer.id,true,customer.type,at,prev.interactions?.page??0);
        }catch{uncertain(t);}
      });
    },
    async recordInteraction(kind:InteractionKind){
      const expected=state.selected,prev=state.business;if(pending||creation||!expected||prev?.kind!=='crm'||!prev.detail||businessUnknown.has(expected.tenantId))return;
      const customer=prev.detail,key=crypto.randomUUID();
      await scopedBusiness(expected,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE')||(customer.type==='PERSON'&&!a.permissions.includes('CRM_PII_READ')))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(t,()=>api.recordInteraction(t,customer.id,kind,new Date().toISOString(),key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCrm(t,k,a,prev.list.page,prev.filter,customer.id,true,customer.type);if(!v?.interactions?.items.some(i=>i.id===saved.id&&i.rowVersion===saved.rowVersion))uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async createFollowup(interactionId:string,title:TaskTitle,dueAt:string){
      const expected=state.selected,prev=state.business;if(pending||creation||!expected||prev?.kind!=='crm'||!prev.detail||businessUnknown.has(expected.tenantId))return;
      const customer=prev.detail,interaction=prev.interactions?.items.find(i=>i.id===interactionId&&i.status==='OPEN');if(!interaction)return;
      const key=crypto.randomUUID();
      await scopedBusiness(expected,'CRM_READ',async(t,k,a)=>{
        if(!['TASK_READ','TASK_MANAGE','TASK_EXECUTE'].every(p=>a.permissions.includes(p))||(customer.type==='PERSON'&&!a.permissions.includes('CRM_PII_READ')))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(k!==epoch)return null;
        const saved=await guardedWrite(t,()=>api.createFollowup(t,interaction,actor,title,dueAt,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const task=await api.task(t,saved.id);if(k!==epoch)uncertain(t);const link=await api.taskLink(t,saved.id);if(k!==epoch||task.version!==saved.version||link?.interactionId!==interaction.id)uncertain(t);return await readCrm(t,k,a,prev.list.page,prev.filter,customer.id,true,customer.type,0,prev.interactions?.page??0,saved.id);}catch{uncertain(t);}
      });
    },
    async createAssignedTask(assignee:string,title:TaskTitle,dueAt:string){
      const expected=state.selected,prev=state.business;if(pending||creation||!expected||prev?.kind!=='tasks'||!prev.userId||!prev.recipients.includes(assignee)||businessUnknown.has(expected.tenantId))return;
      const key=crypto.randomUUID();
      await scopedBusiness(expected,'TASK_READ',async(t,k,a)=>{
        if(!a.permissions.includes('TENANT_RBAC_MANAGE')||!a.permissions.includes('TASK_MANAGE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(k!==epoch)return null;
        const line=await api.reportingLine(t,assignee);if(k!==epoch)return null;
        const access=await api.employeeAccess(t,assignee);if(k!==epoch)return null;
        if(actor!==prev.userId||line!==actor||!access.eligible||!access.effective?.permissions.includes('TASK_EXECUTE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(t,()=>api.createAssignedTask(t,actor,assignee,title,dueAt,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readTasks(t,k,a,0,undefined,saved.id,true);if(!v?.detail||v.detail.version!==saved.version||v.detail.assigneeUserId!==assignee)uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async rescheduleTask(dueAt:string){
      const expected=state.selected,prev=state.business;if(pending||creation||!expected||prev?.kind!=='tasks'||!prev.detail||businessUnknown.has(expected.tenantId))return;
      const old=prev.detail,key=crypto.randomUUID();
      await scopedBusiness(expected,'TASK_READ',async(t,k,a)=>{
        if(!a.permissions.includes('TASK_MANAGE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=prev.manager?await api.managerTask(t,old.id):await api.task(t,old.id);if(k!==epoch)return null;
        if(fresh.version!==old.version||fresh.state!==old.state)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.rescheduleTask(t,fresh,dueAt,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readTasks(t,k,a,0,undefined,saved.id,true,prev.manager);if(!v?.detail||v.detail.version!==saved.version||Date.parse(v.detail.dueAt)!==Date.parse(saved.dueAt))uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async loadKato(){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='crm')return;
      await scopedBusiness(e,'CRM_READ',async(t,k,a)=>{
        const regions=await api.katoRegions();if(k!==epoch)return null;
        return readCrm(t,k,a,p.list.page,p.filter,p.detail?.id??null,false,p.detail?.type??'COMPANY',p.contacts?.page??0,p.interactions?.page??0,null,regions);
      });
    },
    async saveCustomerRegion(name:string,type:'PERSON'|'COMPANY',edit:boolean,code:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='crm'||businessUnknown.has(e.tenantId)||edit&&p.detail?.type!==type)return;
      const old=edit?p.detail:null;
      if(code!==''&&code!==old?.katoCode&&!p.regions.some(r=>r.code===code))return;
      await scopedBusiness(e,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE')||type==='PERSON'&&!a.permissions.includes('CRM_PII_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        if(old){const fresh=await api.customer(t,old.id,type);if(k!==epoch)return null;if(fresh.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});}
        if(code&&code!==old?.katoCode){const regions=await api.katoRegions();if(k!==epoch)return null;if(!regions.some(r=>r.code===code))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});}
        const saved=await guardedWrite(t,()=>api.saveCustomerRegion(t,name,type,old,code||null));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCrm(t,k,a,0,{},saved.id,true,type,0,0,null,p.regions);if(!v?.detail||v.detail.rowVersion!==saved.rowVersion||v.detail.katoCode!==saved.katoCode)uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async loadContracts(asOf:string,page=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='crm'||!p.detail)return;
      await scopedBusiness(e,'CRM_READ',(t,k,a)=>readCrm(t,k,a,p.list.page,p.filter,p.detail!.id,false,p.detail!.type,p.contacts?.page??0,p.interactions?.page??0,null,p.regions,page,asOf));
    },
    async createContract(code:string,start:string,end:string|null){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='crm'||!p.detail||!p.contractAsOf||businessUnknown.has(e.tenantId))return;
      const c=p.detail,asOf=p.contractAsOf;
      await scopedBusiness(e,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE')||c.type==='PERSON'&&!a.permissions.includes('CRM_PII_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(t,()=>api.createContract(t,c.id,code,start,end,asOf));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const row=await api.contract(t,c.id,saved.id,asOf);if(k!==epoch||row.rowVersion!==saved.rowVersion||row.contractCode!==saved.contractCode)uncertain(t);return await readCrm(t,k,a,p.list.page,p.filter,c.id,true,c.type,0,0,null,p.regions,0,asOf);}catch{uncertain(t);}
      });
    },
    async loadCatalog(page=0,filter:CatalogFilter={},id:string|null=null,groupKind:CatalogKind='PRODUCT',groupPage:number|null=null,pricePage=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||state.phase!=='selected')return;
      if(id&&(p?.kind!=='catalog'||!(p.detail?.item.id===id||p.list.items.some(x=>x.id===id))))return;
      await scopedBusiness(e,'CATALOG_READ',(t,k,a)=>readCatalog(t,k,a,page,filter,id,groupKind,groupPage,pricePage));
    },
    async createCatalog(d:CatalogDraft){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||businessUnknown.has(e.tenantId))return;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CATALOG_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(t,()=>api.createCatalog(t,d));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCatalog(t,k,a,0,{},saved.id,d.kind,null,0,true);if(!v?.detail||v.detail.item.rowVersion!==saved.rowVersion||v.detail.sourceName!==d.sourceName.trim())uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async createRootGroup(kind:CatalogKind,code:string,label:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||businessUnknown.has(e.tenantId))return;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CATALOG_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const saved=await guardedWrite(t,()=>api.createRootGroup(t,kind,code,label));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const row=await api.catalogGroup(t,kind,saved.id);if(k!==epoch||row.revision!==saved.revision||row.code!==saved.code)uncertain(t);return await readCatalog(t,k,a,p.list.page,p.filter,p.detail?.item.id??null,kind,0,0,true);}catch{uncertain(t);}
      });
    },
    async addCatalogPrice(amount:string,currency:string,validFrom:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||businessUnknown.has(e.tenantId))return;
      const old=p.detail.item;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CATALOG_PRICE_MANAGE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.catalogDetail(t,old.id,new Date().toISOString());if(k!==epoch)return null;
        if(fresh.item.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.addCatalogPrice(t,old,amount,currency,validFrom));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCatalog(t,k,a,p.list.page,p.filter,old.id,p.groupKind,null,0,true);
          if(!v?.detail||v.detail.item.rowVersion!==saved.rowVersion)uncertain(t);
          let found=false;
          for(let n=0;n<100;n++){const rows=await api.catalogPrices(t,old.id,n);if(k!==epoch)uncertain(t);if(rows.items.some(r=>r.currency===currency&&r.amount===Number(amount)&&Date.parse(r.validFrom)===Date.parse(validFrom))){found=true;break;}if(n+1>=rows.totalPages)break;}
          if(!found)uncertain(t);return v;
        }catch{uncertain(t);}
      });
    },
    async changeCatalog(change:CatalogChange){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||businessUnknown.has(e.tenantId))return;
      const old=p.detail.item;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        const perm=change.kind==='publish'||change.kind==='archive'?'CATALOG_PUBLISH':'CATALOG_WRITE';
        if(!a.permissions.includes(perm))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.catalogDetail(t,old.id,new Date().toISOString());if(k!==epoch)return null;
        if(fresh.item.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        if(change.kind==='publish'&&(!fresh.effectivePrice||!fresh.sourceName.trim()))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.changeCatalog(t,old,change));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCatalog(t,k,a,0,{},old.id,old.kind,null,0,true);if(!v?.detail||v.detail.item.rowVersion!==saved.rowVersion||v.detail.item.state!==saved.state||change.kind==='source-name'&&v.detail.sourceName!==change.name.trim()||change.kind==='model'&&v.detail.item.modelCode!==change.modelCode)uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async assignCatalogGroup(id:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||!p.groups||businessUnknown.has(e.tenantId))return;
      const old=p.detail,group=p.groups.items.find(g=>g.id===id&&g.kind===old.item.kind);if(!group)return;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CATALOG_WRITE'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.catalogDetail(t,old.item.id,new Date().toISOString());if(k!==epoch)return null;
        const groups=await api.catalogGroups(t,group.kind,p.groups!.page);if(k!==epoch)return null;
        if(fresh.item.rowVersion!==old.item.rowVersion||(fresh.groupAssignment?.revision??0)!==(old.groupAssignment?.revision??0)||!groups.items.some(g=>g.id===group.id&&g.revision===group.revision))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.assignCatalogGroup(t,old,group));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCatalog(t,k,a,p.list.page,p.filter,old.item.id,group.kind,p.groups!.page,0,true);if(v?.detail?.groupAssignment?.revision!==saved.revision||v.detail.groupAssignment.groupId!==saved.groupId)uncertain(t);return v;}catch{uncertain(t);}
      });
    },
    async loadStore(page=0,offerId:string|null=null){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail)return;
      if(offerId&&!(p.store?.offer?.id===offerId||p.store?.offers.items.some(o=>o.id===offerId)))return;
      await scopedBusiness(e,'CATALOG_READ',(t,k,a)=>readCatalog(t,k,a,p.list.page,p.filter,p.detail!.item.id,p.groupKind,null,0,false,page,offerId));
    },
    async loadPrintableOfferQr(){
      const e=state.selected,p=state.business;
      if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||!p.store?.offer||p.store.qr?.state!=='ACTIVE'||p.store.offer.state!=='PUBLISHED'||p.store.store?.state!=='PUBLISHED'||p.detail.item.state!=='PUBLISHED')return;
      const item=p.detail.item,offer=p.store.offer,old=p.store.qr,front=p.store.store;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        const v=await readCatalog(t,k,a,p.list.page,p.filter,item.id,item.kind,null,0,false,p.store!.offers.page,offer.id);if(k!==epoch||!v?.store?.offer)return null;
        const current=v.store;
        if(v.detail?.item.state!=='PUBLISHED'||current.store?.id!==front.id||current.store?.state!=='PUBLISHED'||current.offer?.state!=='PUBLISHED'||current.offer?.rowVersion!==offer.rowVersion||current.qr?.state!=='ACTIVE'||current.qr?.publicRef!==old.publicRef||current.qr?.generation!==old.generation||current.qr?.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const qr=await api.reprintOfferQr(t,offer.id);if(k!==epoch)return null;
        if(qr.publicRef!==old.publicRef||qr.generation!==old.generation||qr.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        return Object.freeze({...v,store:Object.freeze({...current,printQr:Object.freeze({...qr})})});
      });
    },
    async loadCommercialContext(){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||!p.store?.offer)return;
      const offer=p.store.offer,item=p.detail.item;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        const v=await readCatalog(t,k,a,p.list.page,p.filter,item.id,item.kind,null,0,false,p.store!.offers.page,offer.id);if(k!==epoch||!v?.store?.offer)return null;
        const context=await api.offerCommercialContext(t,offer.id);if(k!==epoch)return null;
        return Object.freeze({...v,store:Object.freeze({...v.store,context:context&&Object.freeze({...context})})});
      });
    },
    async confirmCommercialContext(unitCode:string,taxBasis:TaxBasis){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||!p.store?.offer||p.store.context===undefined||businessUnknown.has(e.tenantId))return;
      const offer=p.store.offer,old=p.store.context,item=p.detail.item;
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        if(!['TENANT_RBAC_MANAGE','STOREFRONT_OFFER_MANAGE'].every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const freshItem=await api.catalogDetail(t,item.id,new Date().toISOString());if(k!==epoch)return null;
        const fresh=await api.storeOffer(t,item.id,offer.id);if(k!==epoch)return null;
        const current=await api.offerCommercialContext(t,offer.id);if(k!==epoch)return null;
        if(freshItem.item.kind!=='PRODUCT'||freshItem.item.state!=='PUBLISHED'||freshItem.item.rowVersion!==item.rowVersion||fresh.rowVersion!==offer.rowVersion||current?.id!==old?.id||current?.revision!==old?.revision)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.confirmCommercialContext(t,fresh,current,unitCode,taxBasis));if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          const v=await readCatalog(t,k,a,p.list.page,p.filter,item.id,item.kind,null,0,true,p.store!.offers.page,offer.id);if(!v?.store?.offer||v.store.offer.rowVersion!==offer.rowVersion)uncertain(t);
          const read=await api.offerCommercialContext(t,offer.id);if(k!==epoch||!read||read.id!==saved.id||read.revision!==saved.revision||read.unitCode!==saved.unitCode||read.taxBasis!==saved.taxBasis||read.approvedBy!==saved.approvedBy||read.approvedAt!==saved.approvedAt)uncertain(t);
          return Object.freeze({...v!,store:Object.freeze({...v!.store!,context:Object.freeze({...read!})})});
        }catch{uncertain(t);}
      });
    },
    async storeCommand(command:{kind:'create-store';slug:string}|{kind:'store-state';publish:boolean}|{kind:'create-offer';title:string;amount:string}|{kind:'offer-state';action:'publish'|'pause'|'hide'}|{kind:'qr';action:'issue'|'revoke'|'reissue'}){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='catalog'||!p.detail||!p.store||businessUnknown.has(e.tenantId))return;
      const item=p.detail.item,previous=p.store,key=crypto.randomUUID();
      await scopedBusiness(e,'CATALOG_READ',async(t,k,a)=>{
        const deny=()=>Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const conflict=()=>Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        if(!a.permissions.includes('STOREFRONT_OFFER_MANAGE')|| (command.kind==='store-state'||command.kind==='offer-state'&&command.action==='publish')&&!a.permissions.includes('STOREFRONT_OFFER_PUBLISH'))throw deny();
        const freshItem=await api.catalogDetail(t,item.id,new Date().toISOString());if(k!==epoch)return null;
        const fronts=await api.storefronts(t);if(k!==epoch)return null;const front=fronts[0]??null;
        if(front?.id!==previous.store?.id||front?.rowVersion!==previous.store?.rowVersion||freshItem.item.rowVersion!==item.rowVersion)throw conflict();
        let offer:StoreOffer|null=null,qr:OfferQr|null=null;
        if(previous.offer){offer=await api.storeOffer(t,item.id,previous.offer.id);if(k!==epoch)return null;if(offer.rowVersion!==previous.offer.rowVersion)throw conflict();
          qr=await api.offerQrStatus(t,offer.id);if(k!==epoch)return null;if(qr?.generation!==previous.qr?.generation||qr?.rowVersion!==previous.qr?.rowVersion||qr?.publicRef!==previous.qr?.publicRef)throw conflict();}
        let savedStore:Storefront|null=null,savedOffer:StoreOffer|null=null,savedQr:OfferQr|null=null;
        if(command.kind==='create-store'){if(front)throw conflict();savedStore=await guardedWrite(t,()=>api.createStorefront(t,command.slug));}
        else if(command.kind==='store-state'){if(!front)throw conflict();savedStore=await guardedWrite(t,()=>api.changeStorefront(t,front,command.publish));}
        else if(command.kind==='create-offer'){if(!front||item.state!=='PUBLISHED')throw conflict();savedOffer=await guardedWrite(t,()=>api.createStoreOffer(t,item.id,command.title,command.amount));}
        else if(command.kind==='offer-state'){if(!offer||command.action==='publish'&&(front?.state!=='PUBLISHED'||item.state!=='PUBLISHED'))throw conflict();const current=offer;savedOffer=await guardedWrite(t,()=>api.changeStoreOffer(t,current,command.action));}
        else{if(!offer||command.action!=='revoke'&&(front?.state!=='PUBLISHED'||item.state!=='PUBLISHED'))throw conflict();const current=offer;savedQr=await guardedWrite(t,()=>api.changeOfferQr(t,current,qr,command.action,key));}
        if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readCatalog(t,k,a,p.list.page,p.filter,item.id,item.kind,null,0,true,0,savedOffer?.id??offer?.id??null);
          if(!v?.store||savedStore&&(v.store.store?.id!==savedStore.id||v.store.store.rowVersion!==savedStore.rowVersion||v.store.store.state!==savedStore.state)||savedOffer&&(v.store.offer?.id!==savedOffer.id||v.store.offer.rowVersion!==savedOffer.rowVersion||v.store.offer.state!==savedOffer.state)||savedQr&&(v.store.qr?.publicRef!==savedQr.publicRef||v.store.qr.rowVersion!==savedQr.rowVersion||v.store.qr.state!==savedQr.state))uncertain(t);
          return v;
        }catch{uncertain(t);}
      });
    },
    async changeContract(id:string,change:ContractChange){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='crm'||!p.detail||!p.contracts||!p.contractAsOf||businessUnknown.has(e.tenantId))return;
      const c=p.detail,asOf=p.contractAsOf,old=p.contracts.items.find(r=>r.id===id);if(!old)return;
      await scopedBusiness(e,'CRM_READ',async(t,k,a)=>{
        if(!a.permissions.includes('CRM_WRITE')||c.type==='PERSON'&&!a.permissions.includes('CRM_PII_READ'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.contract(t,c.id,id,asOf);if(k!==epoch)return null;if(fresh.rowVersion!==old.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.changeContract(t,old,asOf,change));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const row=await api.contract(t,c.id,id,asOf);if(k!==epoch||row.rowVersion!==saved.rowVersion||row.status!==saved.status||row.startsOn!==saved.startsOn||row.endsOn!==saved.endsOn)uncertain(t);
          return await readCrm(t,k,a,p.list.page,p.filter,c.id,true,c.type,0,0,null,p.regions,p.contracts!.page,asOf);
        }catch{uncertain(t);}
      });
    },
    async loadInventory(page=0,availableOnly=false,pair:{locationId:string;itemId:string}|null=null,receiptPage:number|null=null,receiptId:string|null=null,warehousePage:number|null=null,productPage=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||state.phase!=='selected')return;
      if(pair&&(p?.kind!=='inventory'||!p.list.items.some(r=>r.locationId===pair.locationId&&r.itemId===pair.itemId)))return;
      if(receiptId&&(p?.kind!=='inventory'||!p.receipts?.items.some(r=>r.id===receiptId)))return;
      await scopedBusiness(e,'INVENTORY_STOCK_READ',(t,k,a)=>readInventory(t,k,a,page,availableOnly,pair,receiptPage,receiptId,warehousePage,productPage));
    },
    async receiveStock(location:string,item:string,qty:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='inventory'||!p.warehouses||!p.products||!p.eligibleLocations.includes(location)||!p.products.items.some(i=>i.id===item)||businessUnknown.has(e.tenantId))return;
      const key=crypto.randomUUID();
      await scopedBusiness(e,'INVENTORY_STOCK_READ',async(t,k,a)=>{
        const fresh=await readInventory(t,k,a,0,false,null,null,null,p.warehouses!.page,p.products!.page);if(k!==epoch||!fresh)return null;
        if(!fresh.eligibleLocations.includes(location)||!fresh.products?.items.some(i=>i.id===item))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const id=await guardedWrite(t,()=>api.receiveStock(t,location,item,qty,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readInventory(t,k,a,0,false,{locationId:location,itemId:item},0,id,null,0,true);
          if(!v?.receipt||v.receipt.id!==id||v.receipt.locationId!==location||v.receipt.itemId!==item||v.receipt.delta!==Number(qty)||!v.detail)uncertain(t);return v;
        }catch{uncertain(t);}
      });
    },
    async loadSales(page=0,status?:OrderState,id:string|null=null,eventPage=0,reservationRead=false){
      const e=state.selected,p=state.business;if(pending||creation||!e||state.phase!=='selected')return;
      if(id&&(p?.kind!=='sales'||!(p.detail?.order.id===id||p.list.items.some(o=>o.id===id))))return;
      await scopedBusiness(e,'SALES_ORDER_READ',(t,k,a)=>readSales(t,k,a,page,status,id,eventPage,false,reservationRead));
    },
    async prepareManualOrder(customerPage=0,productPage=0,customerId:string|null=null,itemId:string|null=null,contactPage=0,offerPage=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||businessUnknown.has(e.tenantId))return;
      if(p.manual?.reconfirmation)return;
      if(customerId&&!(p.manual?.customerId===customerId||p.manual?.customers.items.some(c=>c.id===customerId&&c.status==='ACTIVE')))return;
      if(itemId&&!(p.manual?.itemId===itemId||p.manual?.products.items.some(c=>c.id===itemId&&c.state==='PUBLISHED'&&c.kind==='PRODUCT')))return;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        if(!manualPermissions.every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const base=await readSales(t,k,a,p.list.page,p.status);if(k!==epoch||!base)return null;
        const customers=await api.customers(t,customerPage,{status:'ACTIVE'});if(k!==epoch)return null;
        const products=await api.catalog(t,productPage,{kind:'PRODUCT',state:'PUBLISHED'});if(k!==epoch)return null;
        const contacts=customerId?await api.contacts(t,customerId,contactPage):null;if(k!==epoch)return null;
        const offers=itemId?await api.storeOffers(t,itemId,offerPage):null;if(k!==epoch)return null;
        // No email or phone in the sales projection; only an eligibility hint from CRM.
        const manual:ManualSelector=Object.freeze({cart:customerId&&p.manual?.customerId===customerId?p.manual.cart:Object.freeze([]),customers:freezePage(customers),products:freezePage(products),customerId,itemId,contacts:contacts&&freezePage({...contacts,items:contacts.items.filter(c=>c.status==='ACTIVE'&&!!c.email?.trim()).map(c=>({id:c.id,name:c.name,rowVersion:c.rowVersion}))}),offers:offers&&freezePage({...offers,items:offers.items.filter(o=>o.state==='PUBLISHED'&&o.currency==='KZT')})});
        return Object.freeze({...base,manual});
      });
    },
    addManualLine(offerId:string,quantity:number){
      const p=state.business;if(pending||creation||!state.selected||p?.kind!=='sales'||!p.manual?.customerId||businessUnknown.has(state.selected.tenantId))return;
      if(p.manual.reconfirmation)return;
      const offer=p.manual.offers?.items.find(o=>o.id===offerId);
      if(!offer||offer.catalogItemId!==p.manual.itemId||offer.state!=='PUBLISHED'||offer.currency!=='KZT'||!Number.isSafeInteger(quantity)||quantity<1||quantity>1000||p.manual.cart.length>=100||p.manual.cart.some(l=>l.offer.id===offerId))return;
      state=Object.freeze({...state,business:Object.freeze({...p,manual:Object.freeze({...p.manual,cart:Object.freeze([...p.manual.cart,Object.freeze({offer:Object.freeze({...offer}),quantity})])})})});listeners.forEach(l=>l());
    },
    removeManualLine(offerId:string){
      const p=state.business;if(pending||creation||!state.selected||p?.kind!=='sales'||!p.manual)return;
      if(p.manual.reconfirmation)return;
      state=Object.freeze({...state,business:Object.freeze({...p,manual:Object.freeze({...p.manual,cart:Object.freeze(p.manual.cart.filter(l=>l.offer.id!==offerId))})})});listeners.forEach(l=>l());
    },
    declineManualReconfirmation(){
      const p=state.business;if(pending||creation||!state.selected||p?.kind!=='sales'||!p.manual?.reconfirmation)return;
      state=Object.freeze({...state,business:Object.freeze({...p,manual:Object.freeze({...p.manual,reconfirmation:undefined,cart:Object.freeze([])})})});listeners.forEach(l=>l());
    },
    async createManualOrder(contactId:string,offerId:string|null,quantity=0,reconfirm=false){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||!p.manual||businessUnknown.has(e.tenantId))return;
      const m=p.manual,customer=m.customerId,contact=m.contacts?.items.find(c=>c.id===contactId),offer=offerId?m.offers?.items.find(o=>o.id===offerId):null;
      const salesView:SalesView=p;
      const quote=m.reconfirmation;
      if(reconfirm!==!!quote||quote&&(offerId!==null||contactId!==quote.contactId||contact?.rowVersion!==quote.contactVersion))return;
      const lines:readonly CartLine[]=quote?quote.current:offerId?(offer&&m.cart.length===0?[{offer,quantity}]:[]):m.cart;
      if(!customer||!contact||!lines.length||lines.length>100||new Set(lines.map(l=>l.offer.id)).size!==lines.length||lines.some(l=>!Number.isSafeInteger(l.quantity)||l.quantity<1||l.quantity>1000))return;
      const key=crypto.randomUUID();
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        if(!manualPermissions.every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const freshCustomer=await api.customers(t,m.customers.page,{status:'ACTIVE'});if(k!==epoch)return null;
        const freshContacts=await api.contacts(t,customer,m.contacts!.page);if(k!==epoch)return null;
        const storefronts=await api.storefronts(t);if(k!==epoch)return null;
        if(!freshCustomer.items.some(c=>c.id===customer&&c.status==='ACTIVE')||!freshContacts.items.some(c=>c.id===contact.id&&c.status==='ACTIVE'&&!!c.email?.trim()&&c.rowVersion===contact.rowVersion)||!storefronts.some(s=>s.state==='PUBLISHED'))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        async function latestLines():Promise<readonly CartLine[]|null>{
          const result:CartLine[]=[];
          for(const line of lines){
            const o=line.offer,item=o.catalogItemId;
            const freshItem=await api.catalogDetail(t,item,new Date().toISOString());if(k!==epoch)return null;
            const freshOffer=await api.storeOffer(t,item,o.id);if(k!==epoch)return null;
            if(freshItem.item.kind!=='PRODUCT'||freshItem.item.state!=='PUBLISHED'||freshOffer.tenantId!==t||freshOffer.id!==o.id||freshOffer.catalogItemId!==item||freshOffer.state!=='PUBLISHED'||freshOffer.currency!=='KZT'||freshOffer.rowVersion<o.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
            result.push(Object.freeze({offer:Object.freeze({...freshOffer}),quantity:line.quantity}));
          }
          return Object.freeze(result);
        }
        const changed=(current:readonly CartLine[])=>current.some((l,i)=>l.offer.rowVersion!==lines[i]!.offer.rowVersion||l.offer.unitPrice!==lines[i]!.offer.unitPrice||l.offer.title!==lines[i]!.offer.title);
        function preview(current:readonly CartLine[]):SalesView{
          return Object.freeze({...salesView,manual:Object.freeze({...m,reconfirmation:Object.freeze({contactId:contact!.id,contactVersion:contact!.rowVersion,previous:Object.freeze(lines.map(l=>Object.freeze({offer:Object.freeze({...l.offer}),quantity:l.quantity}))),current})}),confirmed:false});
        }
        const current=await latestLines();if(k!==epoch||!current)return null;
        if(changed(current))return preview(current);
        let id:string;
        try{id=await guardedWrite(t,()=>api.createManualOrder(t,customer,contact.id,contact.rowVersion,lines.map(l=>({offerId:l.offer.id,quantity:l.quantity,expectedOfferVersion:l.offer.rowVersion})),key));}
        catch(error){
          // A typed, definitive rollback is not an unknown write outcome. Never
          // retry automatically; fetch a new quote and require a fresh consent.
          if(failureOf(error)!=='conflict'||(error as {code?:string}).code!=='PRICE_RECONFIRM_REQUIRED')throw error;
          const newer=await latestLines();if(k!==epoch||!newer)return null;
          if(!changed(newer))throw error;
          return preview(newer);
        }
        if(k!==epoch){businessUnknown.add(t);return null;}
        try{const v=await readSales(t,k,a,0,undefined,id,0,true);
          if(!v?.detail||v.detail.order.status!=='PLACED'||v.detail.lines.length!==lines.length||!lines.every(l=>v.detail!.lines.filter(x=>x.offerId===l.offer.id&&x.catalogItemId===l.offer.catalogItemId&&x.quantity===l.quantity&&x.unitPriceSnapshot===l.offer.unitPrice&&x.titleSnapshot===l.offer.title&&x.currency==='KZT').length===1))uncertain(t);
          return v;
        }catch{uncertain(t);}
      });
    },
    async loadSalesWarehouses(page=0,queueWarehouse:string|null=null,queuePage=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales')return;
      if(queueWarehouse&&!p.warehouses?.eligible.includes(queueWarehouse))return;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        const base=await readSales(t,k,a,p.list.page,p.status,p.detail?.order.id??null,p.eventPage,false,p.reservations!==null);if(k!==epoch||!base)return null;
        const warehouses=await salesWarehouses(t,k,a,page);if(k!==epoch||!warehouses)return null;
        if(queueWarehouse&&!warehouses.eligible.includes(queueWarehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const queue=queueWarehouse?await api.pickingQueue(t,queueWarehouse,queuePage):null;if(k!==epoch)return null;
        return Object.freeze({...base,warehouses,queue:queue&&Object.freeze(queue.map(q=>Object.freeze({...q}))),queueWarehouse,queuePage});
      });
    },
    async changeOrder(action:'confirm'|'cancel',warehouse:string|null=null){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||!p.detail||businessUnknown.has(e.tenantId))return;
      const old=p.detail.order;
      if(action==='confirm'&&(old.status!=='PLACED'||!warehouse||!p.warehouses?.eligible.includes(warehouse))||action==='cancel'&&(!['PLACED','CONFIRMED'].includes(old.status)||warehouse!==null))return;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        if(!a.permissions.includes('INVENTORY_STOCK_READ')||!(action==='confirm'?['SALES_ORDER_CONFIRM','INVENTORY_RESERVE']:['SALES_ORDER_CANCEL','INVENTORY_RELEASE']).every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.order(t,old.id);if(k!==epoch)return null;
        if(fresh.order.rowVersion!==old.rowVersion||fresh.order.status!==old.status)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        if(action==='confirm'){const wh=await salesWarehouses(t,k,a,p.warehouses!.rows.page);if(k!==epoch||!wh)return null;if(!wh.eligible.includes(warehouse!))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});}
        const before=await allReservations(t,k,old.id);if(k!==epoch||!before)return null;
        if(old.status==='PLACED'&&before.length!==0||old.status==='CONFIRMED'&&(before.length!==fresh.lines.length||before.some(r=>r.state!=='ACTIVE')))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const count=await guardedWrite(t,()=>api.changeOrder(t,old,action,warehouse));if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          const v=await readSales(t,k,a,0,undefined,old.id,0,true,true);
          if(!v?.detail||!v.reservations||v.detail.order.status!==(action==='confirm'?'CONFIRMED':'CANCELLED'))uncertain(t);
          const rows=v!.reservations!;
          if(action==='confirm'&&(count!==fresh.lines.length||rows.length!==fresh.lines.length||fresh.lines.some(l=>rows.filter(r=>r.orderLineId===l.id&&r.itemId===l.catalogItemId&&r.quantity===l.quantity&&r.locationId===warehouse&&r.state==='ACTIVE').length!==1)))uncertain(t);
          if(action==='cancel'&&(count!==before.length||rows.length!==before.length||before.some(b=>!rows.some(r=>r.id===b.id&&r.orderLineId===b.orderLineId&&r.itemId===b.itemId&&r.locationId===b.locationId&&r.quantity===b.quantity&&r.state==='RELEASED'))))uncertain(t);
          return v;
        }catch{uncertain(t);}
      });
    },
    async loadPicking(id:string){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||!p.warehouses||!p.queueWarehouse||!p.queue?.some(q=>q.orderId===id))return;
      const warehouse=p.queueWarehouse,page=p.warehouses.rows.page;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        const wh=await salesWarehouses(t,k,a,page);if(k!==epoch||!wh)return null;
        if(!wh.eligible.includes(warehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(k!==epoch)return null;
        const progress=await api.pickingProgress(t,warehouse,id);if(k!==epoch)return null;
        const base=await readSales(t,k,a,0,undefined,id,0,false,true);if(k!==epoch||!base?.detail)return null;
        if(base.detail.order.rowVersion!==progress.work.rowVersion||base.detail.order.status!==progress.work.status||base.detail.lines.length!==progress.lines.length||!base.detail.lines.every(l=>progress.lines.some(x=>x.orderLineId===l.id&&x.itemId===l.catalogItemId&&x.quantity===l.quantity)))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        return Object.freeze({...base,warehouses:wh,picking:Object.freeze({orderId:id,warehouseId:warehouse,actorId:actor,progress:freezePicking(progress)})});
      });
    },
    async loadPickerCandidates(page=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||!p.picking||!p.warehouses)return;
      const old=p.picking;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        const wh=await salesWarehouses(t,k,a,p.warehouses!.rows.page);if(k!==epoch||!wh)return null;
        if(!wh.eligible.includes(old.warehouseId))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const progress=await api.pickingProgress(t,old.warehouseId,old.orderId);if(k!==epoch)return null;
        if(!samePicking(old.progress,progress))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const recipients=await pickerCandidates(t,k,a,old.warehouseId,page);if(k!==epoch||!recipients)return null;
        const base=await readSales(t,k,a,0,undefined,old.orderId,0,false,true);if(k!==epoch||!base?.detail)return null;
        if(base.detail.order.rowVersion!==progress.work.rowVersion||base.detail.order.status!==progress.work.status)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        return Object.freeze({...base,warehouses:wh,picking:Object.freeze({...old,progress:freezePicking(progress),recipients})});
      });
    },
    async pickingCommand(command:PickCommand){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='sales'||!p.picking||!p.warehouses||businessUnknown.has(e.tenantId))return;
      const old=p.picking,warehouse=old.warehouseId,page=p.warehouses.rows.page,key=crypto.randomUUID();
      if(command.kind==='assign'&&command.recipientId!==old.actorId&&!old.recipients?.ids.includes(command.recipientId)||command.kind!=='assign'&&old.progress.work.assignee!==old.actorId)return;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        const required=command.kind==='assign'?['SALES_ORDER_CANCEL','INVENTORY_RELEASE',...(command.recipientId===old.actorId?['SALES_ORDER_CONFIRM','INVENTORY_STOCK_READ']:[])]:['SALES_ORDER_CONFIRM','INVENTORY_STOCK_READ'];
        if(!required.every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const wh=await salesWarehouses(t,k,a,page);if(k!==epoch||!wh)return null;
        if(!wh.eligible.includes(warehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const actor=await api.myUserId();if(k!==epoch)return null;
        const fresh=await api.pickingProgress(t,warehouse,old.orderId);if(k!==epoch)return null;
        if(actor!==old.actorId||!samePicking(old.progress,fresh))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        if(command.kind==='assign'&&command.recipientId!==actor){
          const recipients=await pickerCandidates(t,k,a,warehouse,old.recipients!.page);if(k!==epoch||!recipients)return null;
          if(!recipients.ids.includes(command.recipientId))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        }
        const saved=await guardedWrite(t,()=>api.changePicking(t,warehouse,old.orderId,fresh,command,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          const progress=await api.pickingProgress(t,warehouse,old.orderId);if(k!==epoch)uncertain(t);
          const base=await readSales(t,k,a,0,undefined,old.orderId,0,true,true);if(!base?.detail||!base.reservations||progress.work.status!==saved.status||progress.work.rowVersion!==saved.rowVersion||progress.work.generation!==fresh.work.generation||progress.work.assignee!==(command.kind==='assign'?command.recipientId:actor)||base.detail.order.rowVersion!==saved.rowVersion||base.detail.order.status!==saved.status||progress.incidentOpen||progress.lines.length!==fresh.lines.length||!fresh.lines.every(l=>progress.lines.some(x=>x.orderLineId===l.orderLineId&&x.itemId===l.itemId&&x.quantity===l.quantity&&x.sku===l.sku&&x.reversePicked===l.reversePicked&&x.picked===(command.kind==='pick'&&command.lineId===l.orderLineId?true:l.picked)))||base.reservations.length!==progress.lines.length||!progress.lines.every(l=>base.reservations!.filter(r=>r.orderLineId===l.orderLineId&&r.itemId===l.itemId&&r.quantity===l.quantity&&r.locationId===warehouse&&r.state==='ACTIVE').length===1))uncertain(t);
          return Object.freeze({...base!,warehouses:wh,picking:Object.freeze({orderId:old.orderId,warehouseId:warehouse,actorId:actor,progress:freezePicking(progress)})});
        }catch{uncertain(t);}
      });
    },
    async previewPickup(proof:string){
      const e=state.selected,p=state.business;
      if(pending||creation||!e||p?.kind!=='sales'||!p.picking||!p.warehouses||p.picking.progress.work.status!=='READY_FOR_PICKUP'||businessUnknown.has(e.tenantId))return;
      const old=p.picking,warehouse=old.warehouseId,page=p.warehouses.rows.page;
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        const wh=await salesWarehouses(t,k,a,page);if(k!==epoch||!wh)return null;
        if(!wh.eligible.includes(warehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.pickingProgress(t,warehouse,old.orderId);if(k!==epoch)return null;
        if(!samePicking(old.progress,fresh)||fresh.incidentOpen||!fresh.lines.every(l=>l.picked&&!l.reversePicked))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const preview=await api.previewPickup(t,warehouse,old.orderId,proof);if(k!==epoch)return null;
        if(preview.rowVersion!==fresh.work.rowVersion||preview.lines!==fresh.lines.length)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const base=await readSales(t,k,a,0,undefined,old.orderId,0,false,true);
        if(k!==epoch||!base?.detail)return null;
        if(base.detail.order.status!=='READY_FOR_PICKUP'||base.detail.order.rowVersion!==preview.rowVersion)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        return Object.freeze({...base,warehouses:wh,picking:Object.freeze({...old,progress:freezePicking(fresh)}),pickup:Object.freeze(preview)});
      });
    },
    async completePickup(proof:string,explicit:boolean){
      const e=state.selected,p=state.business;
      if(pending||creation||!e||p?.kind!=='sales'||!p.pickup||!p.picking||!p.warehouses||!explicit||businessUnknown.has(e.tenantId))return;
      const old=p.pickup,warehouse=old.warehouseId,page=p.warehouses.rows.page,key=crypto.randomUUID();
      await scopedBusiness(e,'SALES_ORDER_READ',async(t,k,a)=>{
        if(!['SALES_ORDER_FULFILL','INVENTORY_FULFILL','INVENTORY_STOCK_READ'].every(x=>a.permissions.includes(x)))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const wh=await salesWarehouses(t,k,a,page);if(k!==epoch||!wh)return null;
        if(!wh.eligible.includes(warehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.previewPickup(t,warehouse,old.orderId,proof);if(k!==epoch)return null;
        if(fresh.rowVersion!==old.rowVersion||fresh.lines!==old.lines||fresh.expiresAt!==old.expiresAt)throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const before=await allReservations(t,k,old.orderId);if(k!==epoch||!before)return null;
        if(before.length!==old.lines||before.some(r=>r.state!=='ACTIVE'||r.locationId!==warehouse))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.completePickup(t,old,proof,explicit,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          const v=await readSales(t,k,a,0,undefined,old.orderId,0,true,true);
          if(!v?.detail||!v.reservations||v.detail.order.status!=='COMPLETED'||v.detail.order.rowVersion!==old.rowVersion+1||v.reservations.length!==before.length||!before.every(b=>v.reservations!.some(r=>r.id===b.id&&r.orderLineId===b.orderLineId&&r.itemId===b.itemId&&r.locationId===b.locationId&&r.quantity===b.quantity&&r.state==='FULFILLED')))uncertain(t);
          return Object.freeze({...v!,handover:Object.freeze(saved)});
        }catch{uncertain(t);}
      });
    },
    async loadReturns(mode:'seller'|'warehouse'='seller',page=0,filter?:string,id:string|null=null,warehouseId:string|null=null,warehousePage=0){
      const e=state.selected,p=state.business;if(pending||creation||!e||state.phase!=='selected')return;
      if(id&&(p?.kind!=='returns'||p.mode!==mode||p.warehouseId!==warehouseId||!(p.detail?.summary.returnId===id||p.items.some(r=>r.returnId===id))))return;
      if(warehouseId&&(mode!=='warehouse'||p?.kind!=='returns'||!p.warehouses?.eligible.includes(warehouseId)))return;
      await scopedBusiness(e,mode==='seller'?'SALES_RETURN_REVIEW':'SALES_ORDER_READ',async(t,k,a)=>{
        const warehouses=mode==='warehouse'?await salesWarehouses(t,k,a,warehousePage):null;if(k!==epoch)return null;
        if(warehouseId&&!warehouses?.eligible.includes(warehouseId))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const rows=mode==='seller'||warehouseId?await api.staffReturns(t,warehouseId,page,filter):[];if(k!==epoch)return null;
        const detail=id?await api.staffReturn(t,warehouseId,id):null;if(k!==epoch)return null;
        return Object.freeze({kind:'returns',permissions:Object.freeze([...a.permissions]),mode,page,filter,items:Object.freeze(rows.map(r=>Object.freeze({...r}))),detail:detail&&Object.freeze({...detail,summary:Object.freeze({...detail.summary}),lines:detail.lines.map(l=>Object.freeze({...l})),events:detail.events.map(ev=>Object.freeze({...ev}))}),warehouses,warehouseId,result:null});
      });
    },
    async returnCommand(command:ReturnCommand){
      const e=state.selected,p=state.business;if(pending||creation||!e||p?.kind!=='returns'||!p.detail||businessUnknown.has(e.tenantId))return;
      const old=p.detail,warehouse=p.warehouseId,key=crypto.randomUUID(),seller=p.mode==='seller';
      const review=command.kind==='review'||command.kind==='approve'||command.kind==='reject';
      if(review!==seller||!seller&&!warehouse)return;
      await scopedBusiness(e,seller?'SALES_RETURN_REVIEW':'SALES_ORDER_READ',async(t,k,a)=>{
        const permission=review?'SALES_RETURN_REVIEW':command.kind==='receive'?'SALES_RETURN_RECEIVE':command.kind==='inspect'?'SALES_RETURN_INSPECT':'SALES_RETURN_POST';
        if(!a.permissions.includes(permission)||command.kind==='resolve'&&!a.permissions.includes(command.action==='RESTOCK'?'INVENTORY_RECEIVE':'INVENTORY_ADJUST'))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const warehouses=seller?null:await salesWarehouses(t,k,a,p.warehouses!.rows.page);if(k!==epoch)return null;
        if(warehouse&&!warehouses?.eligible.includes(warehouse))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
        const fresh=await api.staffReturn(t,warehouse,old.summary.returnId);if(k!==epoch)return null;
        if(JSON.stringify(fresh.summary)!==JSON.stringify(old.summary)||fresh.lines.length!==old.lines.length||!old.lines.every(l=>fresh.lines.some(x=>x.orderLineId===l.orderLineId&&x.quantity===l.quantity)))throw Object.assign(new Error('conflict'),{name:'IamFailure',kind:'conflict'});
        const saved=await guardedWrite(t,()=>api.changeReturn(t,warehouse,fresh.summary,command,key));if(k!==epoch){businessUnknown.add(t);return null;}
        try{
          const detail=await api.staffReturn(t,warehouse,old.summary.returnId);if(k!==epoch)uncertain(t);
          if(detail.summary.state!==saved.state||detail.summary.rowVersion!==saved.rowVersion||detail.summary.orderId!==old.summary.orderId||detail.summary.warehouseId!==old.summary.warehouseId||detail.lines.length!==old.lines.length||!old.lines.every(l=>detail.lines.some(x=>x.orderLineId===l.orderLineId&&x.quantity===l.quantity)))uncertain(t);
          const rows=await api.staffReturns(t,warehouse,0);if(k!==epoch)uncertain(t);
          return Object.freeze({kind:'returns',permissions:Object.freeze([...a.permissions]),mode:p.mode,page:0,filter:undefined,items:Object.freeze(rows.map(r=>Object.freeze({...r}))),detail:Object.freeze({...detail,summary:Object.freeze({...detail.summary}),lines:detail.lines.map(l=>Object.freeze({...l})),events:detail.events.map(ev=>Object.freeze({...ev}))}),warehouses,warehouseId:warehouse,result:Object.freeze(saved)});
        }catch{uncertain(t);}
      });
    },
    async select(tenantId:string){
      if(pending||creation||!['ready','selected'].includes(state.phase)||!state.tenants.some(t=>t.tenantId===tenantId))return;
      await mutate(async token=>{
        const before=await api.tenants();if(token!==epoch)return;
        if(!before.some(t=>t.tenantId===tenantId)){publish('error',[],null,'denied');return;}
        const result=await api.selectTenant(tenantId);if(token!==epoch)return;
        const after=await api.tenants();if(token!==epoch)return;
        const current=after.find(t=>t.tenantId===tenantId&&t.organizationId===result.organizationId);
        if(!current||result.tenantId!==tenantId){publish('error',[],null,'denied');return;}
        publish('selected',after,current);
      });
    },
    async logout(){await mutate(async token=>{creation=null;await api.logout();if(token===epoch)publish('anonymous');});}
  };
}
