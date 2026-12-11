'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { planMerges, MERGE_COLLECTIONS } = require('../src/shared/merge.js');

test('same hwId: older records merge into the newest pairing', () => {
  const plan = planMerges([
    { id: 'old', hwId: 'abc', name: 'SM-A515F', pairedAt: 1000, lastSeen: 1500 },
    { id: 'new', hwId: 'abc', name: 'SM-A515F', pairedAt: 2000, lastSeen: 2100 },
    { id: 'older', hwId: 'abc', name: 'SM-A515F', pairedAt: null, lastSeen: 500 },
    { id: 'other', hwId: 'xyz', name: 'Pixel 7', pairedAt: 1800, lastSeen: 3000 }
  ]);
  assert.deepEqual(plan, [
    { from: 'old', into: 'new', reason: 'same-phone' },
    { from: 'older', into: 'new', reason: 'same-phone' }
  ]);
});

test('no duplicates -> empty plan', () => {
  assert.deepEqual(planMerges([{ id: 'a', hwId: '1', name: 'X', pairedAt: 1 }, { id: 'b', hwId: '2', name: 'X', pairedAt: 2 }]), []);
  assert.deepEqual(planMerges([]), []);
  assert.deepEqual(planMerges(null), []);
});

test('legacy record (no hwId) merges only into the one same-name phone paired after it went silent', () => {
  const plan = planMerges([
    { id: 'legacy', hwId: null, name: 'SM-A515F', pairedAt: null, lastSeen: 1000 },
    { id: 'new', hwId: 'abc', name: 'SM-A515F', pairedAt: 2000, lastSeen: 2500 }
  ]);
  assert.deepEqual(plan, [{ from: 'legacy', into: 'new', reason: 'legacy-same-name' }]);
});

test('legacy record still reporting after the new pairing is a different phone -> left alone', () => {
  assert.deepEqual(planMerges([
    { id: 'legacy', name: 'SM-A515F', lastSeen: 5000 },
    { id: 'new', hwId: 'abc', name: 'SM-A515F', pairedAt: 2000 }
  ]), []);
});

test('ambiguous legacy (two same-name phones) or different name -> left alone', () => {
  assert.deepEqual(planMerges([
    { id: 'legacy', name: 'SM-A515F', lastSeen: 1000 },
    { id: 'n1', hwId: 'a', name: 'SM-A515F', pairedAt: 2000 },
    { id: 'n2', hwId: 'b', name: 'SM-A515F', pairedAt: 3000 }
  ]), []);
  assert.deepEqual(planMerges([
    { id: 'legacy', name: 'Pixel 7', lastSeen: 1000 },
    { id: 'n1', hwId: 'a', name: 'SM-A515F', pairedAt: 2000 }
  ]), []);
  assert.deepEqual(planMerges([{ id: 'l1', name: 'X', lastSeen: 1 }, { id: 'l2', name: 'X', lastSeen: 2 }]), []);
});

test('commands are never merged', () => {
  assert.deepEqual(MERGE_COLLECTIONS, ['sms', 'calls', 'locations']);
});
