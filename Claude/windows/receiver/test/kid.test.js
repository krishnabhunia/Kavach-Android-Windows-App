'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { REPORTS_VERSION_FROM, kidVersion, kidVersionText, kidSupports, trackHint } = require('../src/shared/kid.js');

test('kidVersion reads only a valid appVersion', () => {
  assert.equal(kidVersion({ appVersion: '1.20.0' }), '1.20.0');
  assert.equal(kidVersion({ appVersion: ' 1.21 ' }), '1.21');
  for (const bad of [null, undefined, {}, { appVersion: '' }, { appVersion: 'latest' }, { appVersion: 120 }, { appVersion: '1.2.3.4' }]) {
    assert.equal(kidVersion(bad), null, JSON.stringify(bad));
  }
});

test('kidVersionText names the version, or says the Kid is too old to report one', () => {
  assert.equal(REPORTS_VERSION_FROM, '1.20.0');
  assert.equal(kidVersionText({ appVersion: '1.20.0' }), 'Kavach Kid 1.20.0');
  assert.equal(kidVersionText({ name: 'Redmi' }), 'Kavach Kid older than 1.20.0');
  assert.equal(kidVersionText(null), 'Kavach Kid older than 1.20.0');
});

test('kidSupports is true / false when known and null when unknown', () => {
  assert.equal(kidSupports({ appVersion: '1.20.0' }, '1.19.0'), true);
  assert.equal(kidSupports({ appVersion: '1.19.0' }, '1.19.0'), true);
  assert.equal(kidSupports({ appVersion: '1.18.2' }, '1.19.0'), false);
  assert.equal(kidSupports({}, '1.19.0'), null);
});

test('trackHint tells the parent what to do for each case', () => {
  assert.match(trackHint({}, '1.19.0'), /needs Kavach Kid 1\.19\.0 or later.*does not report its version \(older than 1\.20\.0\): update Kavach Kid/);
  assert.match(trackHint({ appVersion: '1.18.0' }, '1.19.0'), /has Kavach Kid 1\.18\.0, tracking needs 1\.19\.0 or later/);
  const ok = trackHint({ appVersion: '1.20.0' }, '1.19.0');
  assert.match(ok, /online with Location allowed/);
  assert.doesNotMatch(ok, /Update Kavach Kid/);
});
