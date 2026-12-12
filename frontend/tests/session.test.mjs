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
