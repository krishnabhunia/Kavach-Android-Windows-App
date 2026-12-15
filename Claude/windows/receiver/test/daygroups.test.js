'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { dayBucket, groupByDay, BUCKETS } = require('../src/shared/daygroups.js');

// Fixed reference: Wednesday 2026-12-16 10:00 local.
const NOW = new Date(2026, 11, 16, 10, 0, 0).getTime();
const at = (y, m, d, h = 12) => new Date(y, m - 1, d, h).getTime();

test('today and earlier-today both bucket as Today', () => {
  assert.equal(dayBucket(NOW, NOW), 'Today');
  assert.equal(dayBucket(at(2026, 12, 16, 1), NOW), 'Today');
});

test('yesterday', () => {
  assert.equal(dayBucket(at(2026, 12, 15), NOW), 'Yesterday');
});

test('earlier this week (Monday) is This week, not Yesterday', () => {
  assert.equal(dayBucket(at(2026, 12, 14), NOW), 'This week'); // Mon
});

test('previous week', () => {
  assert.equal(dayBucket(at(2026, 12, 9), NOW), 'Previous week'); // prior Wed
});

test('earlier in the same month is This month', () => {
  assert.equal(dayBucket(at(2026, 12, 2), NOW), 'This month');
});

test('a prior month is Older', () => {
  assert.equal(dayBucket(at(2026, 11, 20), NOW), 'Older');
  assert.equal(dayBucket(at(2025, 12, 16), NOW), 'Older');
});

test('null timestamp buckets as Today', () => {
  assert.equal(dayBucket(null, NOW), 'Today');
});

test('groupByDay returns buckets in display order with items preserved', () => {
  const items = [
    { ts: at(2026, 11, 20) }, // Older
    { ts: NOW },              // Today
    { ts: at(2026, 12, 15) }, // Yesterday
    { ts: at(2026, 12, 16, 2) }, // Today
  ];
  const groups = groupByDay(items, (x) => x.ts, NOW);
  assert.deepEqual(groups.map((g) => g.bucket), ['Today', 'Yesterday', 'Older']);
  assert.equal(groups[0].items.length, 2); // two Today items, input order kept
  assert.equal(groups[0].items[0].ts, NOW);
});

test('BUCKETS order is stable', () => {
  assert.deepEqual(BUCKETS, ['Today', 'Yesterday', 'This week', 'Previous week', 'This month', 'Older']);
});
