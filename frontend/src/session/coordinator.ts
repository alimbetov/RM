import type { Tenant, TenantDraft, Invitation, MemberPage, FunctionalRole, RoleAssignment, EffectiveAccess, EmployeeAccess, RoleCommand, CustomerSummary, Company, CustomerFilter, NativeTask, TaskState, TaskTitle, TaskMove, ShareCode, Warehouse, WarehouseScope, IamPage, IdentityProof, IamFailureKind, createNativeIamCandidate } from '../api/nativeIam';
export type SessionApi = Pick<ReturnType<typeof createNativeIamCandidate>, 'login'|'logout'|'tenants'|'selectTenant'|'createTenant'|'register'|'verifyRegistration'|'requestPasswordReset'|'confirmPasswordReset'|'invitations'|'inviteMember'|'acceptInvitation'|'members'|'roles'|'roleAssignments'|'rolePermissions'|'myAccess'|'employeeAccess'|'roleCommand'|'issueShareCode'|'revokeShareCode'|'redeemShareCode'|'warehouses'|'warehouseStaff'|'memberScopes'|'changeWarehouseScope'|'customers'|'company'|'saveCompany'|'myUserId'|'tasks'|'task'|'createOwnTask'|'moveTask'>;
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
type CrmView=Readonly<{kind:'crm';permissions:readonly string[];list:ReadPage<CustomerSummary>;filter:Readonly<CustomerFilter>;detail:Readonly<Company>|null;confirmed:boolean}>;
type TaskView=Readonly<{kind:'tasks';permissions:readonly string[];items:readonly Readonly<NativeTask>[];offset:number;filter:TaskState|undefined;detail:Readonly<NativeTask>|null;userId:string|null;confirmed:boolean}>;
type BusinessView=CrmView|TaskView;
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
  async function scopedBusiness(expected:Readonly<Tenant>,permission:'CRM_READ'|'TASK_READ',work:(tenantId:string,token:number,access:EffectiveAccess)=>Promise<BusinessView|null>){
    await mutate(async token=>{
      const before=await api.tenants();if(token!==epoch)return;
      if(!before.some(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const access=await api.myAccess(expected.tenantId);if(token!==epoch)return;
      if(!access.permissions.includes(permission))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      const view=await work(expected.tenantId,token,access);if(token!==epoch||!view)return;
      const latest=await api.myAccess(expected.tenantId);if(token!==epoch)return;
      const after=await api.tenants();if(token!==epoch)return;
      const current=after.find(t=>t.tenantId===expected.tenantId&&t.organizationId===expected.organizationId&&t.membershipRole===expected.membershipRole&&t.rbacEnforced===expected.rbacEnforced);
      if(!current||!latest.permissions.includes(permission))throw Object.assign(new Error('denied'),{name:'IamFailure',kind:'denied'});
      publish('selected',after,current,null,null,emptyAdmin,null,null,null,Object.freeze({...view,permissions:Object.freeze([...latest.permissions])}));
    });
  }
  async function readCrm(tenantId:string,token:number,access:EffectiveAccess,page:number,filter:CustomerFilter,detailId:string|null,confirmed=false):Promise<CrmView|null>{
    const list=await api.customers(tenantId,page,filter);if(token!==epoch)return null;
    const detail=detailId?await api.company(tenantId,detailId):null;if(token!==epoch)return null;
    return Object.freeze({kind:'crm',permissions:Object.freeze([...access.permissions]),list:freezePage(list),filter:Object.freeze({...filter}),detail:detail&&Object.freeze({...detail}),confirmed});
  }
  async function readTasks(tenantId:string,token:number,access:EffectiveAccess,offset:number,filter:TaskState|undefined,detailId:string|null,confirmed=false):Promise<TaskView|null>{
    const items=await api.tasks(tenantId,offset,filter);if(token!==epoch)return null;
    let userId:string|null=null;
    if(access.permissions.includes('TASK_EXECUTE')||access.permissions.includes('TASK_MANAGE')){
      try{userId=await api.myUserId();}catch(e){if(failureOf(e)!=='not-found')throw e;}
      if(token!==epoch)return null;
    }
    const detail=detailId?await api.task(tenantId,detailId):null;if(token!==epoch)return null;
    return Object.freeze({kind:'tasks',permissions:Object.freeze([...access.permissions]),items:Object.freeze(items.map(t=>Object.freeze({...t}))),offset,filter,detail:detail&&Object.freeze({...detail}),userId,confirmed});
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
    async loadCrm(page=0,filter:CustomerFilter={},detailId:string|null=null){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      if(detailId&&(previous?.kind!=='crm'||!previous.list.items.some(c=>c.id===detailId&&c.type==='COMPANY'&&c.status==='ACTIVE')))return;
      await scopedBusiness(expected,'CRM_READ',(tenantId,token,access)=>readCrm(tenantId,token,access,page,filter,detailId));
    },
    async saveCompany(name:string,edit=false){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected||previous?.kind!=='crm'||businessUnknown.has(expected.tenantId)||(edit&&!previous.detail))return;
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
    async loadTasks(offset=0,filter?:TaskState,detailId:string|null=null){
      const expected=state.selected,previous=state.business;
      if(pending||creation||state.phase!=='selected'||!expected)return;
      if(detailId&&(previous?.kind!=='tasks'||!previous.items.some(t=>t.id===detailId)))return;
      await scopedBusiness(expected,'TASK_READ',(tenantId,token,access)=>readTasks(tenantId,token,access,offset,filter,detailId));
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
