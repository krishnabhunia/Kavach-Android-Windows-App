'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { haversineMeters, pathMeters, formatDistance } = require('../src/shared/geo.js');

test('distance between identical points is 0', () => {
  assert.equal(haversineMeters({ lat: 18.52, lng: 73.85 }, { lat: 18.52, lng: 73.85 }), 0);
});

test('~1 km north is about 1000 m', () => {
  const d = haversineMeters({ lat: 18.5200, lng: 73.8500 }, { lat: 18.5290, lng: 73.8500 });
  assert.ok(Math.abs(d - 1000) < 20, 'got ' + d);
});

test('pathMeters sums the legs', () => {
  const pts = [{ lat: 18.52, lng: 73.85 }, { lat: 18.529, lng: 73.85 }, { lat: 18.538, lng: 73.85 }];
  const total = pathMeters(pts);
  assert.ok(Math.abs(total - 2000) < 40, 'got ' + total);
});

test('formatDistance: metres under 1 km, km above', () => {
  assert.equal(formatDistance(420), '420 m');
  assert.equal(formatDistance(999), '999 m');
  assert.equal(formatDistance(3120), '3.1 km');
  assert.equal(formatDistance(15000), '15 km');
});

test('formatDistance handles bad input', () => {
  assert.equal(formatDistance(NaN), '');
  assert.equal(formatDistance(-5), '');
});

test('null points give 0', () => {
  assert.equal(haversineMeters(null, { lat: 1, lng: 1 }), 0);
  assert.equal(pathMeters([{ lat: 1, lng: 1 }]), 0);
});

// ---- 1.20.0: an old fix from far away must not become part of today's journey ----
const { JOURNEY_GAP_MS, splitJourneys } = require('../src/shared/geo.js');

test('splitJourneys cuts the path where fixes are more than 6 hours apart', () => {
  const h = 60 * 60 * 1000;
  const t0 = Date.UTC(2026, 11, 10, 6);
  assert.equal(JOURNEY_GAP_MS, 6 * h);
  // One fix in Pune, then (days later) three fixes around Bhupati Nagar, West Bengal.
  const pune = { lat: 18.5204, lng: 73.8567, t: t0 };
  const a = { lat: 21.9000, lng: 87.7400, t: t0 + 120 * h };
  const b = { lat: 21.9010, lng: 87.7410, t: t0 + 120 * h + 60_000 };
  const c = { lat: 21.9010, lng: 87.7410, t: t0 + 121 * h };
  const journeys = splitJourneys([pune, a, b, c]);
  assert.deepEqual(journeys.map((j) => j.length), [1, 3]);
  // Joined as one path (the old behaviour) this is ~1,500 km; the current journey is ~150 m.
  assert.ok(pathMeters([pune, a, b, c]) > 1_400_000);
  const current = pathMeters(journeys[journeys.length - 1]);
  assert.ok(current > 100 && current < 200, String(current));
});

test('splitJourneys keeps close fixes together and handles odd input', () => {
  const h = 60 * 60 * 1000;
  const p = (t) => ({ lat: 1, lng: 1, t });
  assert.deepEqual(splitJourneys([p(1), p(1 + 6 * h)]).map((j) => j.length), [2]);        // exactly 6 h: same journey
  assert.deepEqual(splitJourneys([p(1), p(2 + 6 * h)]).map((j) => j.length), [1, 1]);     // just over: new journey
  assert.deepEqual(splitJourneys([p(1), { lat: 1, lng: 1 }, p(10)]).map((j) => j.length), [3]); // a fix without a time stays
  assert.deepEqual(splitJourneys([p(1), { lat: 'x', lng: 1, t: 5 }, null, p(9)]).map((j) => j.length), [2]);
  assert.deepEqual(splitJourneys([p(1), p(100)], 50).map((j) => j.length), [1, 1]);        // custom gap
  assert.deepEqual(splitJourneys([]), []);
  assert.deepEqual(splitJourneys(null), []);
});
