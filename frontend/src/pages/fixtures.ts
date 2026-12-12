// Synthetic display-only values, never request bodies, real persons or tenant IDs.
export type Sample = Record<string, string | boolean | null>;
export const samples: Record<string, Sample[]> = {
  crmCustomerList: [
    {companyLabel:'Демо Торговля',type:'COMPANY',status:'ACTIVE',categoryCode:'RETAIL','contractExpiry.indicator':'OPEN_ENDED',createdAt:'2026-12-01T09:00:00Z',regionZoneId:'75'},
    {companyLabel:'Демо Снабжение',type:'COMPANY',status:'ACTIVE',categoryCode:'WHOLESALE','contractExpiry.indicator':'EXPIRING_SOON',createdAt:'2026-12-03T09:00:00Z',regionZoneId:'71'},
    {companyLabel:null,type:'PERSON',status:'ACTIVE',categoryCode:null,'contractExpiry.indicator':'NO_CONTRACT',createdAt:'2026-12-04T09:00:00Z',regionZoneId:'75'},
    {companyLabel:'Демо Архив',type:'COMPANY',status:'ARCHIVED',categoryCode:'RETAIL','contractExpiry.indicator':'NO_ACTIVE_CONTRACT',createdAt:'2026-11-01T09:00:00Z',regionZoneId:null}
  ],
  crmCustomerGet:[{name:'Демо Торговля',type:'COMPANY',status:'ACTIVE',katoCode:null,rowVersion:'2'}],
  crmContactList:[{name:'Демо контакт',email:null,phone:null,primary:true,status:'ACTIVE'}],
  crmCategoryList:[{code:'RETAIL',name:'Розница',status:'ACTIVE'},{code:'WHOLESALE',name:'Опт',status:'ACTIVE'},{code:'LEGACY',name:'Архивная',status:'ARCHIVED'}],
  crmContractList:[{contractCode:'DEMO-01',startsOn:'2026-12-01',endsOn:null,status:'ACTIVE',expiryIndicator:'OPEN_ENDED'},{contractCode:'DEMO-02',startsOn:'2026-12-01',endsOn:'2026-12-31',status:'DRAFT',expiryIndicator:'DRAFT'}],
  crmContractGet:[{contractCode:'DEMO-01',startsOn:'2026-12-01',endsOn:null,status:'ACTIVE',expiryIndicator:'OPEN_ENDED',rowVersion:'2'}],
  crmInteractionList:[{kind:'CALL',status:'OPEN',occurredAt:'2026-12-10T09:00:00Z',nextActionAt:'2026-12-14T09:00:00Z',responsibleUserId:null},{kind:'MEETING',status:'COMPLETED',occurredAt:'2026-12-09T09:00:00Z',nextActionAt:null,responsibleUserId:null}],
  taskNativeMine:[{title:'Демо: проверить договор',state:'OPEN',dueAt:'2026-12-15T09:00:00Z'},{title:'Демо: подготовить предложение',state:'IN_PROGRESS',dueAt:'2026-12-16T09:00:00Z'},{title:'Демо: уточнить остаток',state:'BLOCKED',dueAt:null},{title:'Демо: согласовать встречу',state:'COMPLETED',dueAt:null},{title:'Демо: обработать заявку',state:'QUEUED',dueAt:null}],
  taskNativeGet:[{title:'Демо: проверить договор',state:'OPEN',dueAt:'2026-12-15T09:00:00Z',assigneeUserId:null,version:'1'}],
  taskNativeQueue:[{title:'Демо: проверить договор',state:'OPEN',dueAt:'2026-12-15T09:00:00Z',assigneeUserId:null}],
  taskNativeHistory:[{action:'CREATED',from:null,to:'OPEN',occurredAt:'2026-12-10T09:00:00Z',reasonCode:null}],
  taskNativeUnavailable:[{title:'Демо: требуется проверка ответственности',state:'BLOCKED',assigneeUserId:null}],
  rmIamOwnInvitations:[{displayName:'Демо приглашение'}],
  searchOrganizationLocations:[{name:'Демо склад',addressLine:'Демонстрационный адрес',status:'ACTIVE'}],
  rmIamRolesPage:[{code:'DEMO_VIEW',displayName:'Демо просмотр',active:true}],
  rmIamRolePermissions:[{'$[]':'DEMO — не серверное разрешение'}],
  rmIamMemberEffectiveAccess:[{membershipStatus:'ACTIVE',eligible:false,'effective.membershipRole':'DEMO','effective.rbacEnforced':true,'effective.functionalRoles[]':null,'effective.permissions[]':null}],
  rmIamWarehouseStaff:[{userId:null,state:'ACTIVE',warehouseStatus:'ACTIVE',grantedAt:'2026-12-01T09:00:00Z'}],
  rmIamOwnTenants:[{displayName:'Демо предприятие',membershipRole:'OWNER'},{displayName:'Демо подразделение',membershipRole:'MANAGER'}]
};
export const taskStates = ['OPEN','IN_PROGRESS','BLOCKED','COMPLETED','ARCHIVED','QUEUED','CANCELLED'];
export function sampleKey(path: string): string { return path.replace(/^\$\.(items\[\]\.)?/, '').replace(/^\$\[\]\./, ''); }
