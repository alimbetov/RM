import type { Tenant, IamFailureKind, createNativeIamCandidate } from '../api/nativeIam';
export type SessionApi = Pick<ReturnType<typeof createNativeIamCandidate>, 'login'|'logout'|'tenants'|'selectTenant'>;
export type SessionPhase = 'idle'|'checking'|'anonymous'|'ready'|'selected'|'working'|'error';
export type SessionSnapshot = Readonly<{phase:SessionPhase;tenants:readonly Readonly<Tenant>[];selected:Readonly<Tenant>|null;failure:IamFailureKind|null;epoch:number;busy:boolean}>;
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
  const listeners=new Set<()=>void>();
  let state:SessionSnapshot=Object.freeze({phase:'idle',tenants:Object.freeze([]),selected:null,failure:null,epoch,busy:false});
  function publish(phase:SessionPhase,tenants:readonly Tenant[]=[],selected:Tenant|null=null,failure:IamFailureKind|null=null) {
    state=Object.freeze({phase,tenants:Object.freeze(tenants.map(t=>Object.freeze({...t}))),selected:selected?Object.freeze({...selected}):null,failure,epoch,busy:pending});
    listeners.forEach(listener=>listener());
  }
  function clear(phase:SessionPhase){epoch++;read?.abort();read=null;publish(phase);return epoch;}
  function rejected(e:unknown,token:number){if(token!==epoch)return;const kind=failureOf(e);publish(kind==='unauthenticated'?'anonymous':'error',[],null,kind);}
  async function mutate(work:(token:number)=>Promise<void>):Promise<void>{
    if(pending)return;
    pending=true;const token=clear('working');
    try{await work(token);}catch(e){rejected(e,token);}finally{pending=false;if(state.busy){state=Object.freeze({...state,busy:false});listeners.forEach(l=>l());}}
  }
  async function refresh():Promise<void>{
    if(pending)return;
    const token=clear('checking');const controller=new AbortController();read=controller;
    try{const list=await api.tenants(controller.signal);if(token===epoch)publish('ready',list);}
    catch(e){rejected(e,token);}finally{if(read===controller)read=null;}
  }
  return {
    getSnapshot:()=>state,
    subscribe(listener:()=>void){listeners.add(listener);return ()=>{listeners.delete(listener);};},
    invalidate(){clear('idle');},
    refresh,
    async login(email:string,password:string){
      await mutate(async token=>{await api.login(email,password);if(token!==epoch)return;const list=await api.tenants();if(token===epoch)publish('ready',list);});
    },
    async select(tenantId:string){
      if(pending||!['ready','selected'].includes(state.phase)||!state.tenants.some(t=>t.tenantId===tenantId))return;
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
    async logout(){await mutate(async token=>{await api.logout();if(token===epoch)publish('anonymous');});}
  };
}
