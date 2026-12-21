'use strict';

// Design KL-r1 (approved Q1-Q6): tracking joins its whole session; Locate now
// draws one jump from the last ping; older pins are never joined.
const test = require('node:test');
const assert = require('node:assert/strict');
const { buildMapModel, formatGap, arcLabel, mapReadout, validFix } = require('../src/shared/mapmodel.js');
const { arcPoints, haversineMeters } = require('../src/shared/geo.js');

const MIN = 60_000;
const T0 = Date.UTC(2026, 11, 21, 4, 35); // 10:05 IST
const fmt = (ms) => (ms === null ? '?' : 'T+' + Math.round((ms - T0) / MIN));
// ~111 m north per 0.001 deg latitude.
const fix = (id, minute, extra) => Object.assign({ id, lat: 18.52 + minute * 0.001, lng: 73.85, t: T0 + minute * MIN }, extra);
const newestFirst = (arr) => arr.slice().sort((a, b) => b.t - a.t);

test('no usable fix -> nothing to draw', () => {
  assert.equal(buildMapModel([], null).mode, 'none');
  assert.equal(buildMapModel(null, null).mode, 'none');
  assert.equal(buildMapModel([{ lat: 'x', lng: 1 }, { lat: 91, lng: 0 }, null], null).mode, 'none');
  assert.equal(mapReadout(buildMapModel([], null), fmt), '');
});

test('validFix rejects missing, non-numeric and out-of-range coordinates', () => {
  assert.equal(validFix({ lat: 18.5, lng: 73.8 }), true);
  assert.equal(validFix({ lat: NaN, lng: 73.8 }), false);
  assert.equal(validFix({ lat: 18.5, lng: 181 }), false);
  assert.equal(validFix(undefined), false);
});

test('live tracking joins every point of the session, oldest to newest', () => {
  const pts = [0, 1, 2, 3, 4].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const old = fix('old', -600, { cmdId: 'loc0' });
  const m = buildMapModel(newestFirst([...pts, old]), { cmdId: 'trk', active: true, points: pts });
  assert.equal(m.mode, 'track');
  assert.equal(m.active, true);
  assert.deepEqual(m.trail.map((j) => j.map((p) => p.id)), [['t0', 't1', 't2', 't3', 't4']]);
  assert.equal(m.start.id, 't0');
  assert.equal(m.end, null, 'no Stop marker while running');
  assert.equal(m.latest.id, 't4');
  assert.deepEqual(m.pins.map((p) => p.id), ['old'], 'older pins stay, never joined');
  assert.equal(m.segment, null);
  assert.match(mapReadout(m, fmt), /^📍 \d+ m from the previous point · path \d+ m since T\+0$/);
});

test('the trail is not capped by the 20-fix feed: session points come from their own query', () => {
  const pts = Array.from({ length: 300 }, (_, i) => fix('t' + i, i, { cmdId: 'trk', track: true }));
  const feed = newestFirst(pts).slice(0, 20);
  const m = buildMapModel(feed, { cmdId: 'trk', active: true, points: pts });
  assert.equal(m.trail.flat().length, 300);
  assert.equal(m.start.id, 't0');
});

test('a feed point not yet in the session query still extends the trail', () => {
  const pts = [0, 1].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const fresh = fix('t2', 2, { cmdId: 'trk', track: true });
  const m = buildMapModel(newestFirst([...pts, fresh]), { cmdId: 'trk', active: true, points: pts });
  assert.deepEqual(m.trail[0].map((p) => p.id), ['t0', 't1', 't2']);
});

test('Q2: after Stop the finished trail stays, with a Stop marker and a trip summary', () => {
  const pts = [0, 10, 20, 37].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const m = buildMapModel(newestFirst(pts), { cmdId: 'trk', active: false, points: pts });
  assert.equal(m.mode, 'track');
  assert.equal(m.active, false);
  assert.equal(m.end.id, 't37');
  assert.match(mapReadout(m, fmt), /^🧭 Trip [\d.]+ (m|km) · T\+0 → T\+37 \(37 min\)$/);
});

test('Q3: Locate now answered during tracking is one more trail point, no jump', () => {
  const pts = [0, 1, 2].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const loc = fix('loc', 3, { cmdId: 'locX' });
  const m = buildMapModel(newestFirst([...pts, loc]), { cmdId: 'trk', active: true, points: pts });
  assert.equal(m.mode, 'track');
  assert.equal(m.segment, null);
  assert.deepEqual(m.trail[0].map((p) => p.id), ['t0', 't1', 't2', 'loc']);
});

test('Locate now before the phone sent its first tracked point is still a spot check', () => {
  const a = fix('a', 0, { cmdId: 'l1' });
  const b = fix('b', 5, { cmdId: 'l2' });
  const m = buildMapModel([b, a], { cmdId: 'trk', active: true, points: [] });
  assert.equal(m.mode, 'spot');
  assert.equal(m.segment.from.id, 'a');
});

test('Locate now after a finished track: ONE jump from the last tracked ping, trail cleared', () => {
  const pts = [0, 10, 20].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const loc = fix('loc', 67, { cmdId: 'l1' });
  const m = buildMapModel(newestFirst([...pts, loc]), { cmdId: 'trk', active: false, points: pts });
  assert.equal(m.mode, 'spot');
  assert.deepEqual(m.trail, []);
  assert.equal(m.segment.from.id, 't20');
  assert.equal(m.segment.to.id, 'loc');
  assert.equal(m.segment.gapMs, 47 * MIN);
  assert.deepEqual(m.pins.map((p) => p.id), ['t10', 't0']);
  assert.match(arcLabel(m.segment), /^[\d.]+ (m|km) · 47 min$/);
  assert.match(mapReadout(m, fmt), /^📍 [\d.]+ (m|km) from the last ping \(T\+20\) · 47 min apart$/);
});

test('Locate now again: the earlier jump is gone, only the newest pair is joined', () => {
  const a = fix('a', 0, { cmdId: 'l1' });
  const b = fix('b', 47, { cmdId: 'l2' });
  const c = fix('c', 83, { cmdId: 'l3' });
  const m = buildMapModel([c, b, a], null);
  assert.equal(m.mode, 'spot');
  assert.equal(m.segment.from.id, 'b');
  assert.equal(m.segment.to.id, 'c');
  assert.deepEqual(m.pins.map((p) => p.id), ['a'], 'a is a grey pin, not joined');
});

test('edge 1: the first location ever has no line', () => {
  const m = buildMapModel([fix('a', 0)], null);
  assert.equal(m.mode, 'spot');
  assert.equal(m.segment, null);
  assert.equal(mapReadout(m, fmt), '📍 First location for this phone');
});

test('Q5: inside the last ping\'s accuracy circle -> "same place", no line', () => {
  const a = fix('a', 0, { accuracy: 20 });
  const b = Object.assign(fix('b', 30), { lat: a.lat + 0.0001 }); // ~11 m away
  const m = buildMapModel([b, a], null);
  assert.equal(m.segment.same, true);
  assert.equal(mapReadout(m, fmt), '📍 Same place as T+0 (within 20 m)');
  const far = buildMapModel([fix('c', 30), a], null);
  assert.equal(far.segment.same, false);
});

test('Q4: a very old last ping still gets the jump, with the gap written on it', () => {
  const a = fix('a', 0);
  const b = fix('b', 3 * 24 * 60);
  const m = buildMapModel([b, a], null);
  assert.equal(m.segment.same, false);
  assert.match(arcLabel(m.segment), / · 3 days$/);
});

test('Q2: a tracked fix this PC no longer shows (child switched) -> pins only, no lines', () => {
  const pts = [0, 1, 2].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const m = buildMapModel(newestFirst(pts), null);
  assert.equal(m.mode, 'plain');
  assert.equal(m.segment, null);
  assert.deepEqual(m.trail, []);
  assert.equal(m.pins.length, 2);
  assert.equal(mapReadout(m, fmt), '');
});

test('a gap over 6 h inside one session breaks the trail', () => {
  const pts = [fix('a', 0, { cmdId: 'trk', track: true }), fix('b', 1, { cmdId: 'trk', track: true }), fix('c', 7 * 60, { cmdId: 'trk', track: true })];
  const m = buildMapModel(newestFirst(pts), { cmdId: 'trk', active: true, points: pts });
  assert.deepEqual(m.trail.map((j) => j.length), [2, 1]);
});

test('formatGap', () => {
  assert.equal(formatGap(20_000), 'less than a minute');
  assert.equal(formatGap(47 * MIN), '47 min');
  assert.equal(formatGap(120 * MIN), '2 h');
  assert.equal(formatGap(185 * MIN), '3 h 5 min');
  assert.equal(formatGap(26 * 60 * MIN), '26 h');
  assert.equal(formatGap(3 * 24 * 60 * MIN), '3 days');
  assert.equal(formatGap(NaN), '');
  assert.equal(formatGap(-5), '');
  assert.equal(arcLabel(null), '');
});

test('arcPoints bends between the two pings and ends exactly on them', () => {
  const a = { lat: 18.52, lng: 73.85 };
  const b = { lat: 18.54, lng: 73.87 };
  const pts = arcPoints(a, b);
  assert.equal(pts.length, 25);
  assert.deepEqual(pts[0], a);
  assert.ok(Math.abs(pts[24].lat - b.lat) < 1e-12 && Math.abs(pts[24].lng - b.lng) < 1e-12);
  const mid = pts[12];
  const straightMid = { lat: (a.lat + b.lat) / 2, lng: (a.lng + b.lng) / 2 };
  assert.ok(haversineMeters(mid, straightMid) > 100, 'the arc must visibly bend');
  assert.deepEqual(arcPoints(a, a).length, 2);
  assert.deepEqual(arcPoints(a, { lat: 'x' }), []);
  assert.deepEqual(arcPoints(null, b), []);
});

// Codex review on PR #80: a Locate now that joined the running trail was lost
// once the 20-fix feed rolled past it, and after Stop it turned the trip into a jump.
test('Q3: a Locate now that joined the trail stays after it leaves the feed', () => {
  const before = [0, 1, 2].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const loc = fix('loc', 3, { cmdId: 'locX' });
  const first = buildMapModel(newestFirst([...before, loc]), { cmdId: 'trk', active: true, points: before });
  assert.deepEqual(first.joined.map((f) => f.id), ['loc'], 'the caller is told which fix joined');
  // 25 more tracked points: the 20-fix feed no longer holds loc; the caller hands it back.
  const after = Array.from({ length: 25 }, (_, i) => fix('u' + i, 4 + i, { cmdId: 'trk', track: true }));
  const all = [...before, ...after];
  const feed = newestFirst(all).slice(0, 20);
  const m = buildMapModel(feed, { cmdId: 'trk', active: true, points: [...all, ...first.joined] });
  assert.ok(m.trail.flat().some((p) => p.id === 'loc'), 'loc is still on the trail');
  assert.deepEqual(m.joined, [], 'nothing new joined');
});

test('Q3: Stop right after a Locate now keeps the trip, not a jump', () => {
  const pts = [0, 1, 2].map((m) => fix('t' + m, m, { cmdId: 'trk', track: true }));
  const loc = fix('loc', 3, { cmdId: 'locX' });
  const m = buildMapModel(newestFirst([...pts, loc]), { cmdId: 'trk', active: false, points: [...pts, loc] });
  assert.equal(m.mode, 'track');
  assert.equal(m.end.id, 'loc');
  assert.equal(m.segment, null);
  assert.match(mapReadout(m, fmt), /^🧭 Trip /);
});
