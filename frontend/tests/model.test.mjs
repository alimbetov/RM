import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { visiblePages, healthPath, healthIsUp, parsePreviewRoute } from '../src/model.ts';
const registry = JSON.parse(fs.readFileSync(new URL('../src/design-preview.json', import.meta.url)));
test('canonical projection contains unique 223 pages and 13 workplaces', () => {
  assert.equal(registry.pages.length, 223);
  assert.equal(new Set(registry.pages.map(p=>p.id)).size, 223);
  assert.equal(registry.workspaces.length, 13);
  for (const w of registry.workspaces) assert.ok(visiblePages(registry.pages, w.id, '').length);
  assert.deepEqual(visiblePages(registry.pages, 'unknown', ''), []);
  assert.deepEqual(visiblePages(registry.pages, 'WP-01', 'nonexistent-test-token'), []);
});
test('relative health path preserves prefix and ignores hash', () => {
  assert.equal(healthPath(new URL('https://example.test/rm/app/#preview'), false), '/rm/api/v1/health');
  assert.equal(healthPath(new URL('http://example.test/app/index.html'), false), '/api/v1/health');
  assert.equal(healthPath(new URL('http://example.test/'), true), '/api/v1/health');
  assert.throws(() => healthPath(new URL('https://example.test/other'), false));
});
test('health does not mistake arbitrary successful JSON for RM', () => {
  assert.equal(healthIsUp({status:'UP',application:'RM'}), true);
  for (const x of [null,{}, {status:'UP'}, {status:'DOWN',application:'RM'}]) assert.equal(healthIsUp(x), false);
});

test('preview routes are scoped to the design workplace and reject malformed hashes',()=>{
  const ids=registry.workspaces.map(w=>w.id);
  assert.deepEqual(parsePreviewRoute('#WP-03/CRM-P01',registry.pages,ids),{workspace:'WP-03',page:'CRM-P01'});
  assert.deepEqual(parsePreviewRoute('#WP-13/CRM-P01',registry.pages,ids),{workspace:'WP-13',page:null});
  assert.deepEqual(parsePreviewRoute('#https://example.test',registry.pages,ids),{workspace:'WP-01',page:null});
});
test('27 unique authored page definitions reconcile with the projection',()=>{
  const d=JSON.parse(fs.readFileSync(new URL('../src/pages/definitions.json',import.meta.url)));
  assert.equal(d.pages.length,27);assert.equal(new Set(d.pages.map(p=>p.id)).size,27);
  for(const p of d.pages){assert.ok(registry.pages.some(x=>x.id===p.id));assert.ok(p.operations.length);assert.ok(p.groups.length);}
});
