'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { PRESETS, durationLabel, trackStatusText, isActive, DEFAULT_INTERVAL_SEC } = require('../src/shared/track.js');

test('presets match the Kid durations', () => {
  assert.deepEqual(PRESETS.map((p) => p.min), [15, 60, 120, 480, 1440]);
  assert.equal(DEFAULT_INTERVAL_SEC, 60);
});

test('durationLabel uses preset labels, falls back sensibly', () => {
  assert.equal(durationLabel(15), '15 min');
  assert.equal(durationLabel(60), '1 hour');
  assert.equal(durationLabel(1440), '24 hours');
  assert.equal(durationLabel(180), '3 h');
  assert.equal(durationLabel(45), '45 min');
});

test('trackStatusText reflects status and point count', () => {
  assert.equal(trackStatusText('pending', 60, 0), 'Starting tracking (1 hour)…');
  assert.equal(trackStatusText('running', 60, 12), 'Tracking for 1 hour · 12 points');
  assert.equal(trackStatusText('running', 15, 1), 'Tracking for 15 min · 1 point');
  assert.equal(trackStatusText('done', 120, 30), 'Tracking finished · 30 points');
  assert.equal(trackStatusText('stopped', 60, 5), 'Tracking stopped · 5 points');
  assert.equal(trackStatusText('superseded', 60, 5), 'Replaced by a newer tracking request');
  assert.equal(trackStatusText('weird', 60, 5), '');
});

test('isActive is true only while pending or running', () => {
  assert.ok(isActive('pending'));
  assert.ok(isActive('running'));
  assert.ok(!isActive('done'));
  assert.ok(!isActive('stopped'));
  assert.ok(!isActive('superseded'));
});

// ---- 1.20.0: a request the phone never answers must not stay "pending" for ever ----
const { PENDING_GRACE_MIN, MIN_KID_VERSION, pendingExpiresAt, isPendingExpired, needsPendingHint } = require('../src/shared/track.js');

test('a pending request expires after its duration plus the grace, and only then', () => {
  const asked = Date.UTC(2026, 11, 15, 11, 45);
  const min = 60_000;
  assert.equal(PENDING_GRACE_MIN, 15);
  assert.equal(pendingExpiresAt(asked, 15), asked + 30 * min);
  assert.equal(isPendingExpired('pending', asked, 15, asked + 30 * min - 1), false);
  assert.equal(isPendingExpired('pending', asked, 15, asked + 30 * min), true);
  // The screenshot case: a 15 min request still "Starting…" 19 hours later.
  assert.equal(isPendingExpired('pending', asked, 15, asked + 19 * 60 * min), true);
  // Longer requests wait longer.
  assert.equal(isPendingExpired('pending', asked, 1440, asked + 19 * 60 * min), false);
});

test('only a pending request with a known time can expire', () => {
  const now = Date.UTC(2026, 11, 16);
  for (const status of ['running', 'done', 'stopped', 'stop', 'superseded', 'expired', null, undefined]) {
    assert.equal(isPendingExpired(status, 1, 15, now), false, String(status));
  }
  for (const asked of [null, undefined, 0, -5, NaN, 'x']) {
    assert.equal(isPendingExpired('pending', asked, 15, now), false, String(asked));
  }
  assert.equal(isPendingExpired('pending', 1, 15, NaN), false);
  // A missing or bad duration falls back to 1 hour, never to "expire at once".
  assert.equal(isPendingExpired('pending', 1000, undefined, 1000 + 74 * 60_000), false);
  assert.equal(isPendingExpired('pending', 1000, undefined, 1000 + 75 * 60_000), true);
});

test('the "no answer" hint appears after a minute of pending, not before, not for other states', () => {
  assert.equal(needsPendingHint('pending', 1000, 1000 + 60_000), false);
  assert.equal(needsPendingHint('pending', 1000, 1000 + 60_001), true);
  assert.equal(needsPendingHint('running', 1000, 1000 + 600_000), false);
  assert.equal(needsPendingHint('pending', null, 1000 + 600_000), false);
});

test('stop and expired have their own status lines and are not active', () => {
  assert.equal(trackStatusText('stop', 15, 0), 'Stop sent · waiting for the phone');
  assert.equal(trackStatusText('expired', 15, 0), 'Tracking request expired · the phone did not answer');
  assert.equal(isActive('stop'), false);
  assert.equal(isActive('expired'), false);
  assert.equal(MIN_KID_VERSION, '1.19.0');
});

test('effectiveStatus only changes how an overdue pending request is shown', () => {
  const { effectiveStatus } = require('../src/shared/track.js');
  const asked = Date.UTC(2026, 11, 15, 11, 45);
  const min = 60_000;
  assert.equal(effectiveStatus('pending', asked, 15, asked + 10 * min), 'pending');
  assert.equal(effectiveStatus('pending', asked, 15, asked + 30 * min), 'expired');
  // The phone started late (minute 25) while this PC was offline: once the server
  // says "running", that is what shows, however long ago the request was made.
  assert.equal(effectiveStatus('running', asked, 15, asked + 35 * min), 'running');
  for (const st of ['done', 'stopped', 'stop', 'superseded', 'expired']) {
    assert.equal(effectiveStatus(st, asked, 15, asked + 999 * min), st);
  }
  assert.equal(effectiveStatus(undefined, asked, 15, asked), null);
  assert.equal(effectiveStatus('pending', null, 15, asked + 999 * min), 'pending'); // unknown time never expires
});
