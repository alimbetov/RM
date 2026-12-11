'use strict';
// Offline command-boundary regressions; separate from the frozen 70 scenarios.
const test = require('node:test');
const assert = require('node:assert/strict');
const E = require('./warehouse-engine.js');
const auth = {tenant: 'DEMO', granted: true, scopes: ['A', 'B']};
const transfer = {...auth, from: 'A', to: 'B', item: 'X', qty: 1, key: 'transfer-boundary'};
const reserve = {...auth, warehouse: 'A', action: 'reserve', orderId: 'order-boundary',
  key: 'order-boundary', mode: 'PHYSICAL', lines: [{item: 'X', qty: 1}]};
const start = {...auth, warehouse: 'A', action: 'start', orderId: 'order-boundary', key: 'physical-boundary'};
function fixtures() {
  return [
    [E.transfer, E.initial(), transfer],
    [E.orderCommand, E.initial(), reserve],
    [E.physicalCommand, E.orderCommand(E.initial(), reserve).state, start],
  ];
}
function unchanged(fn, state, command, code) {
  const before = structuredClone(state);
  const result = fn(state, command);
  assert.equal(result.code, code);
  assert.strictEqual(result.state, state);
  assert.deepEqual(state, before);
}
test('all commands require a literal boolean grant', () => {
  for (const [fn, state, command] of fixtures()) {
    for (const granted of [false, 'false', 'true', 1, {}, [], null, undefined]) {
      unchanged(fn, state, {...command, granted}, 'DENIED');
    }
  }
});
test('all commands reject malformed scope lists without throwing or changing state', () => {
  for (const [fn, state, command] of fixtures()) {
    for (const scopes of [null, undefined, 'AB', {}, 1, [], ['B']]) {
      unchanged(fn, state, {...command, scopes}, 'DENIED');
    }
  }
});
test('malformed command envelopes fail closed', () => {
  for (const [fn, state] of fixtures()) {
    for (const command of [null, undefined, false, 1, 'command', [], {}]) {
      unchanged(fn, state, command, 'DENIED');
    }
  }
});
test('prototype names and coerced transfer keys cannot produce stock movements', () => {
  for (const key of ['__proto__', 'constructor', 'toString', {}, [], 1, true, null, undefined, '']) {
    unchanged(E.transfer, E.initial(), {...transfer, key}, 'INVALID');
  }
});
test('transfer keys have a bounded namespace separate from order and physical receipts', () => {
  for (const key of ['order-boundary', 'physical-boundary', 'transfer-', 'transfer-' + 'a'.repeat(81)]) {
    unchanged(E.transfer, E.initial(), {...transfer, key}, 'INVALID');
  }
  const command = {...transfer, key: 'transfer-' + 'a'.repeat(80)};
  const result = E.transfer(E.initial(), command);
  assert.equal(result.code, 'POSTED');
  unchanged(E.transfer, result.state, command, 'REPLAY');
});
test('transfer quantity validation agrees with the lab input bounds', () => {
  for (const qty of [0, -1, 1.5, '1', NaN, Infinity, 1001, Number.MAX_SAFE_INTEGER]) {
    unchanged(E.transfer, E.initial(), {...transfer, qty}, 'INVALID');
  }
  unchanged(E.transfer, E.initial(), {...transfer, qty: 1000}, 'INSUFFICIENT');
});
test('fresh authorization precedes replay for every command family', () => {
  for (const [fn, state, command] of fixtures()) {
    const result = fn(state, command);
    assert.equal(result.code, 'POSTED');
    unchanged(fn, result.state, command, 'REPLAY');
    for (const patch of [{granted: false}, {granted: 'false'}, {tenant: 'OTHER'}, {scopes: null}]) {
      unchanged(fn, result.state, {...command, ...patch}, 'DENIED');
    }
  }
});
test('valid transfer replay and conflict survive a JSON round trip', () => {
  const original = E.initial();
  const result = E.transfer(original, transfer);
  assert.equal(result.code, 'POSTED');
  assert.deepEqual(original, E.initial());
  const restored = JSON.parse(JSON.stringify(result.state));
  unchanged(E.transfer, restored, transfer, 'REPLAY');
  unchanged(E.transfer, restored, {...transfer, qty: 2}, 'KEY_CONFLICT');
  assert.deepEqual(restored.positions.A.X, [9, 3]);
  assert.deepEqual(restored.positions.B.X, [5, 2]);
});
