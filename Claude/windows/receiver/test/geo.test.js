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
