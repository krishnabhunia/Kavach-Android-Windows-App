'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { planMerges, MERGE_COLLECTIONS, sameRecord } = require('../src/shared/merge.js');

test('same hwId: older records merge into the newest pairing', () => {
  const plan = planMerges([
    { id: 'old', hwId: 'abc', name: 'SM-A515F', pairedAt: 1000, lastSeen: 1500 },
    { id: 'new', hwId: 'abc', name: 'SM-A515F', pairedAt: 2000, lastSeen: 2100 },
    { id: 'older', hwId: 'abc', name: 'SM-A515F', pairedAt: null, lastSeen: 500 },
    { id: 'other', hwId: 'xyz', name: 'Pixel 7', pairedAt: 1800, lastSeen: 3000 }
  ]);
  assert.deepEqual(plan, [
    { from: 'old', into: 'new' },
    { from: 'older', into: 'new' }
  ]);
});

test('no duplicates -> empty plan', () => {
  assert.deepEqual(planMerges([{ id: 'a', hwId: '1', name: 'X', pairedAt: 1 }, { id: 'b', hwId: '2', name: 'X', pairedAt: 2 }]), []);
  assert.deepEqual(planMerges([]), []);
  assert.deepEqual(planMerges(null), []);
});

test('records without hwId are never merged automatically (a name match is not proof)', () => {
  assert.deepEqual(planMerges([
    { id: 'legacy', hwId: null, name: 'SM-A515F', pairedAt: null, lastSeen: 1000 },
    { id: 'new', hwId: 'abc', name: 'SM-A515F', pairedAt: 2000, lastSeen: 2500 }
  ]), []);
  assert.deepEqual(planMerges([{ id: 'l1', name: 'X', lastSeen: 1 }, { id: 'l2', hwId: '  ', name: 'X', lastSeen: 2 }]), []);
});

test('commands are never merged', () => {
  assert.deepEqual(MERGE_COLLECTIONS, ['sms', 'calls', 'locations']);
});

test('sameRecord: identical data (mergedFrom ignored) vs anything different', () => {
  const ts = (ms) => ({ ms, isEqual: (o) => !!o && o.ms === ms });
  const a = { address: '+91', body: 'hi', type: 'out', ts: ts(5) };
  assert.ok(sameRecord(a, { ...a, ts: ts(5), mergedFrom: 'old' }));
  assert.ok(sameRecord({ ...a, mergedFrom: 'x' }, { ...a, mergedFrom: 'y' }));
  assert.ok(!sameRecord(a, { ...a, body: 'FAKE' }));
  assert.ok(!sameRecord(a, { ...a, ts: ts(6) }));
  assert.ok(!sameRecord(a, { ...a, extra: 1 }));
  assert.ok(!sameRecord(a, { address: '+91', body: 'hi', type: 'out' }));
  assert.ok(sameRecord({ p: { x: [1, 2] } }, { p: { x: [1, 2] } }));
  assert.ok(!sameRecord({ p: { x: [1, 2] } }, { p: { x: [2, 1] } }));
  assert.ok(!sameRecord(null, a));
});

test('only the server-set pairedAt orders duplicates; a phone-written lastSeen cannot win', () => {
  assert.deepEqual(planMerges([
    { id: 'current', hwId: 'abc', pairedAt: 2000, lastSeen: 2100 },
    { id: 'tampered', hwId: 'abc', pairedAt: null, lastSeen: 9e12 }
  ]), [{ from: 'tampered', into: 'current' }]);
});
