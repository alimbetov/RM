/**
 * Qualification candidate ONLY. Not imported by the application shell.
 * Server is the sole authority. No tokens, passwords or tenant data persisted.
 * Each unsafe command obtains fresh CSRF; no automatic mutation retry.
 */
export type Tenant = {tenantId:string;organizationId:string;displayName:string;membershipRole:string;rbacEnforced:boolean};
export type TenantDraft = {tenantId:string;legalName:string;displayName:string;countryCode:string;additional:boolean};
export type Invitation = {invitationId:string;tenantId:string;userId:string;generation:number;status:string;rowVersion:number;createdAt:string;decidedAt:string|null;expiresAt:string};
export type Member = {userId:string;membershipRole:string;status:string};
export type MemberRow = Member & {joinedAt:string;rowVersion:number};
export type MemberPage = {items:MemberRow[];page:number;size:number;totalElements:number;totalPages:number};
export type FunctionalRole = {id:string;code:string;displayName:string;active:boolean};
export type RoleAssignment = {userId:string;roleId:string;roleCode:string};
export type EffectiveAccess = {tenantId:string;membershipRole:string;rbacEnforced:boolean;functionalRoles:string[];permissions:string[]};
export type EmployeeAccess = {userId:string;membershipStatus:string;eligible:boolean;effective:EffectiveAccess|null};
// Source: DomainPermission.java at 4291b38a08e70e4639e4d86e9f2f55422ae3e0e3. Worker-only and non-delegable management excluded from human grant controls.
export const grantablePermissions = Object.freeze(["CRM_READ","ORGANIZATION_LOCATION_READ","INVENTORY_STOCK_READ","SALES_ORDER_READ","SALES_ORDER_CREATE","SALES_PROPOSAL_RESPOND","SALES_ORDER_CONFIRM","SALES_ORDER_CANCEL","SALES_ORDER_FULFILL","SALES_RETURN_REVIEW","SALES_RETURN_RECEIVE","SALES_RETURN_INSPECT","SALES_RETURN_POST","SALES_PACKAGING_MANAGE","INVENTORY_RECEIVE","INVENTORY_ADJUST","INVENTORY_RESERVE","INVENTORY_RELEASE","INVENTORY_FULFILL","CRM_PII_READ","CRM_WRITE","ORGANIZATION_LOCATION_WRITE","INVENTORY_SETTINGS_MANAGE","FILES_UPLOAD","FILES_READ","FILES_ATTACH","FILES_DETACH","FILES_DELETE","CATALOG_READ","CATALOG_WRITE","CATALOG_PRICE_MANAGE","CATALOG_PUBLISH","STOREFRONT_OFFER_MANAGE","STOREFRONT_OFFER_PUBLISH","TASK_READ","TASK_MANAGE","TASK_EXECUTE","REPORT_READ","REPORT_GENERATE","REPORT_AUDIENCE_MANAGE","REPORT_RETENTION_MANAGE","EVT_PREVIEW","EVT_POLICY_MANAGE","EVT_SIMULATE","EVT_INAPP_QUALIFY","EVT_INBOX_READ","EVT_OBSERVE"]);
const knownPermissions = new Set(["TENANT_RBAC_MANAGE","CRM_READ","ORGANIZATION_LOCATION_READ","INVENTORY_STOCK_READ","SALES_ORDER_READ","SALES_ORDER_CREATE","SALES_PROPOSAL_RESPOND","SALES_ORDER_CONFIRM","SALES_ORDER_CANCEL","SALES_ORDER_FULFILL","SALES_RETURN_REVIEW","SALES_RETURN_RECEIVE","SALES_RETURN_INSPECT","SALES_RETURN_POST","SALES_PACKAGING_MANAGE","INVENTORY_RECEIVE","INVENTORY_ADJUST","INVENTORY_RESERVE","INVENTORY_RELEASE","INVENTORY_FULFILL","CRM_PII_READ","CRM_WRITE","ORGANIZATION_LOCATION_WRITE","INVENTORY_SETTINGS_MANAGE","FILES_UPLOAD","FILES_READ","FILES_ATTACH","FILES_DETACH","FILES_DELETE","CATALOG_READ","CATALOG_WRITE","CATALOG_PRICE_MANAGE","CATALOG_PUBLISH","STOREFRONT_OFFER_MANAGE","STOREFRONT_OFFER_PUBLISH","TASK_READ","TASK_MANAGE","TASK_EXECUTE","REPORT_READ","REPORT_GENERATE","REPORT_AUDIENCE_MANAGE","REPORT_RETENTION_MANAGE","EVT_PREVIEW","EVT_POLICY_MANAGE","EVT_SIMULATE","EVT_INAPP_QUALIFY","EVT_INBOX_READ","EVT_WORKER_DISCOVER","EVT_OBSERVE"]);
export type RoleCommand =
 | {kind:'create';code:string;displayName:string}
 | {kind:'active';roleId:string;active:boolean}
 | {kind:'permission';roleId:string;permission:string;grant:boolean}
 | {kind:'assignment';roleId:string;userId:string;grant:boolean}
 | {kind:'own';roleId:string;grant:boolean};
export type ShareCode = {token:string;expiresAt:string};
export type Warehouse = {id:string;name:string;status:string;rowVersion:number};
export type WarehouseScope = {warehouseId:string;userId:string;state:'ACTIVE'|'REVOKED';warehouseStatus:string;rowVersion:number};
export type IamPage<T> = {items:T[];page:number;size:number;totalElements:number;totalPages:number};
export type CustomerSummary = {id:string;type:'PERSON'|'COMPANY';companyLabel:string|null;regionZoneId:string|null;status:'ACTIVE'|'ARCHIVED';createdAt:string;rowVersion:number};
export type Company = {tenantId:string;id:string;type:'COMPANY'|'PERSON';name:string;regionZoneId:string|null;katoCode:string|null;status:'ACTIVE';rowVersion:number;primaryCategoryId:string|null};
export type ContactRow={id:string;customerId:string;name:string|null;email:string|null;phone:string|null;status:'ACTIVE'|'ARCHIVED';rowVersion:number;primary:boolean};
export type HistoryRow={id:string;action:string;previousVersion:number|null;newVersion:number;occurredAt:string};
export const interactionKinds=Object.freeze(['CALL','MEETING','EMAIL','NOTE'] as const);
export type InteractionKind=typeof interactionKinds[number];
export type Interaction={tenantId:string;id:string;customerId:string;kind:InteractionKind;status:'OPEN'|'COMPLETED'|'CANCELLED';rowVersion:number;occurredAt:string};
export type TaskLink={tenantId:string;taskId:string;interactionId:string};
export const taskStates = Object.freeze(['OPEN','IN_PROGRESS','BLOCKED','COMPLETED','ARCHIVED','QUEUED','CANCELLED'] as const);
export type TaskState = typeof taskStates[number];
export const taskTitles = Object.freeze(['Prepare customer call','Review order','Check inventory','Review document','General operations'] as const);
export type TaskTitle = typeof taskTitles[number];
export type NativeTask = {tenantId:string;id:string;title:string;assigneeUserId:string;createdBy:string;state:TaskState;dueAt:string;version:number};
export type TaskMove = 'start'|'block'|'resume'|'complete';
export const taskTransitions = Object.freeze({start:['OPEN','IN_PROGRESS'],block:['IN_PROGRESS','BLOCKED'],resume:['BLOCKED','IN_PROGRESS'],complete:['IN_PROGRESS','COMPLETED']} as const);
export type CustomerFilter = {type?:'PERSON'|'COMPANY';status?:'ACTIVE'|'ARCHIVED';companyNameContains?:string};
export type CatalogKind='PRODUCT'|'SERVICE';
export type CatalogState='DRAFT'|'PUBLISHED'|'ARCHIVED';
export type CatalogItem={tenantId:string;id:string;sku:string;modelCode:string|null;kind:CatalogKind;sourceLocale:string;state:CatalogState;rowVersion:number};
export type CatalogFilter={kind?:CatalogKind;state?:CatalogState;sku?:string};
export type CatalogPrice={id:string;amount:number;currency:string;validFrom:string};
export type CatalogAssignment={itemId:string;revision:number;groupId:string};
export type CatalogDetails={item:CatalogItem;sourceName:string;effectivePrice:CatalogPrice|null;groupAssignment:CatalogAssignment|null};
export type CatalogGroup={id:string;kind:CatalogKind;code:string;revision:number;parentId:string|null;label:string};
export type CatalogDraft={sku:string;kind:CatalogKind;locale:string;sourceName:string;modelCode:string|null};
export type KatoRegion={code:string;nameRus:string;nameKaz:string;level:number};
export type ContractRow={id:string;tenantId:string;customerId:string;contractCode:string;startsOn:string;endsOn:string|null;status:'DRAFT'|'ACTIVE'|'CLOSED'|'CANCELLED';expiryIndicator:string;rowVersion:number};
export type TaskQueue={items:NativeTask[];nextAfterId:string|null};
export type CatalogEvent={id:string;action:string;revision:number;occurredAt:string};
export type CatalogChange={kind:'model';modelCode:string|null}|{kind:'source-name';name:string}|{kind:'publish'}|{kind:'archive'};
export type Storefront={tenantId:string;id:string;slug:string;state:'DRAFT'|'PUBLISHED'|'PAUSED';rowVersion:number};
export type StoreOffer={tenantId:string;id:string;catalogItemId:string;title:string;unitPrice:number;currency:string;state:'DRAFT'|'PUBLISHED'|'PAUSED'|'HIDDEN';rowVersion:number};
export type TaxBasis='TAX_INCLUDED'|'TAX_EXCLUDED'|'NONE';
export type CommercialContext={id:string;offerId:string;revision:number;unitCode:string;taxBasis:TaxBasis;approvedBy:string;approvedAt:string};
export type OfferQr={offerId:string;publicRef:string;generation:number;state:'ACTIVE'|'REVOKED';rowVersion:number;issuedAt:string};
export type ContractChange={kind:'status';status:ContractRow['status']}|{kind:'dates';startsOn:string;endsOn:string|null}|{kind:'renew';extendedEnd:string};
export const contractTransitions=Object.freeze({DRAFT:['ACTIVE','CANCELLED'],ACTIVE:['CLOSED','CANCELLED'],CLOSED:[],CANCELLED:[]} as const);
export type StockPosition={tenantId:string;locationId:string;itemId:string;onHand:number;reserved:number;available:number;rowVersion:number};
export type Receipt={id:string;tenantId:string;locationId:string;itemId:string;delta:number;beforeQuantity:number;afterQuantity:number;recordedAt:string};
export type OrderSummary={id:string;status:string;totalAmount:number;currency:string;createdAt:string;rowVersion:number};
export type OrderLine={id:string;offerId:string;catalogItemId:string;titleSnapshot:string;quantity:number;unitPriceSnapshot:number;currency:string};
export type OrderDetail={order:OrderSummary;lines:OrderLine[]};
export type OrderEvent={id:string;eventType:string;occurredAt:string};
export const orderStates=Object.freeze(['PLACED','CONFIRMED','PREPARING','READY_FOR_PICKUP','REVERSE_PICK_PENDING','OUT_FOR_DELIVERY','COMPLETED','CANCELLED','REJECTED'] as const);
export type OrderState=typeof orderStates[number];
export type Reservation={id:string;tenantId:string;orderId:string;orderLineId:string;locationId:string;itemId:string;quantity:number;state:'ACTIVE'|'RELEASED'|'FULFILLED';createdAt:string;updatedAt:string};
export type PickingQueueRow={orderId:string;status:'CONFIRMED'|'PREPARING'|'READY_FOR_PICKUP'|'REVERSE_PICK_PENDING';rowVersion:number;generation:number;assignee:string|null};
export type PickLine={orderLineId:string;itemId:string;quantity:number;picked:boolean;reversePicked:boolean;sku:string};
export type PickProgress={work:Omit<PickingQueueRow,'orderId'>;lines:PickLine[];incidentOpen:boolean};
export type PickCommand={kind:'assign';recipientId:string}|{kind:'start'}|{kind:'pick';lineId:string;quantity:number}|{kind:'ready'};
export type PickReceipt={orderId:string;warehouseId:string;status:PickingQueueRow['status'];rowVersion:number};
export type PickupPreview={orderId:string;warehouseId:string;status:'READY_FOR_PICKUP';lines:number;expiresAt:string;rowVersion:number};
export type PickupReceipt={handoverId:string;orderId:string;warehouseId:string;status:'COMPLETED';fulfilledLines:number;completedAt:string};
export type BuyerOrder={orderId:string;tenantId:string;status:OrderState};
export type BuyerLine={orderLineId:string;title:string;quantity:number;unitPrice:number;currency:string};
export type BuyerDetail=BuyerOrder & {publicRef:string;rowVersion:number;totalAmount:number;currency:string;lines:BuyerLine[]};
export type ReturnSummary={tenantId:string;returnId:string;orderId:string;warehouseId:string;state:string;rowVersion:number;reasonCode:string;policyVersion:string;createdAt:string};
export type StaffReturnDetail={summary:ReturnSummary;lines:{orderLineId:string;quantity:number}[];events:{eventType:string;occurredAt:string}[]};
export type ReturnCommand={kind:'review'|'approve'|'reject'}|{kind:'receive';proof:string}|{kind:'inspect';disposition:'RESTOCK'|'WRITE_OFF'|'QUARANTINE';evidence:string}|{kind:'post'}|{kind:'resolve';action:'RESTOCK'|'DISPOSE';evidence:string};
export type ReturnResult={returnId:string;state:string;rowVersion:number;evidenceId:string;stockMovementId?:string|null};
export const returnStates=Object.freeze(['REQUESTED','UNDER_REVIEW','APPROVED','REJECTED','AWAITING_RECEIPT','RECEIVED','INSPECTED','RESTOCKED','DISPOSED','QUARANTINED','CANCELLED_BY_BUYER']);
export type BuyerReference={publicRef:string;generation:number;rowVersion:number;issuedAt:string};
export type BuyerProof={rawProof:string;expiresAt:string;generation:number};
export type ManualLine={offerId:string;quantity:number;expectedOfferVersion:number};
export type IdentityProof = {challengeId:string;proof:string;password:string};
export type OnboardedTenant = {tenantId:string;organizationId:string;ownerUserId:string};
export type IamFailureKind = 'invalid'|'unauthenticated'|'denied'|'not-found'|'conflict'|'rate-limit'|'unavailable'|'unknown-outcome'|'invalid-response';
export class IamFailure extends Error {
  readonly kind:IamFailureKind;
  readonly status:number|null;
  readonly code:'PRICE_RECONFIRM_REQUIRED'|'COMMERCIAL_CONTEXT_NOT_CONFIGURED'|null;
  constructor(kind:IamFailureKind,status:number|null=null,code:'PRICE_RECONFIRM_REQUIRED'|'COMMERCIAL_CONTEXT_NOT_CONFIGURED'|null=null) {super(kind);this.name='IamFailure';this.kind=kind;this.status=status;this.code=code;}
}
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function isObject(x:unknown):x is Record<string,unknown>{return typeof x==='object'&&x!==null&&!Array.isArray(x)}
function isUuid(x:unknown):x is string{return typeof x==='string'&&uuid.test(x)}
function isTenant(x:unknown):x is Tenant{return isObject(x)&&isUuid(x.tenantId)&&isUuid(x.organizationId)&&typeof x.displayName==='string'&&typeof x.membershipRole==='string'&&typeof x.rbacEnforced==='boolean'}
function isOnboarded(x:unknown):x is OnboardedTenant{return isObject(x)&&isUuid(x.tenantId)&&isUuid(x.organizationId)&&isUuid(x.ownerUserId)}
function integer(x:unknown,min=0):x is number{return typeof x==='number'&&Number.isSafeInteger(x)&&x>=min}
function dateTime(x:unknown):x is string{return typeof x==='string'&&Number.isFinite(Date.parse(x))}
function member(x:unknown):Member|null{
  if(!isObject(x)||!isUuid(x.userId)||typeof x.membershipRole!=='string'||typeof x.status!=='string')return null;
  return {userId:x.userId,membershipRole:x.membershipRole,status:x.status};
}
function invitation(x:unknown):Invitation|null{
  if(!isObject(x)||!isUuid(x.invitationId)||!isUuid(x.tenantId)||!isUuid(x.userId)||!integer(x.generation,1)||!integer(x.rowVersion)||x.status!=='PENDING'||!dateTime(x.createdAt)||!dateTime(x.expiresAt)||!(x.decidedAt===null||dateTime(x.decidedAt)))return null;
  return {invitationId:x.invitationId,tenantId:x.tenantId,userId:x.userId,generation:x.generation,status:x.status,rowVersion:x.rowVersion,createdAt:x.createdAt,decidedAt:x.decidedAt,expiresAt:x.expiresAt};
}
function role(x:unknown):FunctionalRole|null{
  if(!isObject(x)||!isUuid(x.id)||typeof x.code!=='string'||! /^[A-Z][A-Z0-9_]{2,63}$/.test(x.code)||typeof x.displayName!=='string'||typeof x.active!=='boolean')return null;
  return {id:x.id,code:x.code,displayName:x.displayName,active:x.active};
}
function assignment(x:unknown):RoleAssignment|null{
  if(!isObject(x)||!isUuid(x.userId)||!isUuid(x.roleId)||typeof x.roleCode!=='string')return null;
  return {userId:x.userId,roleId:x.roleId,roleCode:x.roleCode};
}
function strings(x:unknown):x is string[]{return Array.isArray(x)&&x.every(v=>typeof v==='string')&&new Set(x).size===x.length}
function effective(x:unknown,tenantId:string):EffectiveAccess|null{
  if(!isObject(x)||x.tenantId!==tenantId||typeof x.membershipRole!=='string'||typeof x.rbacEnforced!=='boolean'||!strings(x.functionalRoles)||!strings(x.permissions)||!x.permissions.every(p=>knownPermissions.has(p)))return null;
  return {tenantId,membershipRole:x.membershipRole,rbacEnforced:x.rbacEnforced,functionalRoles:[...x.functionalRoles],permissions:[...x.permissions]};
}
function parsedList<T>(x:unknown,parse:(v:unknown)=>T|null,key:(v:T)=>string):T[]{
  if(!Array.isArray(x))throw new IamFailure('invalid-response');
  const out:T[]=[];
  for(const item of x){const value=parse(item);if(value===null)throw new IamFailure('invalid-response');out.push(value);}
  if(new Set(out.map(key)).size!==out.length)throw new IamFailure('invalid-response');
  return out;
}
const sharePattern=/^[A-Za-z0-9_-]{43}$/;
function pageResult<T>(x:unknown,page:number,parse:(v:unknown)=>T|null,key:(v:T)=>string):IamPage<T>{
  if(!isObject(x)||x.page!==page||x.size!==20||!integer(x.totalElements)||!integer(x.totalPages))throw new IamFailure('invalid-response');
  const items=parsedList(x.items,parse,key);
  if(items.length>20)throw new IamFailure('invalid-response');
  return {items,page,size:20,totalElements:x.totalElements,totalPages:x.totalPages};
}
function scopeRow(x:unknown):WarehouseScope|null{
  if(!isObject(x)||!isUuid(x.warehouseId)||!isUuid(x.userId)||(x.state!=='ACTIVE'&&x.state!=='REVOKED')||typeof x.warehouseStatus!=='string'||!integer(x.rowVersion))return null;
  return {warehouseId:x.warehouseId,userId:x.userId,state:x.state,warehouseStatus:x.warehouseStatus,rowVersion:x.rowVersion};
}
function nullableString(x:unknown):x is string|null{return x===null||typeof x==='string';}
function customerSummary(x:unknown):CustomerSummary|null{
  if(!isObject(x)||!isUuid(x.id)||(x.type!=='PERSON'&&x.type!=='COMPANY')||!nullableString(x.companyLabel)||!nullableString(x.regionZoneId)||(x.status!=='ACTIVE'&&x.status!=='ARCHIVED')||!dateTime(x.createdAt)||!integer(x.rowVersion))return null;
  if(x.type==='PERSON'&&x.companyLabel!==null)return null;
  return {id:x.id,type:x.type,companyLabel:x.companyLabel,regionZoneId:x.regionZoneId,status:x.status,createdAt:x.createdAt,rowVersion:x.rowVersion};
}
function company(x:unknown,tenantId:string,id?:string):Company|null{
  if(!isObject(x)||x.tenantId!==tenantId||!isUuid(x.id)||(id!==undefined&&x.id!==id)||(x.type!=='COMPANY'&&x.type!=='PERSON')||typeof x.name!=='string'||!x.name.trim()||!nullableString(x.regionZoneId)||!nullableString(x.katoCode)||x.status!=='ACTIVE'||!integer(x.rowVersion)||!(x.primaryCategoryId===null||isUuid(x.primaryCategoryId)))return null;
  return {tenantId,id:x.id,type:x.type,name:x.name,regionZoneId:x.regionZoneId,katoCode:x.katoCode,status:'ACTIVE',rowVersion:x.rowVersion,primaryCategoryId:x.primaryCategoryId};
}
function taskRow(x:unknown,tenantId:string,id?:string):NativeTask|null{
  if(!isObject(x)||x.tenantId!==tenantId||!isUuid(x.id)||(id!==undefined&&x.id!==id)||typeof x.title!=='string'||!isUuid(x.assigneeUserId)||!isUuid(x.createdBy)||typeof x.state!=='string'||!taskStates.some(s=>s===x.state)||!dateTime(x.dueAt)||!integer(x.version))return null;
  return {tenantId,id:x.id,title:x.title,assigneeUserId:x.assigneeUserId,createdBy:x.createdBy,state:x.state as TaskState,dueAt:x.dueAt,version:x.version};
}
function historyRow(x:unknown,objectKey:string,id:string):HistoryRow|null{
  if(!isObject(x)||!isUuid(x.id)||x[objectKey]!==id||typeof x.action!=='string'||!(x.previousVersion===null||integer(x.previousVersion))||!integer(x.newVersion)||!dateTime(x.occurredAt))return null;
  return {id:x.id,action:x.action,previousVersion:x.previousVersion,newVersion:x.newVersion,occurredAt:x.occurredAt};
}
function contactRow(x:unknown,customerId:string):ContactRow|null{
  if(!isObject(x)||!isUuid(x.id)||x.customerId!==customerId||!nullableString(x.name)||!nullableString(x.email)||!nullableString(x.phone)||(x.status!=='ACTIVE'&&x.status!=='ARCHIVED')||!integer(x.rowVersion)||typeof x.primary!=='boolean')return null;
  return {id:x.id,customerId,name:x.name,email:x.email,phone:x.phone,status:x.status,rowVersion:x.rowVersion,primary:x.primary};
}
function interactionRow(x:unknown,tenantId:string,customerId:string):Interaction|null{
  if(!isObject(x)||x.tenantId!==tenantId||x.customerId!==customerId||!isUuid(x.id)||!interactionKinds.some(k=>k===x.kind)||(x.status!=='OPEN'&&x.status!=='COMPLETED'&&x.status!=='CANCELLED')||!integer(x.rowVersion)||!dateTime(x.occurredAt))return null;
  return {tenantId,id:x.id,customerId,kind:x.kind as InteractionKind,status:x.status,rowVersion:x.rowVersion,occurredAt:x.occurredAt};
}
function catalogItem(x:unknown,t:string,id?:string):CatalogItem|null{
  if(!isObject(x)||x.tenantId!==t||!isUuid(x.id)||(id!==undefined&&x.id!==id)||typeof x.sku!=='string'||!nullableString(x.modelCode)||(x.kind!=='PRODUCT'&&x.kind!=='SERVICE')||typeof x.sourceLocale!=='string'||!['ru','kk','en','zh-Hans'].includes(x.sourceLocale)||(x.state!=='DRAFT'&&x.state!=='PUBLISHED'&&x.state!=='ARCHIVED')||!integer(x.rowVersion))return null;
  return {tenantId:t,id:x.id,sku:x.sku,modelCode:x.modelCode,kind:x.kind,sourceLocale:x.sourceLocale,state:x.state,rowVersion:x.rowVersion};
}
function catalogPrice(x:unknown):CatalogPrice|null{
  if(!isObject(x)||!isUuid(x.id)||typeof x.amount!=='number'||!Number.isFinite(x.amount)||x.amount<0||typeof x.currency!=='string'||! /^[A-Z]{3}$/.test(x.currency)||!dateTime(x.validFrom))return null;
  return {id:x.id,amount:x.amount,currency:x.currency,validFrom:x.validFrom};
}
function catalogGroup(x:unknown,kind:CatalogKind):CatalogGroup|null{
  if(!isObject(x)||!isUuid(x.id)||x.kind!==kind||typeof x.code!=='string'||typeof x.label!=='string'||!integer(x.revision)||x.revision<1||!(x.parentId===null||isUuid(x.parentId)))return null;
  return {id:x.id,kind,code:x.code,label:x.label,revision:x.revision,parentId:x.parentId};
}
function catalogCode(s:string):boolean{return /^[A-Z0-9][A-Z0-9._/-]{0,79}$/.test(s);}
function calendarDate(s:unknown):s is string{return typeof s==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(s)&&Number.isFinite(Date.parse(s))&&new Date(s).toISOString().slice(0,10)===s;}
function contractRow(x:unknown,t:string,c:string):ContractRow|null{
  if(!isObject(x)||x.tenantId!==t||x.customerId!==c||!isUuid(x.id)||typeof x.contractCode!=='string'||!calendarDate(x.startsOn)||!(x.endsOn===null||calendarDate(x.endsOn))||(x.status!=='DRAFT'&&x.status!=='ACTIVE'&&x.status!=='CLOSED'&&x.status!=='CANCELLED')||typeof x.expiryIndicator!=='string'||!integer(x.rowVersion))return null;
  return {tenantId:t,customerId:c,id:x.id,contractCode:x.contractCode,startsOn:x.startsOn,endsOn:x.endsOn,status:x.status,expiryIndicator:x.expiryIndicator,rowVersion:x.rowVersion};
}
function storefrontRow(x:unknown,t:string):Storefront|null{
 if(!isObject(x)||x.tenantId!==t||!isUuid(x.id)||typeof x.slug!=='string'||! /^[a-z0-9][a-z0-9-]{2,99}$/.test(x.slug)||(x.state!=='DRAFT'&&x.state!=='PUBLISHED'&&x.state!=='PAUSED')||!integer(x.rowVersion))return null;
 return {tenantId:t,id:x.id,slug:x.slug,state:x.state,rowVersion:x.rowVersion};
}
function offerRow(x:unknown,t:string,item:string):StoreOffer|null{
 if(!isObject(x)||x.tenantId!==t||x.catalogItemId!==item||!isUuid(x.id)||typeof x.title!=='string'||typeof x.unitPrice!=='number'||!Number.isFinite(x.unitPrice)||x.unitPrice<=0||typeof x.currency!=='string'||! /^[A-Z]{3}$/.test(x.currency)||(x.state!=='DRAFT'&&x.state!=='PUBLISHED'&&x.state!=='PAUSED'&&x.state!=='HIDDEN')||!integer(x.rowVersion))return null;
 return {tenantId:t,id:x.id,catalogItemId:item,title:x.title,unitPrice:x.unitPrice,currency:x.currency,state:x.state,rowVersion:x.rowVersion};
}
function commercialContextRow(x:unknown,offerId:string):CommercialContext|null{
 if(!isObject(x)||x.offerId!==offerId||!isUuid(x.id)||!integer(x.revision,1)||typeof x.unitCode!=='string'||!/^[A-Z0-9_]{1,64}$/.test(x.unitCode)||(x.taxBasis!=='TAX_INCLUDED'&&x.taxBasis!=='TAX_EXCLUDED'&&x.taxBasis!=='NONE')||!isUuid(x.approvedBy)||!dateTime(x.approvedAt))return null;
 return {id:x.id,offerId,revision:x.revision,unitCode:x.unitCode,taxBasis:x.taxBasis,approvedBy:x.approvedBy,approvedAt:x.approvedAt};
}
export function buyerPriceConflict(error:unknown):boolean{
 return error instanceof IamFailure&&error.kind==='conflict'&&error.status===409&&error.code==='PRICE_RECONFIRM_REQUIRED';
}
function qrRow(x:unknown,offerId:string):OfferQr|null{
 if(!isObject(x)||x.offerId!==offerId||typeof x.publicRef!=='string'||! /^[A-Za-z0-9_-]{32}$/.test(x.publicRef)||!integer(x.generation)||x.generation<1||(x.state!=='ACTIVE'&&x.state!=='REVOKED')||!integer(x.rowVersion)||!dateTime(x.issuedAt))return null;
 return {offerId,publicRef:x.publicRef,generation:x.generation,state:x.state,rowVersion:x.rowVersion,issuedAt:x.issuedAt};
}
export function publicOfferPath(location:URL,ref:string):string{
 if(!/^[A-Za-z0-9_-]{32}$/.test(ref))throw new IamFailure('invalid');
 return iamBase(location).slice(0,-4)+'public/storefront/offers/'+ref+'?locale=ru';
}
function quantityNumber(x:unknown):x is number{return typeof x==='number'&&Number.isFinite(x)&&Math.abs(x)<=9999999999.9999;}
function stockRow(x:unknown,t:string):StockPosition|null{
 if(!isObject(x)||x.tenantId!==t||!isUuid(x.locationId)||!isUuid(x.itemId)||!quantityNumber(x.onHand)||!quantityNumber(x.reserved)||!quantityNumber(x.available)||x.onHand<0||x.reserved<0||x.available<0||!integer(x.rowVersion))return null;
 return {tenantId:t,locationId:x.locationId,itemId:x.itemId,onHand:x.onHand,reserved:x.reserved,available:x.available,rowVersion:x.rowVersion};
}
function receiptRow(x:unknown,t:string):Receipt|null{
 if(!isObject(x)||x.tenantId!==t||!isUuid(x.id)||!isUuid(x.locationId)||!isUuid(x.itemId)||x.reasonCode!=='RECEIPT'||!quantityNumber(x.delta)||x.delta<=0||!quantityNumber(x.beforeQuantity)||!quantityNumber(x.afterQuantity)||!dateTime(x.recordedAt))return null;
 return {id:x.id,tenantId:t,locationId:x.locationId,itemId:x.itemId,delta:x.delta,beforeQuantity:x.beforeQuantity,afterQuantity:x.afterQuantity,recordedAt:x.recordedAt};
}
function orderRow(x:unknown):OrderSummary|null{
 if(!isObject(x)||!isUuid(x.id)||!orderStates.some(s=>s===x.status)||!quantityNumber(x.totalAmount)||x.totalAmount<0||typeof x.currency!=='string'||! /^[A-Z]{3}$/.test(x.currency)||!dateTime(x.createdAt)||!integer(x.rowVersion))return null;
 return {id:x.id,status:x.status as string,totalAmount:x.totalAmount,currency:x.currency,createdAt:x.createdAt,rowVersion:x.rowVersion};
}
function orderLine(x:unknown):OrderLine|null{
 if(!isObject(x)||!isUuid(x.id)||!isUuid(x.offerId)||!isUuid(x.catalogItemId)||typeof x.titleSnapshot!=='string'||!integer(x.quantity)||x.quantity<1||!quantityNumber(x.unitPriceSnapshot)||x.unitPriceSnapshot<0||typeof x.currency!=='string'||! /^[A-Z]{3}$/.test(x.currency))return null;
 return {id:x.id,offerId:x.offerId,catalogItemId:x.catalogItemId,titleSnapshot:x.titleSnapshot,quantity:x.quantity,unitPriceSnapshot:x.unitPriceSnapshot,currency:x.currency};
}
function reservationRow(x:unknown,t:string,orderId:string):Reservation|null{
 if(!isObject(x)||x.tenantId!==t||x.orderId!==orderId||!isUuid(x.id)||!isUuid(x.orderLineId)||!isUuid(x.locationId)||!isUuid(x.itemId)||!quantityNumber(x.quantity)||x.quantity<=0||(x.state!=='ACTIVE'&&x.state!=='RELEASED'&&x.state!=='FULFILLED')||!dateTime(x.createdAt)||!dateTime(x.updatedAt))return null;
 return {id:x.id,tenantId:t,orderId,orderLineId:x.orderLineId,locationId:x.locationId,itemId:x.itemId,quantity:x.quantity,state:x.state,createdAt:x.createdAt,updatedAt:x.updatedAt};
}
function pickingRow(x:unknown):PickingQueueRow|null{
 if(!isObject(x)||!isUuid(x.orderId)||(x.status!=='CONFIRMED'&&x.status!=='PREPARING'&&x.status!=='READY_FOR_PICKUP'&&x.status!=='REVERSE_PICK_PENDING')||!integer(x.rowVersion)||!integer(x.generation)||!(x.assignee===null||isUuid(x.assignee)))return null;
 return {orderId:x.orderId,status:x.status,rowVersion:x.rowVersion,generation:x.generation,assignee:x.assignee};
}
export function iamBase(location:URL):string {
  if(location.protocol!=='https:'||location.username||location.password||!location.pathname.endsWith('/app/')&&!location.pathname.endsWith('/app/index.html'))throw new IamFailure('denied');
  return new URL('../api/v1/iam/',location).pathname;
}
function statusKind(status:number,mutation:boolean):IamFailureKind {
  switch(status){case 400:case 422:return 'invalid';case 401:return 'unauthenticated';case 403:return 'denied';case 404:return 'not-found';case 409:return 'conflict';case 429:return 'rate-limit';default:return mutation?'unknown-outcome':'unavailable'}
}
export function createNativeIamCandidate(location:URL,transport:typeof fetch=fetch) {
  const base=iamBase(location);
  async function request(path:string,method:'GET'|'POST'|'PUT'|'DELETE',expected:number,body?:unknown,csrf?:string,signal?:AbortSignal):Promise<Response> {
    const headers:Record<string,string>={Accept:'application/json'};
    if(csrf)headers['X-RM-CSRF']=csrf;
    if(body!==undefined)headers['Content-Type']='application/json';
    let r:Response;
    try {r=await transport(((path.startsWith('tenants/')||path.startsWith('reference/kato/')||path.startsWith('buyer/'))?base.slice(0,-4):base)+path,{method,headers,credentials:'same-origin',mode:'same-origin',cache:'no-store',redirect:'error',signal,body:body===undefined?undefined:JSON.stringify(body)});}
    catch {throw new IamFailure(method!=='GET'?'unknown-outcome':'unavailable');}
    if(r.status!==expected){
      let code:'PRICE_RECONFIRM_REQUIRED'|'COMMERCIAL_CONTEXT_NOT_CONFIGURED'|null=null;
      if((r.status===409||r.status===404)&&(r.headers.get('content-type')??'').split(';')[0]?.trim()==='application/problem+json'){
        try{const problem:unknown=await r.json();if(isObject(problem)){if(r.status===409&&problem.code==='PRICE_RECONFIRM_REQUIRED')code='PRICE_RECONFIRM_REQUIRED';if(r.status===404&&problem.code==='COMMERCIAL_CONTEXT_NOT_CONFIGURED')code='COMMERCIAL_CONTEXT_NOT_CONFIGURED';}}catch{/* untyped response remains a failure */}
      }
      throw new IamFailure(r.ok?(method!=='GET'?'unknown-outcome':'invalid-response'):statusKind(r.status,method!=='GET'),r.status,code);
    }
    return r;
  }
  async function json(r:Response,mutation=false):Promise<unknown>{try{return await r.json()}catch{throw new IamFailure(mutation?'unknown-outcome':'invalid-response',r.status)}}
  async function post(path:string,status:number,body?:unknown,signal?:AbortSignal,method:'POST'|'PUT'|'DELETE'='POST'){
    const csrf=await json(await request('auth/csrf','GET',200,undefined,undefined,signal));
    if(!isObject(csrf)||csrf.headerName!=='X-RM-CSRF'||typeof csrf.token!=='string'||!csrf.token.trim())throw new IamFailure('invalid-response');
    return request(path,method,status,body,csrf.token,signal);
  }
  let busy=false;
  async function exclusive<T>(work:()=>Promise<T>):Promise<T>{
    if(busy)throw new IamFailure('conflict');
    busy=true;try{return await work()}finally{busy=false}
  }
  async function emailCommand(path:string,email:string,signal?:AbortSignal):Promise<void>{
    if(!email.trim()||email.length>320)throw new IamFailure('invalid');
    await exclusive(()=>post(path,202,{email:email.trim()},signal));
  }
  async function proofCommand(path:string,value:IdentityProof,signal?:AbortSignal):Promise<void>{
    if(!isUuid(value.challengeId)||!value.proof.trim()||value.proof.length<32||value.proof.length>256||
      value.password.length<15||value.password.length>256)throw new IamFailure('invalid');
    const payload={challengeId:value.challengeId,proof:value.proof,password:value.password};
    await exclusive(()=>post(path,204,payload,signal));
  }
  function tenantPath(tenantId:string):string{
    if(!isUuid(tenantId))throw new IamFailure('invalid');
    return 'tenants/'+tenantId+'/iam/';
  }
  function rolePath(tenantId:string,roleId:string):string{
    if(!isUuid(roleId))throw new IamFailure('invalid');
    return tenantPath(tenantId)+'roles/'+roleId;
  }
  function pageQuery(page:number):string{
    if(!integer(page)||page>2147483647)throw new IamFailure('invalid');
    return 'page='+page+'&size=20';
  }
  function domainPath(tenantId:string,domain:'crm/customers'|'crm/contacts'|'crm/interactions'|'crm/contracts'|'tasks'|'catalog/items'|'catalog/groups'|'storefront'|'storefront/offers'|'inventory'|'sales/orders',id?:string){
    if(!isUuid(tenantId)||(id!==undefined&&!isUuid(id)))throw new IamFailure('invalid');
    return 'tenants/'+tenantId+'/'+domain+(id===undefined?'':'/'+id);
  }
  function validateName(name:string){if(typeof name!=='string'||!name.trim()||name.trim().length>200)throw new IamFailure('invalid');}
  function validateKey(key:string){if(typeof key!=='string'||!/^[A-Za-z0-9_-]{8,100}$/.test(key))throw new IamFailure('invalid');}
  return {
    async customers(tenantId:string,page:number,filter:CustomerFilter={},signal?:AbortSignal):Promise<IamPage<CustomerSummary>>{
      const q=new URLSearchParams(pageQuery(page));
      if(filter.type!==undefined){if(filter.type!=='PERSON'&&filter.type!=='COMPANY')throw new IamFailure('invalid');q.set('type',filter.type);}
      if(filter.status!==undefined){if(filter.status!=='ACTIVE'&&filter.status!=='ARCHIVED')throw new IamFailure('invalid');q.set('status',filter.status);}
      if(filter.companyNameContains!==undefined){if(filter.companyNameContains.length>100)throw new IamFailure('invalid');if(filter.companyNameContains.trim())q.set('companyNameContains',filter.companyNameContains.trim());}
      return pageResult(await json(await request(domainPath(tenantId,'crm/customers')+'?'+q,'GET',200,undefined,undefined,signal)),page,customerSummary,c=>c.id);
    },
    async company(tenantId:string,id:string,signal?:AbortSignal):Promise<Company>{
      const v=company(await json(await request(domainPath(tenantId,'crm/customers',id),'GET',200,undefined,undefined,signal)),tenantId,id);
      if(!v||v.type!=='COMPANY')throw new IamFailure('invalid-response');return v;
    },
    async saveCompany(tenantId:string,name:string,previous:Company|null,signal?:AbortSignal):Promise<Company>{
      validateName(name);
      if(previous&&(previous.tenantId!==tenantId||previous.type!=='COMPANY'||previous.status!=='ACTIVE'||!integer(previous.rowVersion)||!(previous.katoCode===null||/^[0-9]{9}$/.test(previous.katoCode))))throw new IamFailure('invalid');
      const path=previous?domainPath(tenantId,'crm/customers',previous.id)+'/company':domainPath(tenantId,'crm/customers')+'/companies';
      const body=previous?{name:name.trim(),katoCode:previous.katoCode,expectedVersion:previous.rowVersion}:{name:name.trim(),katoCode:null};
      return exclusive(async()=>{
        const result=company(await json(await post(path,previous?200:201,body,signal,previous?'PUT':'POST'),true),tenantId,previous?.id);
        if(!result||result.type!=='COMPANY'||result.name!==name.trim()||(previous?result.rowVersion!==previous.rowVersion+1:result.rowVersion!==0))throw new IamFailure('unknown-outcome');
        return result;
      });
    },
    async myUserId(signal?:AbortSignal):Promise<string>{
      const v=await json(await request('me/profile','GET',200,undefined,undefined,signal));
      if(!isObject(v)||!isUuid(v.userId))throw new IamFailure('invalid-response');return v.userId;
    },
    async tasks(tenantId:string,offset:number,state?:TaskState,signal?:AbortSignal):Promise<NativeTask[]>{
      if(!integer(offset)||offset>100000||state!==undefined&&!taskStates.includes(state))throw new IamFailure('invalid');
      const q=new URLSearchParams({limit:'20',offset:String(offset)});if(state)q.set('state',state);
      const rows=parsedList(await json(await request(domainPath(tenantId,'tasks')+'?'+q,'GET',200,undefined,undefined,signal)),x=>taskRow(x,tenantId),t=>t.id);
      if(rows.length>20||state&&rows.some(t=>t.state!==state))throw new IamFailure('invalid-response');return rows;
    },
    async task(tenantId:string,id:string,signal?:AbortSignal):Promise<NativeTask>{
      const v=taskRow(await json(await request(domainPath(tenantId,'tasks',id),'GET',200,undefined,undefined,signal)),tenantId,id);
      if(!v)throw new IamFailure('invalid-response');return v;
    },
    async createOwnTask(tenantId:string,userId:string,title:TaskTitle,dueAt:string,requestKey:string,signal?:AbortSignal):Promise<NativeTask>{
      if(!isUuid(userId)||!taskTitles.includes(title)||!dateTime(dueAt))throw new IamFailure('invalid');validateKey(requestKey);
      return exclusive(async()=>{
        const v=taskRow(await json(await post(domainPath(tenantId,'tasks'),200,{title,assigneeUserId:userId,dueAt,requestKey},signal),true),tenantId);
        if(!v||v.assigneeUserId!==userId||v.createdBy!==userId||v.title!==title||Date.parse(v.dueAt)!==Date.parse(dueAt))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async moveTask(tenantId:string,task:NativeTask,action:TaskMove,requestKey:string,signal?:AbortSignal):Promise<NativeTask>{
      if(!Object.prototype.hasOwnProperty.call(taskTransitions,action)||task.tenantId!==tenantId||!integer(task.version)||task.state!==taskTransitions[action][0])throw new IamFailure('invalid');validateKey(requestKey);
      return exclusive(async()=>{
        const v=taskRow(await json(await post(domainPath(tenantId,'tasks',task.id)+'/'+action,200,{expectedVersion:task.version,requestKey},signal),true),tenantId,task.id);
        if(!v||v.assigneeUserId!==task.assigneeUserId||v.state!==taskTransitions[action][1]||v.version!==task.version+1)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async customer(tenantId:string,id:string,type:'COMPANY'|'PERSON',signal?:AbortSignal):Promise<Company>{
      const v=company(await json(await request(domainPath(tenantId,'crm/customers',id),'GET',200,undefined,undefined,signal)),tenantId,id);
      if(!v||v.type!==type)throw new IamFailure('invalid-response');return v;
    },
    async savePerson(tenantId:string,name:string,previous:Company|null,signal?:AbortSignal):Promise<Company>{
      validateName(name);
      if(previous&&(previous.tenantId!==tenantId||previous.type!=='PERSON'||previous.status!=='ACTIVE'||!integer(previous.rowVersion)))throw new IamFailure('invalid');
      const path=previous?domainPath(tenantId,'crm/customers',previous.id)+'/person':domainPath(tenantId,'crm/customers')+'/persons';
      const body=previous?{name:name.trim(),katoCode:previous.katoCode,expectedVersion:previous.rowVersion}:{name:name.trim(),katoCode:null};
      return exclusive(async()=>{
        const v=company(await json(await post(path,previous?200:201,body,signal,previous?'PUT':'POST'),true),tenantId,previous?.id);
        if(!v||v.type!=='PERSON'||v.name!==name.trim()||v.rowVersion!==(previous?previous.rowVersion+1:0))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async customerHistory(tenantId:string,id:string):Promise<HistoryRow[]>{
      return parsedList(await json(await request(domainPath(tenantId,'crm/customers',id)+'/history?limit=50','GET',200)),x=>historyRow(x,'customerId',id),x=>x.id);
    },
    async customerLifecycle(tenantId:string,row:CustomerSummary,restore:boolean):Promise<void>{
      if(!integer(row.rowVersion)||row.status!==(restore?'ARCHIVED':'ACTIVE'))throw new IamFailure('invalid');
      await exclusive(()=>post(domainPath(tenantId,'crm/customers',row.id)+(restore?'/restore':'/archive'),204,{expectedVersion:row.rowVersion}));
    },
    async customerStatus(tenantId:string,id:string):Promise<'ACTIVE'|'ARCHIVED'>{
      const v=await json(await request(domainPath(tenantId,'crm/customers',id)+'/status','GET',200));
      if(v!=='ACTIVE'&&v!=='ARCHIVED')throw new IamFailure('invalid-response');return v;
    },
    async contacts(tenantId:string,customerId:string,page=0):Promise<IamPage<ContactRow>>{
      if(!isUuid(customerId))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(tenantId,'crm/contacts')+'?customerId='+customerId+'&'+pageQuery(page),'GET',200)),page,x=>contactRow(x,customerId),x=>x.id);
    },
    async saveContact(tenantId:string,customerId:string,name:string,email:string|null,phone:string|null,old:ContactRow|null):Promise<ContactRow>{
      validateName(name);if(!isUuid(customerId)||(email!==null&&email.length>320)||(phone!==null&&phone.length>50)||old&&(old.customerId!==customerId||old.status!=='ACTIVE'||!integer(old.rowVersion)))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=await json(await post(domainPath(tenantId,'crm/contacts',old?.id),old?200:201,old?{name:name.trim(),email,phone,expectedVersion:old.rowVersion}:{customerId,name:name.trim(),email,phone},undefined,old?'PUT':'POST'),true);
        const row=contactRow(v,customerId);
        if(!isObject(v)||v.tenantId!==tenantId||!row||(old&&row.id!==old.id)||row.status!=='ACTIVE'||row.rowVersion!==(old?old.rowVersion+1:0))throw new IamFailure('unknown-outcome');return row;
      });
    },
    async contactLifecycle(tenantId:string,row:ContactRow,restore:boolean):Promise<void>{
      if(!integer(row.rowVersion)||row.status!==(restore?'ARCHIVED':'ACTIVE'))throw new IamFailure('invalid');
      await exclusive(()=>post(domainPath(tenantId,'crm/contacts',row.id)+(restore?'/restore':'/archive'),204,{expectedVersion:row.rowVersion}));
    },
    async interactions(tenantId:string,customerId:string,page=0):Promise<IamPage<Interaction>>{
      if(!isUuid(customerId))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(tenantId,'crm/interactions')+'?customerId='+customerId+'&'+pageQuery(page),'GET',200)),page,x=>interactionRow(x,tenantId,customerId),x=>x.id);
    },
    async recordInteraction(tenantId:string,customerId:string,kind:InteractionKind,occurredAt:string,key:string):Promise<Interaction>{
      if(!isUuid(customerId)||!interactionKinds.includes(kind)||!dateTime(occurredAt))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=interactionRow(await json(await post(domainPath(tenantId,'crm/interactions'),200,{customerId,contactId:null,kind,responsibleUserId:null,occurredAt,nextActionAt:null,requestKey:key}),true),tenantId,customerId);
        if(!v||v.kind!==kind||v.status!=='OPEN')throw new IamFailure('unknown-outcome');return v;
      });
    },
    async createFollowup(tenantId:string,interaction:Interaction,actor:string,title:TaskTitle,dueAt:string,key:string):Promise<NativeTask>{
      if(interaction.tenantId!==tenantId||interaction.status!=='OPEN'||!isUuid(actor)||!taskTitles.includes(title)||!dateTime(dueAt))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=taskRow(await json(await post(domainPath(tenantId,'crm/interactions',interaction.id)+'/tasks',200,{title,assigneeUserId:actor,dueAt,requestKey:key}),true),tenantId);
        if(!v||v.assigneeUserId!==actor||v.createdBy!==actor||v.title!==title||Date.parse(v.dueAt)!==Date.parse(dueAt))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async taskLink(tenantId:string,id:string):Promise<TaskLink|null>{
      try{const v=await json(await request(domainPath(tenantId,'tasks',id)+'/crm-link','GET',200));
        if(v===null)return null;
        if(!isObject(v)||v.tenantId!==tenantId||v.taskId!==id||!isUuid(v.interactionId))throw new IamFailure('invalid-response');return {tenantId,taskId:id,interactionId:v.interactionId};
      }catch(e){if(e instanceof IamFailure&&e.kind==='not-found')return null;throw e;}
    },
    async taskHistory(tenantId:string,id:string,manager=false):Promise<HistoryRow[]>{
      if(!isUuid(id))throw new IamFailure('invalid');
      return parsedList(await json(await request(domainPath(tenantId,'tasks')+(manager?'/manager/':'/')+id+'/history?limit=20','GET',200)),x=>historyRow(x,'taskId',id),x=>x.id);
    },
    async managerTasks(tenantId:string,offset:number,state?:TaskState):Promise<NativeTask[]>{
      if(!integer(offset)||offset>100000||state!==undefined&&!taskStates.includes(state))throw new IamFailure('invalid');
      const q=new URLSearchParams({limit:'20',offset:String(offset)});if(state)q.set('state',state);
      const rows=parsedList(await json(await request(domainPath(tenantId,'tasks')+'/manager?'+q,'GET',200)),x=>taskRow(x,tenantId),t=>t.id);
      if(rows.length>20||state&&rows.some(t=>t.state!==state))throw new IamFailure('invalid-response');return rows;
    },
    async managerTask(tenantId:string,id:string):Promise<NativeTask>{
      if(!isUuid(id))throw new IamFailure('invalid');
      const v=taskRow(await json(await request(domainPath(tenantId,'tasks')+'/manager/'+id,'GET',200)),tenantId,id);if(!v)throw new IamFailure('invalid-response');return v;
    },
    async rescheduleTask(tenantId:string,old:NativeTask,dueAt:string,key:string):Promise<NativeTask>{
      if(old.tenantId!==tenantId||!integer(old.version)||!['OPEN','IN_PROGRESS','BLOCKED'].includes(old.state)||!dateTime(dueAt)||Date.parse(old.dueAt)===Date.parse(dueAt))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=taskRow(await json(await post(domainPath(tenantId,'tasks',old.id)+'/due-at',200,{dueAt,expectedVersion:old.version,requestKey:key},undefined,'PUT'),true),tenantId,old.id);
        if(!v||v.version!==old.version+1||v.state!==old.state||Date.parse(v.dueAt)!==Date.parse(dueAt))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async reportingLine(tenantId:string,userId:string):Promise<string|null>{
      if(!isUuid(userId))throw new IamFailure('invalid');
      const v=await json(await request('tenants/'+tenantPath(tenantId).split('/')[1]+'/employees/'+userId+'/manager','GET',200));
      if(!isObject(v)||v.employeeId!==userId||!(v.managerId===null||isUuid(v.managerId))||!integer(v.rowVersion))throw new IamFailure('invalid-response');return v.managerId;
    },
    async createAssignedTask(tenantId:string,actor:string,assignee:string,title:TaskTitle,dueAt:string,key:string):Promise<NativeTask>{
      if(!isUuid(actor)||!isUuid(assignee)||!taskTitles.includes(title)||!dateTime(dueAt))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=taskRow(await json(await post(domainPath(tenantId,'tasks'),200,{title,assigneeUserId:assignee,dueAt,requestKey:key}),true),tenantId);
        if(!v||v.createdBy!==actor||v.assigneeUserId!==assignee||v.title!==title||Date.parse(v.dueAt)!==Date.parse(dueAt))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async katoRegions():Promise<KatoRegion[]>{
      return parsedList(await json(await request('reference/kato/regions','GET',200)),x=>{
        if(!isObject(x)||typeof x.code!=='string'||!/^\d{9}$/.test(x.code)||typeof x.nameRus!=='string'||typeof x.nameKaz!=='string'||!integer(x.level)||x.level>3)return null;
        return {code:x.code,nameRus:x.nameRus,nameKaz:x.nameKaz,level:x.level};
      },r=>r.code);
    },
    async saveCustomerRegion(t:string,name:string,type:'PERSON'|'COMPANY',old:Company|null,katoCode:string|null):Promise<Company>{
      validateName(name);
      if(katoCode!==null&&!/^\d{9}$/.test(katoCode)||old&&(old.tenantId!==t||old.type!==type||old.status!=='ACTIVE'||!integer(old.rowVersion)))throw new IamFailure('invalid');
      const suffix=type==='PERSON'?'person':'company';
      const path=old?domainPath(t,'crm/customers',old.id)+'/'+suffix:domainPath(t,'crm/customers')+(type==='PERSON'?'/persons':'/companies');
      return exclusive(async()=>{
        const v=company(await json(await post(path,old?200:201,old?{name:name.trim(),katoCode,expectedVersion:old.rowVersion}:{name:name.trim(),katoCode},undefined,old?'PUT':'POST'),true),t,old?.id);
        if(!v||v.type!==type||v.name!==name.trim()||v.katoCode!==katoCode||v.rowVersion!==(old?old.rowVersion+1:0))throw new IamFailure('unknown-outcome');return v;
      });
    },
    async contracts(t:string,c:string,asOf:string,page=0):Promise<IamPage<ContractRow>>{
      if(!isUuid(c)||!calendarDate(asOf))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(t,'crm/contracts')+'?customerId='+c+'&asOf='+asOf+'&warningDays=30&'+pageQuery(page),'GET',200)),page,x=>contractRow(x,t,c),r=>r.id);
    },
    async createContract(t:string,c:string,code:string,startsOn:string,endsOn:string|null,asOf:string):Promise<ContractRow>{
      if(!isUuid(c)||!/^[A-Za-z0-9][A-Za-z0-9_./-]{0,79}$/.test(code)||!calendarDate(startsOn)||endsOn!==null&&(!calendarDate(endsOn)||endsOn<startsOn)||!calendarDate(asOf))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=contractRow(await json(await post(domainPath(t,'crm/contracts'),201,{customerId:c,code,startsOn,endsOn,asOf}),true),t,c);
        if(!v||v.status!=='DRAFT'||v.contractCode!==code||v.rowVersion!==0)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async contract(t:string,c:string,id:string,asOf:string):Promise<ContractRow>{
      if(!calendarDate(asOf))throw new IamFailure('invalid');
      const v=contractRow(await json(await request(domainPath(t,'crm/contracts',id)+'?asOf='+asOf+'&warningDays=30','GET',200)),t,c);
      if(!v||v.id!==id)throw new IamFailure('invalid-response');return v;
    },
    async taskQueue(t:string,after:string|null=null):Promise<TaskQueue>{
      if(after!==null&&!isUuid(after))throw new IamFailure('invalid');
      const v=await json(await request(domainPath(t,'tasks')+'/manager/queue?limit=20'+(after?'&afterId='+after:''),'GET',200));
      if(!isObject(v)||!(v.nextAfterId===null||isUuid(v.nextAfterId)))throw new IamFailure('invalid-response');
      const items=parsedList(v.items,x=>taskRow(x,t),x=>x.id);
      if(items.length>20||items.some(x=>x.state!=='QUEUED')||(v.nextAfterId!==null&&(v.nextAfterId===after||v.nextAfterId!==items.at(-1)?.id)))throw new IamFailure('invalid-response');
      return {items,nextAfterId:v.nextAfterId};
    },
    async catalog(t:string,page:number,filter:CatalogFilter={}):Promise<IamPage<CatalogItem>>{
      const q=new URLSearchParams(pageQuery(page));
      if(filter.kind){if(!['PRODUCT','SERVICE'].includes(filter.kind))throw new IamFailure('invalid');q.set('kind',filter.kind);}
      if(filter.state){if(!['DRAFT','PUBLISHED','ARCHIVED'].includes(filter.state))throw new IamFailure('invalid');q.set('state',filter.state);}
      if(filter.sku){if(!catalogCode(filter.sku))throw new IamFailure('invalid');q.set('sku',filter.sku);}
      return pageResult(await json(await request(domainPath(t,'catalog/items')+'?'+q,'GET',200)),page,x=>catalogItem(x,t),r=>r.id);
    },
    async catalogDetail(t:string,id:string,asOf:string):Promise<CatalogDetails>{
      if(!dateTime(asOf))throw new IamFailure('invalid');
      const v=await json(await request(domainPath(t,'catalog/items',id)+'?asOf='+encodeURIComponent(asOf),'GET',200));
      if(!isObject(v)||typeof v.sourceName!=='string')throw new IamFailure('invalid-response');
      const item=catalogItem(v.item,t,id),price=v.effectivePrice===null?null:catalogPrice(v.effectivePrice);
      if(!item||(v.effectivePrice!==null&&!price))throw new IamFailure('invalid-response');
      let assignment:CatalogAssignment|null=null;
      if(v.groupAssignment!==null){const g=v.groupAssignment;if(!isObject(g)||g.itemId!==id||!integer(g.revision))throw new IamFailure('invalid-response');if(g.revision===0&&g.groupId===null)assignment=null;else{if(g.revision<1||!isUuid(g.groupId))throw new IamFailure('invalid-response');assignment={itemId:id,groupId:g.groupId,revision:g.revision};}}
      return {item,sourceName:v.sourceName,effectivePrice:price,groupAssignment:assignment};
    },
    async catalogPrices(t:string,id:string,page=0):Promise<IamPage<CatalogPrice>>{
      return pageResult(await json(await request(domainPath(t,'catalog/items',id)+'/prices?'+pageQuery(page),'GET',200)),page,catalogPrice,x=>x.id);
    },
    async catalogGroups(t:string,kind:CatalogKind,page=0):Promise<IamPage<CatalogGroup>>{
      if(!['PRODUCT','SERVICE'].includes(kind))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(t,'catalog/groups')+'?kind='+kind+'&currentOnly=true&'+pageQuery(page),'GET',200)),page,x=>catalogGroup(x,kind),r=>r.id);
    },
    async createCatalog(t:string,d:CatalogDraft):Promise<CatalogItem>{
      if(!catalogCode(d.sku)||!['PRODUCT','SERVICE'].includes(d.kind)||!['ru','kk','en','zh-Hans'].includes(d.locale)||!d.sourceName.trim()||d.sourceName.trim().length>240||d.modelCode!==null&&!catalogCode(d.modelCode))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=catalogItem(await json(await post(domainPath(t,'catalog/items'),201,d),true),t);
        if(!v||v.sku!==d.sku||v.kind!==d.kind||v.sourceLocale!==d.locale||v.state!=='DRAFT'||v.rowVersion!==0)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async createRootGroup(t:string,kind:CatalogKind,code:string,label:string):Promise<CatalogGroup>{
      if(!catalogCode(code)||!['PRODUCT','SERVICE'].includes(kind)||!label.trim()||label.trim().length>240)throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=catalogGroup(await json(await post(domainPath(t,'catalog/groups'),200,{kind,code,label:label.trim(),parentId:null,expectedRevision:0}),true),kind);
        if(!v||v.code!==code||v.label!==label.trim()||v.revision!==1||v.parentId!==null)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async catalogGroup(t:string,kind:CatalogKind,id:string):Promise<CatalogGroup>{
      const v=catalogGroup(await json(await request(domainPath(t,'catalog/groups',id),'GET',200)),kind);
      if(!v||v.id!==id)throw new IamFailure('invalid-response');return v;
    },
    async addCatalogPrice(t:string,old:CatalogItem,amount:string,currency:string,validFrom:string):Promise<CatalogItem>{
      // Conservative numeric subset: at most 10 integer digits and four decimal places.
      if(old.tenantId!==t||old.state==='ARCHIVED'||!integer(old.rowVersion)||!/^\d{1,10}(\.\d{1,4})?$/.test(amount)||! /^[A-Z]{3}$/.test(currency)||!dateTime(validFrom))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=catalogItem(await json(await post(domainPath(t,'catalog/items',old.id)+'/prices',200,{amount:Number(amount),currency,validFrom,expectedVersion:old.rowVersion}),true),t,old.id);
        if(!v||v.state!==old.state||v.rowVersion!==old.rowVersion+1)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async catalogHistory(t:string,id:string):Promise<CatalogEvent[]>{
      return parsedList(await json(await request(domainPath(t,'catalog/items',id)+'/history?limit=50','GET',200)),x=>{
        if(!isObject(x)||!isUuid(x.id)||typeof x.action!=='string'||!integer(x.revision)||!dateTime(x.occurredAt))return null;
        return {id:x.id,action:x.action,revision:x.revision,occurredAt:x.occurredAt};
      },r=>r.id);
    },
    async changeCatalog(t:string,old:CatalogItem,change:CatalogChange):Promise<CatalogItem>{
      if(old.tenantId!==t||!integer(old.rowVersion)||old.state==='ARCHIVED')throw new IamFailure('invalid');
      let suffix:string,body:unknown,method:'PUT'|'POST'='PUT',target:CatalogState=old.state;
      if(change.kind==='model'){
        if(old.state!=='DRAFT'||change.modelCode!==null&&!catalogCode(change.modelCode))throw new IamFailure('invalid');
        suffix='model';body={modelCode:change.modelCode,expectedVersion:old.rowVersion};
      }else if(change.kind==='source-name'){
        if(old.state!=='DRAFT'||!change.name.trim()||change.name.trim().length>240)throw new IamFailure('invalid');
        suffix='translation';body={locale:old.sourceLocale,name:change.name.trim(),expectedVersion:old.rowVersion};
      }else{
        if(change.kind==='publish'&&old.state!=='DRAFT')throw new IamFailure('invalid');
        suffix=change.kind;body={expectedVersion:old.rowVersion};method='POST';target=change.kind==='publish'?'PUBLISHED':'ARCHIVED';
      }
      return exclusive(async()=>{
        const v=catalogItem(await json(await post(domainPath(t,'catalog/items',old.id)+'/'+suffix,200,body,undefined,method),true),t,old.id);
        if(!v||v.state!==target||v.rowVersion!==old.rowVersion+1||change.kind==='model'&&v.modelCode!==change.modelCode)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async assignCatalogGroup(t:string,old:CatalogDetails,group:CatalogGroup):Promise<CatalogAssignment>{
      if(old.item.tenantId!==t||old.item.state==='ARCHIVED'||group.kind!==old.item.kind||!isUuid(group.id))throw new IamFailure('invalid');
      const revision=old.groupAssignment?.revision??0;
      return exclusive(async()=>{
        const v=await json(await post(domainPath(t,'catalog/groups')+'/items/'+old.item.id+'/assignment',200,{groupId:group.id,expectedRevision:revision},undefined,'PUT'),true);
        if(!isObject(v)||v.itemId!==old.item.id||v.groupId!==group.id||v.revision!==revision+1)throw new IamFailure('unknown-outcome');
        return {itemId:old.item.id,groupId:group.id,revision:revision+1};
      });
    },
    async storefronts(t:string):Promise<Storefront[]>{
      const rows=parsedList(await json(await request(domainPath(t,'storefront'),'GET',200)),x=>storefrontRow(x,t),x=>x.id);
      if(rows.length>1)throw new IamFailure('invalid-response');return rows;
    },
    async createStorefront(t:string,slug:string):Promise<Storefront>{
      if(!/^[a-z0-9][a-z0-9-]{2,99}$/.test(slug))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=storefrontRow(await json(await post(domainPath(t,'storefront'),201,{slug}),true),t);
        if(!v||v.slug!==slug||v.state!=='DRAFT'||v.rowVersion!==0)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async changeStorefront(t:string,old:Storefront,publish:boolean):Promise<Storefront>{
      if(old.tenantId!==t||old.state===(publish?'PUBLISHED':'PAUSED')||!publish&&old.state!=='PUBLISHED')throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=storefrontRow(await json(await post(domainPath(t,'storefront',old.id)+(publish?'/publish':'/pause'),200,{expectedVersion:old.rowVersion}),true),t);
        if(!v||v.id!==old.id||v.state!==(publish?'PUBLISHED':'PAUSED')||v.rowVersion!==old.rowVersion+1)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async storeOffers(t:string,item:string,page=0):Promise<IamPage<StoreOffer>>{
      if(!isUuid(item))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(t,'storefront/offers')+'?catalogItemId='+item+'&'+pageQuery(page),'GET',200)),page,x=>offerRow(x,t,item),x=>x.id);
    },
    async storeOffer(t:string,item:string,id:string):Promise<StoreOffer>{
      const v=offerRow(await json(await request(domainPath(t,'storefront/offers',id),'GET',200)),t,item);
      if(!v||v.id!==id)throw new IamFailure('invalid-response');return v;
    },
    async createStoreOffer(t:string,item:string,title:string,amount:string):Promise<StoreOffer>{
      if(!isUuid(item)||!title.trim()||title.trim().length>240||!/^\d{1,10}(\.\d{1,4})?$/.test(amount)||Number(amount)<=0)throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=offerRow(await json(await post(domainPath(t,'storefront/offers'),201,{catalogItemId:item,title:title.trim(),amount:Number(amount),currency:'KZT'}),true),t,item);
        if(!v||v.state!=='DRAFT'||v.rowVersion!==0||v.title!==title.trim()||v.unitPrice!==Number(amount)||v.currency!=='KZT')throw new IamFailure('unknown-outcome');return v;
      });
    },
    async changeStoreOffer(t:string,old:StoreOffer,action:'publish'|'pause'|'hide'):Promise<StoreOffer>{
      const target=action==='publish'?'PUBLISHED':action==='pause'?'PAUSED':'HIDDEN';
      if(old.tenantId!==t||old.state===target||action==='publish'&&old.currency!=='KZT'||action!=='publish'&&old.state==='DRAFT')throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=offerRow(await json(await post(domainPath(t,'storefront/offers',old.id)+'/'+action,200,{expectedVersion:old.rowVersion}),true),t,old.catalogItemId);
        if(!v||v.id!==old.id||v.state!==target||v.rowVersion!==old.rowVersion+1)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async offerCommercialContext(t:string,id:string):Promise<CommercialContext|null>{
      try{
        const v=commercialContextRow(await json(await request(domainPath(t,'storefront/offers',id)+'/commercial-context','GET',200)),id);
        if(!v)throw new IamFailure('invalid-response');return v;
      }catch(e){if(e instanceof IamFailure&&e.status===404&&e.code==='COMMERCIAL_CONTEXT_NOT_CONFIGURED')return null;throw e;}
    },
    async confirmCommercialContext(t:string,offer:StoreOffer,old:CommercialContext|null,unitCode:string,taxBasis:TaxBasis):Promise<CommercialContext>{
      if(offer.tenantId!==t||offer.currency!=='KZT'||old&&old.offerId!==offer.id||!/^[A-Z0-9_]{1,64}$/.test(unitCode)||!['TAX_INCLUDED','TAX_EXCLUDED','NONE'].includes(taxBasis))throw new IamFailure('invalid');
      const revision=old?.revision??0,same=old?.unitCode===unitCode&&old.taxBasis===taxBasis;
      return exclusive(async()=>{
        const v=commercialContextRow(await json(await post(domainPath(t,'storefront/offers',offer.id)+'/commercial-context',200,{expectedOfferVersion:offer.rowVersion,expectedContextRevision:revision,unitCode,taxBasis},undefined,'PUT'),true),offer.id);
        if(!v||v.revision!==(same?revision:revision+1)||v.unitCode!==unitCode||v.taxBasis!==taxBasis||same&&v.id!==old?.id)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async reprintOfferQr(t:string,id:string):Promise<OfferQr>{
      const v=qrRow(await json(await request(domainPath(t,'storefront/offers',id)+'/qr','GET',200)),id);
      if(!v||v.state!=='ACTIVE')throw new IamFailure('invalid-response');return v;
    },
    async offerQrStatus(t:string,id:string):Promise<OfferQr|null>{
      const rows=parsedList(await json(await request(domainPath(t,'storefront/offers',id)+'/qr/status','GET',200)),x=>qrRow(x,id),x=>x.publicRef);
      if(rows.length>1)throw new IamFailure('invalid-response');return rows[0]??null;
    },
    async changeOfferQr(t:string,offer:StoreOffer,old:OfferQr|null,action:'issue'|'revoke'|'reissue',key:string):Promise<OfferQr>{
      validateKey(key);
      if(offer.tenantId!==t||old&&old.offerId!==offer.id||action==='issue'&&old!==null||action==='revoke'&&old?.state!=='ACTIVE'||action==='reissue'&&old?.state!=='REVOKED'||action!=='revoke'&&(offer.state!=='PUBLISHED'||offer.currency!=='KZT'))throw new IamFailure('invalid');
      const body=action==='issue'?{expectedVersion:offer.rowVersion,requestKey:key}:{expectedVersion:action==='revoke'?old!.rowVersion:offer.rowVersion,expectedGeneration:old!.generation,requestKey:key};
      return exclusive(async()=>{
        const v=qrRow(await json(await post(domainPath(t,'storefront/offers',offer.id)+'/qr'+(action==='issue'?'':'/'+action),200,body),true),offer.id);
        if(!v||v.generation!==(action==='issue'?1:action==='reissue'?old!.generation+1:old!.generation)||v.state!==(action==='revoke'?'REVOKED':'ACTIVE')||action==='revoke'&&(v.publicRef!==old!.publicRef||v.rowVersion!==old!.rowVersion+1)||action==='reissue'&&v.publicRef===old!.publicRef)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async changeContract(t:string,old:ContractRow,asOf:string,change:ContractChange):Promise<ContractRow>{
      if(old.tenantId!==t||!calendarDate(asOf)||!integer(old.rowVersion)||old.status==='CLOSED'||old.status==='CANCELLED')throw new IamFailure('invalid');
      let body:unknown,suffix:string,method:'POST'|'PUT'='PUT';
      if(change.kind==='status'){
        if(!(contractTransitions[old.status] as readonly string[]).includes(change.status))throw new IamFailure('invalid');
        suffix='status';body={status:change.status,expectedVersion:old.rowVersion,asOf};
      }else if(change.kind==='dates'){
        if(!calendarDate(change.startsOn)||change.endsOn!==null&&(!calendarDate(change.endsOn)||change.endsOn<change.startsOn)||change.startsOn===old.startsOn&&change.endsOn===old.endsOn)throw new IamFailure('invalid');
        suffix='dates';body={startsOn:change.startsOn,endsOn:change.endsOn,expectedVersion:old.rowVersion,asOf};
      }else{
        if(old.status!=='ACTIVE'||!old.endsOn||!calendarDate(change.extendedEnd)||change.extendedEnd<=old.endsOn)throw new IamFailure('invalid');
        suffix='renew';method='POST';body={extendedEnd:change.extendedEnd,expectedVersion:old.rowVersion,asOf};
      }
      return exclusive(async()=>{
        const v=contractRow(await json(await post(domainPath(t,'crm/contracts',old.id)+'/'+suffix,200,body,undefined,method),true),t,old.customerId);
        if(!v||v.id!==old.id||v.rowVersion!==old.rowVersion+1||v.status!==(change.kind==='status'?change.status:old.status)||change.kind==='dates'&&(v.startsOn!==change.startsOn||v.endsOn!==change.endsOn)||change.kind==='renew'&&v.endsOn!==change.extendedEnd)throw new IamFailure('unknown-outcome');return v;
      });
    },
    async stock(t:string,page=0,availableOnly=false):Promise<IamPage<StockPosition>>{
      return pageResult(await json(await request(domainPath(t,'inventory')+'/positions?'+pageQuery(page)+'&availableOnly='+availableOnly,'GET',200)),page,x=>stockRow(x,t),x=>x.locationId+':'+x.itemId);
    },
    async stockPosition(t:string,location:string,item:string):Promise<StockPosition>{
      if(!isUuid(location)||!isUuid(item))throw new IamFailure('invalid');
      const v=stockRow(await json(await request(domainPath(t,'inventory')+'/positions/'+location+'/'+item,'GET',200)),t);
      if(!v||v.locationId!==location||v.itemId!==item)throw new IamFailure('invalid-response');return v;
    },
    async receipts(t:string,page=0):Promise<IamPage<Receipt>>{
      return pageResult(await json(await request(domainPath(t,'inventory')+'/receipts?'+pageQuery(page),'GET',200)),page,x=>receiptRow(x,t),r=>r.id);
    },
    async receipt(t:string,id:string):Promise<Receipt>{
      const v=receiptRow(await json(await request(domainPath(t,'inventory')+'/receipts/'+id,'GET',200)),t);
      if(!v||v.id!==id)throw new IamFailure('invalid-response');return v;
    },
    async receiveStock(t:string,location:string,item:string,qty:string,key:string):Promise<string>{
      if(!isUuid(location)||!isUuid(item)||!/^\d{1,10}(\.\d{1,4})?$/.test(qty)||Number(qty)<=0)throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post(domainPath(t,'inventory')+'/receipts',200,{locationId:location,itemId:item,quantity:Number(qty),requestKey:key}),true);
        if(!isObject(v)||v.tenantId!==t||v.locationId!==location||v.itemId!==item||!isUuid(v.id)||v.delta!==Number(qty)||!quantityNumber(v.before)||!quantityNumber(v.after))throw new IamFailure('unknown-outcome');return v.id;
      });
    },
    async orders(t:string,page=0,status?:OrderState):Promise<IamPage<OrderSummary>>{
      if(status&&!orderStates.includes(status))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(t,'sales/orders')+'?'+pageQuery(page)+(status?'&status='+status:''),'GET',200)),page,orderRow,o=>o.id);
    },
    async order(t:string,id:string):Promise<OrderDetail>{
      const v=await json(await request(domainPath(t,'sales/orders',id),'GET',200));
      if(!isObject(v))throw new IamFailure('invalid-response');const order=orderRow(v.order);
      if(!order||order.id!==id)throw new IamFailure('invalid-response');
      return {order,lines:parsedList(v.lines,orderLine,l=>l.id)};
    },
    async orderEvents(t:string,id:string,page=0):Promise<OrderEvent[]>{
      return parsedList(await json(await request(domainPath(t,'sales/orders',id)+'/events?'+pageQuery(page),'GET',200)),x=>{
        if(!isObject(x)||!isUuid(x.id)||typeof x.eventType!=='string'||!dateTime(x.occurredAt))return null;
        return {id:x.id,eventType:x.eventType,occurredAt:x.occurredAt};
      },x=>x.id);
    },
    async createManualOrder(t:string,customer:string,contact:string,contactVersion:number,input:ManualLine|readonly ManualLine[],key:string):Promise<string>{
      const lines=Array.isArray(input)?input:[input as ManualLine];
      if(!isUuid(customer)||!isUuid(contact)||!integer(contactVersion)||lines.length<1||lines.length>100||new Set(lines.map(l=>l.offerId)).size!==lines.length||lines.some(line=>!isUuid(line.offerId)||!integer(line.quantity)||line.quantity<1||line.quantity>1000||!integer(line.expectedOfferVersion)))throw new IamFailure('invalid');
      validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post(domainPath(t,'sales/orders'),200,{customerId:customer,contactId:contact,expectedContactVersion:contactVersion,requestKey:key,lines:lines.map(l=>({offerId:l.offerId,quantity:l.quantity,expectedOfferVersion:l.expectedOfferVersion}))}),true);
        if(!isObject(v)||!isObject(v.order)||v.order.tenantId!==t||v.order.status!=='PLACED'||!isUuid(v.order.orderId))throw new IamFailure('unknown-outcome');
        return v.order.orderId;
      });
    },
    async orderReservations(t:string,id:string,page=0):Promise<IamPage<Reservation>>{
      if(!isUuid(id))throw new IamFailure('invalid');
      return pageResult(await json(await request(domainPath(t,'inventory')+'/reservations?orderId='+id+'&'+pageQuery(page),'GET',200)),page,x=>reservationRow(x,t,id),r=>r.id);
    },
    async changeOrder(t:string,old:OrderSummary,action:'confirm'|'cancel',warehouse:string|null):Promise<number>{
      if(action==='confirm'&&(old.status!=='PLACED'||!isUuid(warehouse))||action==='cancel'&&(!['PLACED','CONFIRMED'].includes(old.status)||warehouse!==null))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=await json(await post(domainPath(t,'sales/orders',old.id)+'/'+action,200,action==='confirm'?{warehouseId:warehouse}:undefined),true);
        if(!isObject(v)||v.orderId!==old.id||v.status!==(action==='confirm'?'CONFIRMED':'CANCELLED')||!integer(v.affectedLines))throw new IamFailure('unknown-outcome');
        return v.affectedLines;
      });
    },
    async pickingQueue(t:string,warehouse:string,page=0):Promise<PickingQueueRow[]>{
      if(!isUuid(warehouse))throw new IamFailure('invalid');
      const rows=parsedList(await json(await request(domainPath(t,'sales/orders').slice(0,-'/orders'.length)+'/warehouses/'+warehouse+'/picking/queue?'+pageQuery(page),'GET',200)),pickingRow,x=>x.orderId);
      if(rows.length>20)throw new IamFailure('invalid-response');return rows;
    },
    async pickingProgress(t:string,warehouse:string,id:string):Promise<PickProgress>{
      if(!isUuid(warehouse)||!isUuid(id))throw new IamFailure('invalid');
      const path=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+'/warehouses/'+warehouse+'/orders/'+id+'/picking';
      const v=await json(await request(path,'GET',200));
      if(!isObject(v)||!isObject(v.work)||!(v.incident===null||isObject(v.incident)))throw new IamFailure('invalid-response');
      const work=pickingRow({...v.work,orderId:id});if(!work)throw new IamFailure('invalid-response');
      const lines=parsedList(v.lines,x=>{
        if(!isObject(x)||!isUuid(x.orderLineId)||!isUuid(x.itemId)||!integer(x.quantity)||x.quantity<1||x.quantity>1000||typeof x.picked!=='boolean'||typeof x.reversePicked!=='boolean'||typeof x.sku!=='string'||!x.sku.trim())return null;
        return {orderLineId:x.orderLineId,itemId:x.itemId,quantity:x.quantity,picked:x.picked,reversePicked:x.reversePicked,sku:x.sku};
      },l=>l.orderLineId);
      if(!lines.length||lines.length>100)throw new IamFailure('invalid-response');
      return {work:{status:work.status,rowVersion:work.rowVersion,generation:work.generation,assignee:work.assignee},lines,incidentOpen:v.incident!==null};
    },
    async changePicking(t:string,warehouse:string,id:string,old:PickProgress,command:PickCommand,key:string):Promise<PickReceipt>{
      if(!isUuid(warehouse)||!isUuid(id)||!integer(old.work.rowVersion)||old.incidentOpen||old.lines.some(l=>l.reversePicked))throw new IamFailure('invalid');
      validateKey(key);
      let suffix:string,method:'POST'|'PUT'='POST',body:Record<string,unknown>={expectedVersion:old.work.rowVersion,requestKey:key};
      let target:PickingQueueRow['status']=old.work.status;
      if(command.kind==='assign'){
        if(!isUuid(command.recipientId)||old.work.assignee===command.recipientId||!['CONFIRMED','PREPARING'].includes(old.work.status))throw new IamFailure('invalid');
        suffix='assignee';method='PUT';body={...body,recipientId:command.recipientId};
      }else if(command.kind==='start'){
        if(old.work.status!=='CONFIRMED'||!old.work.assignee)throw new IamFailure('invalid');suffix='start';target='PREPARING';
      }else if(command.kind==='pick'){
        const line=old.lines.find(l=>l.orderLineId===command.lineId);
        if(old.work.status!=='PREPARING'||!old.work.assignee||!line||line.picked||command.quantity!==line.quantity)throw new IamFailure('invalid');
        suffix='lines/'+line.orderLineId+'/confirm';body={...body,quantity:command.quantity};
      }else{
        if(old.work.status!=='PREPARING'||!old.work.assignee||!old.lines.every(l=>l.picked))throw new IamFailure('invalid');suffix='ready';target='READY_FOR_PICKUP';
      }
      const path=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+'/warehouses/'+warehouse+'/orders/'+id+'/picking/'+suffix;
      return exclusive(async()=>{
        const v=await json(await post(path,200,body,undefined,method),true);
        if(!isObject(v)||v.orderId!==id||v.warehouseId!==warehouse||v.status!==target||v.rowVersion!==old.work.rowVersion+1)throw new IamFailure('unknown-outcome');
        return {orderId:id,warehouseId:warehouse,status:target,rowVersion:old.work.rowVersion+1};
      });
    },
    async previewPickup(t:string,warehouse:string,id:string,proof:string):Promise<PickupPreview>{
      if(!isUuid(warehouse)||!isUuid(id)||!/^[A-Za-z0-9_-]{43}$/.test(proof))throw new IamFailure('invalid');
      const path=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+'/warehouses/'+warehouse+'/handover/preview';
      return exclusive(async()=>{
        const v=await json(await post(path,200,{rawProof:proof}));
        if(!isObject(v)||v.orderId!==id||v.warehouseId!==warehouse||v.status!=='READY_FOR_PICKUP'||!integer(v.lines)||v.lines<1||v.lines>100||!integer(v.rowVersion)||!dateTime(v.expiresAt))throw new IamFailure('invalid-response');
        return {orderId:id,warehouseId:warehouse,status:'READY_FOR_PICKUP',lines:v.lines,expiresAt:v.expiresAt,rowVersion:v.rowVersion};
      });
    },
    async completePickup(t:string,old:PickupPreview,proof:string,explicit:boolean,key:string):Promise<PickupReceipt>{
      if(!isUuid(old.warehouseId)||!isUuid(old.orderId)||old.status!=='READY_FOR_PICKUP'||!integer(old.rowVersion)||!integer(old.lines)||old.lines<1||old.lines>100||!dateTime(old.expiresAt)||!explicit||!/^[A-Za-z0-9_-]{43}$/.test(proof))throw new IamFailure('invalid');
      validateKey(key);
      const path=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+'/warehouses/'+old.warehouseId+'/handover/complete';
      return exclusive(async()=>{
        const v=await json(await post(path,200,{rawProof:proof,explicitConfirm:true,expectedVersion:old.rowVersion,requestKey:key}),true);
        if(!isObject(v)||!isUuid(v.handoverId)||v.orderId!==old.orderId||v.warehouseId!==old.warehouseId||v.status!=='COMPLETED'||v.fulfilledLines!==old.lines||!dateTime(v.completedAt))throw new IamFailure('unknown-outcome');
        return {handoverId:v.handoverId,orderId:old.orderId,warehouseId:old.warehouseId,status:'COMPLETED',fulfilledLines:old.lines,completedAt:v.completedAt};
      });
    },
    async buyerOrders(page=0):Promise<IamPage<BuyerOrder>>{
      return pageResult(await json(await request('buyer/orders?'+pageQuery(page),'GET',200)),page,x=>{
        if(!isObject(x)||!isUuid(x.orderId)||!isUuid(x.tenantId)||!orderStates.some(s=>s===x.status))return null;
        return {orderId:x.orderId,tenantId:x.tenantId,status:x.status as OrderState};
      },x=>x.orderId);
    },
    async buyerReference(t:string,id:string):Promise<BuyerReference>{
      if(!isUuid(t)||!isUuid(id))throw new IamFailure('invalid');
      const v=await json(await request('buyer/tenants/'+t+'/orders/'+id+'/qr','GET',200));
      if(!isObject(v)||typeof v.publicRef!=='string'||!/^[A-Za-z0-9_-]{32}$/.test(v.publicRef)||!integer(v.generation)||v.generation<1||!integer(v.rowVersion)||!dateTime(v.issuedAt))throw new IamFailure('invalid-response');
      return {publicRef:v.publicRef,generation:v.generation,rowVersion:v.rowVersion,issuedAt:v.issuedAt};
    },
    async buyerOrderMatches(ref:string,order:BuyerOrder):Promise<boolean>{
      if(!/^[A-Za-z0-9_-]{32}$/.test(ref)||!isUuid(order.orderId)||!isUuid(order.tenantId))throw new IamFailure('invalid');
      const v=await json(await request('buyer/orders/by-qr/'+ref,'GET',200));
      return isObject(v)&&v.publicRef===ref&&v.orderId===order.orderId&&v.tenantId===order.tenantId&&v.status===order.status;
    },
    async buyerDetail(ref:string,order:BuyerOrder):Promise<BuyerDetail>{
      if(!/^[A-Za-z0-9_-]{32}$/.test(ref)||!isUuid(order.orderId)||!isUuid(order.tenantId))throw new IamFailure('invalid');
      const v=await json(await request('buyer/orders/by-qr/'+ref,'GET',200));
      if(!isObject(v)||v.publicRef!==ref||v.orderId!==order.orderId||v.tenantId!==order.tenantId||v.status!==order.status||!integer(v.rowVersion)||!quantityNumber(v.totalAmount)||v.totalAmount<0||typeof v.currency!=='string'||! /^[A-Z]{3}$/.test(v.currency))throw new IamFailure('invalid-response');
      const lines=parsedList(v.lines,x=>{
        if(!isObject(x)||!isUuid(x.orderLineId)||typeof x.title!=='string'||!integer(x.quantity)||x.quantity<1||!quantityNumber(x.unitPrice)||x.unitPrice<0||typeof x.currency!=='string'||x.currency!==v.currency)return null;
        return {orderLineId:x.orderLineId,title:x.title,quantity:x.quantity,unitPrice:x.unitPrice,currency:x.currency};
      },x=>x.orderLineId);
      if(lines.length<1||lines.length>100)throw new IamFailure('invalid-response');
      return {...order,publicRef:ref,rowVersion:v.rowVersion,totalAmount:v.totalAmount,currency:v.currency,lines};
    },
    async initializeBuyerProfile(displayName:string):Promise<string>{
      validateName(displayName);
      return exclusive(async()=>{
        const v=await json(await post('me/profile',200,{displayName:displayName.trim(),phoneE164:null,expectedVersion:0},undefined,'PUT'),true);
        if(!isObject(v)||!isUuid(v.userId)||v.displayName!==displayName.trim()||!integer(v.rowVersion))throw new IamFailure('unknown-outcome');return v.userId;
      });
    },
    async issueReturnProof(row:ReturnSummary,key:string):Promise<BuyerProof>{
      if(!isUuid(row.tenantId)||!isUuid(row.returnId)||row.state!=='APPROVED'||row.policyVersion!=='UAT_1')throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post('buyer/tenants/'+row.tenantId+'/returns/'+row.returnId+'/reception-proof',200,{requestKey:key}),true);
        if(!isObject(v)||typeof v.rawProof!=='string'||!/^[A-Za-z0-9_-]{43}$/.test(v.rawProof)||!dateTime(v.expiresAt)||!integer(v.generation)||v.generation<1)throw new IamFailure('unknown-outcome');return {rawProof:v.rawProof,expiresAt:v.expiresAt,generation:v.generation};
      });
    },
    async staffReturns(t:string,warehouse:string|null,page=0,state?:string):Promise<ReturnSummary[]>{
      if(warehouse!==null&&!isUuid(warehouse)||state!==undefined&&!returnStates.includes(state))throw new IamFailure('invalid');
      const base=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+(warehouse?'/warehouses/'+warehouse:'')+'/returns';
      const rows=parsedList(await json(await request(base+'?'+pageQuery(page)+(state?'&state='+state:''),'GET',200)),x=>{
        if(!isObject(x)||x.tenantId!==t||!isUuid(x.returnId)||!isUuid(x.orderId)||!isUuid(x.warehouseId)||warehouse!==null&&x.warehouseId!==warehouse||typeof x.state!=='string'||!returnStates.includes(x.state)||state!==undefined&&x.state!==state||!integer(x.rowVersion)||typeof x.reasonCode!=='string'||typeof x.policyVersion!=='string'||!dateTime(x.createdAt))return null;
        return {tenantId:t,returnId:x.returnId,orderId:x.orderId,warehouseId:x.warehouseId,state:x.state,rowVersion:x.rowVersion,reasonCode:x.reasonCode,policyVersion:x.policyVersion,createdAt:x.createdAt};
      },x=>x.returnId);if(rows.length>20)throw new IamFailure('invalid-response');return rows;
    },
    async staffReturn(t:string,warehouse:string|null,id:string):Promise<StaffReturnDetail>{
      if(!isUuid(id)||warehouse!==null&&!isUuid(warehouse))throw new IamFailure('invalid');
      const base=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+(warehouse?'/warehouses/'+warehouse:'')+'/returns/'+id;
      const v=await json(await request(base,'GET',200));
      if(!isObject(v)||!isObject(v.summary))throw new IamFailure('invalid-response');
      const x=v.summary;
      if(x.tenantId!==t||x.returnId!==id||!isUuid(x.orderId)||!isUuid(x.warehouseId)||warehouse!==null&&x.warehouseId!==warehouse||typeof x.state!=='string'||!returnStates.includes(x.state)||!integer(x.rowVersion)||typeof x.reasonCode!=='string'||typeof x.policyVersion!=='string'||!dateTime(x.createdAt))throw new IamFailure('invalid-response');
      const summary:ReturnSummary={tenantId:t,returnId:id,orderId:x.orderId,warehouseId:x.warehouseId,state:x.state,rowVersion:x.rowVersion,reasonCode:x.reasonCode,policyVersion:x.policyVersion,createdAt:x.createdAt};
      const lines=parsedList(v.lines,l=>isObject(l)&&isUuid(l.orderLineId)&&integer(l.quantity)&&l.quantity>0?{orderLineId:l.orderLineId,quantity:l.quantity}:null,l=>l.orderLineId);
      if(!Array.isArray(v.events)||v.events.length>1000||lines.length!==1)throw new IamFailure('invalid-response');
      const events=v.events.map(e=>{if(!isObject(e)||typeof e.eventType!=='string'||!dateTime(e.occurredAt))throw new IamFailure('invalid-response');return {eventType:e.eventType,occurredAt:e.occurredAt};});
      return {summary,lines,events};
    },
    async changeReturn(t:string,warehouse:string|null,old:ReturnSummary,command:ReturnCommand,key:string):Promise<ReturnResult>{
      if(old.tenantId!==t||!isUuid(old.returnId)||!isUuid(old.warehouseId)||warehouse!==null&&warehouse!==old.warehouseId||old.policyVersion!=='UAT_1'||!integer(old.rowVersion))throw new IamFailure('invalid');validateKey(key);
      let targets:string[],body:Record<string,unknown>={expectedVersion:old.rowVersion,requestKey:key},increment=1;
      const seller=command.kind==='review'||command.kind==='approve'||command.kind==='reject';
      if(seller){
        if(warehouse!==null||old.state!==(command.kind==='review'?'REQUESTED':'UNDER_REVIEW'))throw new IamFailure('invalid');
        targets=[command.kind==='review'?'UNDER_REVIEW':command.kind==='approve'?'APPROVED':'REJECTED'];body.policyVersion='UAT_1';
      }else if(command.kind==='receive'){
        if(!warehouse||old.state!=='APPROVED'||!/^[A-Za-z0-9_-]{43}$/.test(command.proof))throw new IamFailure('invalid');
        targets=['RECEIVED'];increment=2;body.rawProof=command.proof;
      }else if(command.kind==='inspect'){
        if(!warehouse||old.state!=='RECEIVED'||!['RESTOCK','WRITE_OFF','QUARANTINE'].includes(command.disposition)||!/^[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}$/.test(command.evidence))throw new IamFailure('invalid');
        targets=['INSPECTED'];body.disposition=command.disposition;body.evidence=command.evidence;
      }else if(command.kind==='resolve'){
        if(!warehouse||old.state!=='QUARANTINED'||!['RESTOCK','DISPOSE'].includes(command.action)||!/^[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}$/.test(command.evidence))throw new IamFailure('invalid');
        targets=[command.action==='RESTOCK'?'RESTOCKED':'DISPOSED'];body.action=command.action;body.evidence=command.evidence;
      }else{
        if(!warehouse||old.state!=='INSPECTED')throw new IamFailure('invalid');targets=['RESTOCKED','DISPOSED','QUARANTINED'];
      }
      const base=domainPath(t,'sales/orders').slice(0,-'/orders'.length)+(warehouse?'/warehouses/'+warehouse:'')+'/returns/'+old.returnId;
      return exclusive(async()=>{
        const v=await json(await post(base+'/'+(command.kind==='resolve'?'quarantine/resolve':command.kind),200,body),true);
        if(command.kind==='resolve'){
          if(!isObject(v)||v.returnId!==old.returnId||v.state!==targets[0]||v.version!==old.rowVersion+1||!isUuid(v.resolutionId)||(command.action==='RESTOCK'?!isUuid(v.stockMovementId):v.stockMovementId!==null))throw new IamFailure('unknown-outcome');
          return {returnId:old.returnId,state:targets[0]!,rowVersion:old.rowVersion+1,evidenceId:v.resolutionId,stockMovementId:v.stockMovementId as string|null};
        }
        if(!isObject(v)||v.returnId!==old.returnId||typeof v.state!=='string'||!targets.includes(v.state)||seller&&(v.tenantId!==t||v.rowVersion!==old.rowVersion+increment||!isUuid(v.decisionEventId))||!seller&&(v.version!==old.rowVersion+increment||!isUuid(v.evidenceId)))throw new IamFailure('unknown-outcome');
        return {returnId:old.returnId,state:v.state,rowVersion:old.rowVersion+increment,evidenceId:(seller?v.decisionEventId:v.evidenceId) as string};
      });
    },
    async buyerReturns(page=0):Promise<ReturnSummary[]>{
      const rows=parsedList(await json(await request('buyer/returns?'+pageQuery(page),'GET',200)),x=>{
        if(!isObject(x)||!isUuid(x.tenantId)||!isUuid(x.returnId)||!isUuid(x.orderId)||!isUuid(x.warehouseId)||typeof x.state!=='string'||!returnStates.includes(x.state)||!integer(x.rowVersion)||typeof x.reasonCode!=='string'||typeof x.policyVersion!=='string'||!dateTime(x.createdAt))return null;
        return {tenantId:x.tenantId,returnId:x.returnId,orderId:x.orderId,warehouseId:x.warehouseId,state:x.state,rowVersion:x.rowVersion,reasonCode:x.reasonCode,policyVersion:x.policyVersion,createdAt:x.createdAt};
      },x=>x.returnId);
      if(rows.length>20)throw new IamFailure('invalid-response');return rows;
    },
    async requestBuyerReturn(order:BuyerDetail,lineId:string,quantity:number,reason:string,key:string):Promise<string>{
      const line=order.lines.find(l=>l.orderLineId===lineId);
      if(order.status!=='COMPLETED'||!line||!integer(quantity)||quantity<1||quantity>line.quantity||!/^[A-Za-z0-9][A-Za-z0-9_.:-]{0,39}$/.test(reason)||!/^[A-Za-z0-9_-]{32}$/.test(order.publicRef))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post('buyer/orders/by-qr/'+order.publicRef+'/returns',200,{orderLineId:lineId,quantity,reasonCode:reason,policyVersion:'UAT_1',requestKey:key}),true);
        if(!isObject(v)||v.tenantId!==order.tenantId||v.orderId!==order.orderId||v.orderLineId!==lineId||v.quantity!==quantity||v.state!=='REQUESTED'||!isUuid(v.requestId))throw new IamFailure('unknown-outcome');
        return v.requestId;
      });
    },
    async buyerReturnMatches(order:BuyerDetail,id:string,lineId:string,quantity:number,reason:string):Promise<boolean>{
      if(!isUuid(id))throw new IamFailure('invalid');
      const v=await json(await request('buyer/tenants/'+order.tenantId+'/returns/'+id,'GET',200));
      if(!isObject(v)||!isObject(v.summary)||v.summary.tenantId!==order.tenantId||v.summary.returnId!==id||v.summary.orderId!==order.orderId||v.summary.state!=='REQUESTED'||v.summary.reasonCode!==reason||v.summary.policyVersion!=='UAT_1'||!Array.isArray(v.lines)||v.lines.length!==1)return false;
      const line=v.lines[0];return isObject(line)&&line.orderLineId===lineId&&line.quantity===quantity;
    },
    async issueBuyerProof(ref:string,key:string):Promise<BuyerProof>{
      if(!/^[A-Za-z0-9_-]{32}$/.test(ref))throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post('buyer/orders/by-qr/'+ref+'/pickup-proof',200,{requestKey:key}),true);
        if(!isObject(v)||typeof v.rawProof!=='string'||!/^[A-Za-z0-9_-]{43}$/.test(v.rawProof)||!dateTime(v.expiresAt)||!integer(v.generation)||v.generation<1)throw new IamFailure('unknown-outcome');
        return {rawProof:v.rawProof,expiresAt:v.expiresAt,generation:v.generation};
      });
    },
    async checkoutBuyer(ref:string,quantity:number,version:number,price:number,key:string):Promise<BuyerOrder>{
      if(!/^[A-Za-z0-9_-]{32}$/.test(ref)||!integer(quantity)||quantity<1||quantity>1000||!integer(version)||!quantityNumber(price)||price<=0)throw new IamFailure('invalid');validateKey(key);
      return exclusive(async()=>{
        const v=await json(await post('buyer/checkout/qr',200,{publicRef:ref,quantity,acceptedOfferVersion:version,acceptedUnitPrice:price,currency:'KZT',requestKey:key}),true);
        if(!isObject(v)||!isObject(v.order)||!isUuid(v.order.tenantId)||!isUuid(v.order.orderId)||v.order.status!=='PLACED')throw new IamFailure('unknown-outcome');
        return {orderId:v.order.orderId,tenantId:v.order.tenantId,status:'PLACED'};
      });
    },
    async issueShareCode(tenantId:string,signal?:AbortSignal):Promise<ShareCode>{
      if(!isUuid(tenantId))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const v=await json(await post('me/invitation-code',200,{tenantId},signal),true);
        if(!isObject(v)||typeof v.token!=='string'||!sharePattern.test(v.token)||!dateTime(v.expiresAt))throw new IamFailure('unknown-outcome');
        return {token:v.token,expiresAt:v.expiresAt};
      });
    },
    async revokeShareCode(signal?:AbortSignal):Promise<void>{
      await exclusive(()=>post('me/invitation-code',204,undefined,signal,'DELETE'));
    },
    async redeemShareCode(tenantId:string,token:string,signal?:AbortSignal):Promise<Member>{
      if(!sharePattern.test(token))throw new IamFailure('invalid');
      return exclusive(async()=>{
        const m=member(await json(await post(tenantPath(tenantId)+'invitations/redeem-code',200,{token},signal),true));
        if(!m||m.status!=='INVITED'||m.membershipRole!=='MEMBER')throw new IamFailure('unknown-outcome');return m;
      });
    },
    async warehouses(tenantId:string,page:number,signal?:AbortSignal):Promise<IamPage<Warehouse>>{
      if(!isUuid(tenantId))throw new IamFailure('invalid');
      const v=await json(await request('tenants/'+tenantId+'/organization/locations?type=WAREHOUSE&'+pageQuery(page),'GET',200,undefined,undefined,signal));
      return pageResult(v,page,x=>{
        if(!isObject(x)||!isUuid(x.id)||x.workspaceId!==tenantId||x.type!=='WAREHOUSE'||typeof x.name!=='string'||typeof x.status!=='string'||!integer(x.rowVersion))return null;
        return {id:x.id,name:x.name,status:x.status,rowVersion:x.rowVersion};
      },w=>w.id);
    },
    async warehouseStaff(tenantId:string,warehouseId:string,page:number,signal?:AbortSignal):Promise<IamPage<WarehouseScope>>{
      if(!isUuid(warehouseId))throw new IamFailure('invalid');
      const v=await json(await request(tenantPath(tenantId)+'warehouses/'+warehouseId+'/staff?'+pageQuery(page),'GET',200,undefined,undefined,signal));
      return pageResult(v,page,x=>{const s=scopeRow(x);return s?.warehouseId===warehouseId?s:null;},s=>s.userId);
    },
    async memberScopes(tenantId:string,userId:string,page:number,signal?:AbortSignal):Promise<IamPage<WarehouseScope>>{
      if(!isUuid(userId))throw new IamFailure('invalid');
      const v=await json(await request(tenantPath(tenantId)+'members/'+userId+'/warehouse-scopes?'+pageQuery(page),'GET',200,undefined,undefined,signal));
      return pageResult(v,page,x=>{const s=scopeRow(x);return s?.userId===userId?s:null;},s=>s.warehouseId);
    },
    async changeWarehouseScope(tenantId:string,warehouseId:string,userId:string,grant:boolean,signal?:AbortSignal):Promise<void>{
      if(!isUuid(warehouseId)||!isUuid(userId)||typeof grant!=='boolean')throw new IamFailure('invalid');
      await exclusive(()=>post(tenantPath(tenantId)+'warehouses/'+warehouseId+'/staff/'+userId,204,undefined,signal,grant?'PUT':'DELETE'));
    },
    async roles(tenantId:string,signal?:AbortSignal):Promise<FunctionalRole[]>{
      return parsedList(await json(await request(tenantPath(tenantId)+'roles','GET',200,undefined,undefined,signal)),role,r=>r.id);
    },
    async roleAssignments(tenantId:string,signal?:AbortSignal):Promise<RoleAssignment[]>{
      return parsedList(await json(await request(tenantPath(tenantId)+'roles/assignments','GET',200,undefined,undefined,signal)),assignment,a=>a.roleId+'/'+a.userId);
    },
    async rolePermissions(tenantId:string,roleId:string,signal?:AbortSignal):Promise<string[]>{
      const v=await json(await request(rolePath(tenantId,roleId)+'/permissions','GET',200,undefined,undefined,signal));
      if(!strings(v)||!v.every(p=>knownPermissions.has(p)))throw new IamFailure('invalid-response');
      return v;
    },
    async myAccess(tenantId:string,signal?:AbortSignal):Promise<EffectiveAccess>{
      const value=effective(await json(await request(tenantPath(tenantId)+'me/access','GET',200,undefined,undefined,signal)),tenantId);
      if(!value)throw new IamFailure('invalid-response');return value;
    },
    async employeeAccess(tenantId:string,userId:string,signal?:AbortSignal):Promise<EmployeeAccess>{
      if(!isUuid(userId))throw new IamFailure('invalid');
      const v=await json(await request(tenantPath(tenantId)+'members/'+userId+'/effective-access','GET',200,undefined,undefined,signal));
      if(!isObject(v)||v.userId!==userId||typeof v.membershipStatus!=='string'||typeof v.eligible!=='boolean')throw new IamFailure('invalid-response');
      const access=effective(v.effective,tenantId);
      if(v.eligible?!access:v.effective!==null)throw new IamFailure('invalid-response');
      return {userId,membershipStatus:v.membershipStatus,eligible:v.eligible,effective:access};
    },
    async roleCommand(tenantId:string,c:RoleCommand,signal?:AbortSignal):Promise<void>{
      if(c.kind==='create'){
        if(!/^[A-Z][A-Z0-9_]{2,63}$/.test(c.code)||!c.displayName.trim()||c.displayName.length>120)throw new IamFailure('invalid');
        await exclusive(async()=>{
          const v=role(await json(await post(tenantPath(tenantId)+'roles',200,{code:c.code,displayName:c.displayName.trim()},signal),true));
          if(!v||v.code!==c.code||v.displayName!==c.displayName.trim()||!v.active)throw new IamFailure('unknown-outcome');
        });return;
      }
      const path=rolePath(tenantId,c.roleId);
      if(c.kind==='active'){if(typeof c.active!=='boolean')throw new IamFailure('invalid');await exclusive(()=>post(path+'/active',204,{active:c.active},signal,'PUT'));return;}
      if(typeof c.grant!=='boolean')throw new IamFailure('invalid');
      let suffix:string;
      if(c.kind==='permission'){if(!grantablePermissions.includes(c.permission))throw new IamFailure('invalid');suffix='/permissions/'+c.permission;}
      else if(c.kind==='assignment'){if(!isUuid(c.userId))throw new IamFailure('invalid');suffix='/members/'+c.userId;}
      else if(c.kind==='own'){suffix='/own-working-role';}
      else throw new IamFailure('invalid');
      await exclusive(()=>post(path+suffix,204,undefined,signal,c.grant?'PUT':'DELETE'));
    },
    async invitations(signal?:AbortSignal):Promise<Invitation[]>{
      const v=await json(await request('me/invitations/versioned','GET',200,undefined,undefined,signal));
      if(!Array.isArray(v))throw new IamFailure('invalid-response');
      const list=v.map(invitation);
      if(list.some(i=>i===null)||new Set(list.map(i=>i?.invitationId)).size!==list.length)throw new IamFailure('invalid-response');
      return list as Invitation[];
    },
    async inviteMember(tenantId:string,userId:string,signal?:AbortSignal):Promise<Invitation>{
      if(!isUuid(userId))throw new IamFailure('invalid');
      const path=tenantPath(tenantId)+'invitations/versioned';
      return exclusive(async()=>{
        const i=invitation(await json(await post(path,200,{userId},signal),true));
        if(!i||i.tenantId!==tenantId||i.userId!==userId)throw new IamFailure('unknown-outcome');
        return i;
      });
    },
    async acceptInvitation(i:Invitation,signal?:AbortSignal):Promise<Member>{
      if(!invitation(i))throw new IamFailure('invalid');
      const path=tenantPath(i.tenantId)+'invitations/'+i.invitationId+'/accept';
      return exclusive(async()=>{
        const m=member(await json(await post(path,200,{generation:i.generation,expectedVersion:i.rowVersion},signal),true));
        if(!m||m.userId!==i.userId||m.status!=='ACTIVE')throw new IamFailure('unknown-outcome');
        return m;
      });
    },
    async members(tenantId:string,page:number,signal?:AbortSignal):Promise<MemberPage>{
      if(!integer(page)||page>2147483647)throw new IamFailure('invalid');
      const v=await json(await request(tenantPath(tenantId)+'members/search?page='+page+'&size=20','GET',200,undefined,undefined,signal));
      if(!isObject(v)||!Array.isArray(v.items)||v.page!==page||v.size!==20||!integer(v.totalElements)||!integer(v.totalPages)||v.items.length>20)throw new IamFailure('invalid-response');
      const items=v.items.map((x:unknown)=>{
        const m=member(x);
        if(!m||!isObject(x)||!dateTime(x.joinedAt)||!integer(x.rowVersion))throw new IamFailure('invalid-response');
        return {...m,joinedAt:x.joinedAt,rowVersion:x.rowVersion};
      });
      if(new Set(items.map(m=>m.userId)).size!==items.length)throw new IamFailure('invalid-response');
      return {items,page,size:20,totalElements:v.totalElements,totalPages:v.totalPages};
    },
    register:(email:string,signal?:AbortSignal)=>emailCommand('auth/registrations',email,signal),
    verifyRegistration:(value:IdentityProof,signal?:AbortSignal)=>proofCommand('auth/registrations/verify',value,signal),
    requestPasswordReset:(email:string,signal?:AbortSignal)=>emailCommand('auth/password-reset-requests',email,signal),
    confirmPasswordReset:(value:IdentityProof,signal?:AbortSignal)=>proofCommand('auth/password-reset-confirmations',value,signal),
    async login(email:string,password:string,signal?:AbortSignal):Promise<void>{
      if(!email.trim()||email.length>320||!password||password.length>256)throw new IamFailure('invalid');
      await exclusive(()=>post('auth/login',204,{email,password},signal));
    },
    async logout(signal?:AbortSignal):Promise<void>{await exclusive(()=>post('auth/logout',204,undefined,signal));},
    async tenants(signal?:AbortSignal):Promise<Tenant[]>{
      const value=await json(await request('me/tenants','GET',200,undefined,undefined,signal));
      if(!Array.isArray(value)||!value.every(isTenant)||new Set(value.map(t=>t.tenantId)).size!==value.length)throw new IamFailure('invalid-response');
      return value.map(t=>({tenantId:t.tenantId,organizationId:t.organizationId,displayName:t.displayName,membershipRole:t.membershipRole,rbacEnforced:t.rbacEnforced}));
    },
    async selectTenant(tenantId:string,signal?:AbortSignal):Promise<Tenant>{
      if(!isUuid(tenantId))throw new IamFailure('invalid');
      return exclusive(async()=>{const v=await json(await post('me/tenants/'+tenantId+'/select',200,undefined,signal),true);if(!isTenant(v)||v.tenantId!==tenantId)throw new IamFailure('unknown-outcome');return {tenantId:v.tenantId,organizationId:v.organizationId,displayName:v.displayName,membershipRole:v.membershipRole,rbacEnforced:v.rbacEnforced};});
    },
    async createTenant(draft:TenantDraft,signal?:AbortSignal):Promise<OnboardedTenant>{
      if(!isUuid(draft.tenantId)||!draft.legalName.trim()||draft.legalName.length>300||!draft.displayName.trim()||draft.displayName.length>200||! /^[A-Z]{2}$/.test(draft.countryCode)||typeof draft.additional!=='boolean')throw new IamFailure('invalid');
      const payload={tenantId:draft.tenantId,legalName:draft.legalName,displayName:draft.displayName,countryCode:draft.countryCode,additional:draft.additional};
      return exclusive(async()=>{const v=await json(await post('me/tenants',200,payload,signal),true);if(!isOnboarded(v)||v.tenantId!==payload.tenantId)throw new IamFailure('unknown-outcome');return {tenantId:v.tenantId,organizationId:v.organizationId,ownerUserId:v.ownerUserId};});
    }
  };
}
