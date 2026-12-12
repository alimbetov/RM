/**
 * Qualification candidate ONLY. Not imported by the application shell.
 * Server is the sole authority. No tokens, passwords or tenant data persisted.
 * Each unsafe command obtains fresh CSRF; no automatic mutation retry.
 */
export type Tenant = {tenantId:string;organizationId:string;displayName:string;membershipRole:string;rbacEnforced:boolean};
export type TenantDraft = {tenantId:string;legalName:string;displayName:string;countryCode:string;additional:boolean};
export type IdentityProof = {challengeId:string;proof:string;password:string};
export type OnboardedTenant = {tenantId:string;organizationId:string;ownerUserId:string};
export type IamFailureKind = 'invalid'|'unauthenticated'|'denied'|'not-found'|'conflict'|'rate-limit'|'unavailable'|'unknown-outcome'|'invalid-response';
export class IamFailure extends Error {
  readonly kind:IamFailureKind;
  readonly status:number|null;
  constructor(kind:IamFailureKind,status:number|null=null) {super(kind);this.name='IamFailure';this.kind=kind;this.status=status;}
}
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function isObject(x:unknown):x is Record<string,unknown>{return typeof x==='object'&&x!==null&&!Array.isArray(x)}
function isUuid(x:unknown):x is string{return typeof x==='string'&&uuid.test(x)}
function isTenant(x:unknown):x is Tenant{return isObject(x)&&isUuid(x.tenantId)&&isUuid(x.organizationId)&&typeof x.displayName==='string'&&typeof x.membershipRole==='string'&&typeof x.rbacEnforced==='boolean'}
function isOnboarded(x:unknown):x is OnboardedTenant{return isObject(x)&&isUuid(x.tenantId)&&isUuid(x.organizationId)&&isUuid(x.ownerUserId)}
export function iamBase(location:URL):string {
  if(location.protocol!=='https:'||location.username||location.password||!location.pathname.endsWith('/app/')&&!location.pathname.endsWith('/app/index.html'))throw new IamFailure('denied');
  return new URL('../api/v1/iam/',location).pathname;
}
function statusKind(status:number,mutation:boolean):IamFailureKind {
  switch(status){case 400:case 422:return 'invalid';case 401:return 'unauthenticated';case 403:return 'denied';case 404:return 'not-found';case 409:return 'conflict';case 429:return 'rate-limit';default:return mutation?'unknown-outcome':'unavailable'}
}
export function createNativeIamCandidate(location:URL,transport:typeof fetch=fetch) {
  const base=iamBase(location);
  async function request(path:string,method:'GET'|'POST',expected:number,body?:unknown,csrf?:string,signal?:AbortSignal):Promise<Response> {
    const headers:Record<string,string>={Accept:'application/json'};
    if(csrf)headers['X-RM-CSRF']=csrf;
    if(body!==undefined)headers['Content-Type']='application/json';
    let r:Response;
    try {r=await transport(base+path,{method,headers,credentials:'same-origin',mode:'same-origin',cache:'no-store',redirect:'error',signal,body:body===undefined?undefined:JSON.stringify(body)});}
    catch {throw new IamFailure(method==='POST'?'unknown-outcome':'unavailable');}
    if(r.status!==expected)throw new IamFailure(r.ok?(method==='POST'?'unknown-outcome':'invalid-response'):statusKind(r.status,method==='POST'),r.status);
    return r;
  }
  async function json(r:Response,mutation=false):Promise<unknown>{try{return await r.json()}catch{throw new IamFailure(mutation?'unknown-outcome':'invalid-response',r.status)}}
  async function post(path:string,status:number,body?:unknown,signal?:AbortSignal){
    const csrf=await json(await request('auth/csrf','GET',200,undefined,undefined,signal));
    if(!isObject(csrf)||csrf.headerName!=='X-RM-CSRF'||typeof csrf.token!=='string'||!csrf.token.trim())throw new IamFailure('invalid-response');
    return request(path,'POST',status,body,csrf.token,signal);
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
  return {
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
