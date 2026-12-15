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
