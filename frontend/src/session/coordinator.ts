import type { Tenant, TenantDraft, Invitation, MemberPage, FunctionalRole, RoleAssignment, EffectiveAccess, EmployeeAccess, RoleCommand, IdentityProof, IamFailureKind, createNativeIamCandidate } from '../api/nativeIam';
export type SessionApi = Pick<ReturnType<typeof createNativeIamCandidate>, 'login'|'logout'|'tenants'|'selectTenant'|'createTenant'|'register'|'verifyRegistration'|'requestPasswordReset'|'confirmPasswordReset'|'invitations'|'inviteMember'|'acceptInvitation'|'members'|'roles'|'roleAssignments'|'rolePermissions'|'myAccess'|'employeeAccess'|'roleCommand'>;
export type SessionPhase = 'idle'|'checking'|'anonymous'|'ready'|'selected'|'working'|'error';
export type IdentityAction = 'register'|'verifyRegistration'|'requestPasswordReset'|'confirmPasswordReset';
export type IdentityResult = 'request-accepted'|'registration-confirmed'|'reset-confirmed';
export type AdminResult = 'invitation-issued'|'invitation-accepted';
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
export type SessionSnapshot = Readonly<{phase:SessionPhase;tenants:readonly Readonly<Tenant>[];selected:Readonly<Tenant>|null;failure:IamFailureKind|null;epoch:number;busy:boolean;creationPending:boolean;identityResult:IdentityResult|null;admin:Administration;rbac:RbacSnapshot|null}>;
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
  const listeners=new Set<()=>void>();
  let state:SessionSnapshot=Object.freeze({phase:'idle',tenants:Object.freeze([]),selected:null,failure:null,epoch,busy:false,creationPending:false,identityResult:null,admin:emptyAdmin,rbac:null});
  function publish(phase:SessionPhase,tenants:readonly Tenant[]=[],selected:Tenant|null=null,failure:IamFailureKind|null=null,identityResult:IdentityResult|null=null,admin:Administration=emptyAdmin,rbac:RbacSnapshot|null=null) {
    state=Object.freeze({phase,tenants:Object.freeze(tenants.map(t=>Object.freeze({...t}))),selected:selected?Object.freeze({...selected}):null,failure,epoch,busy:pending,creationPending:creation!==null,identityResult,admin,rbac});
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
