'use strict';

// The exact Kavach Kid version of a child's phone, as Kavach Desktop words it.
const test = require('node:test');
const assert = require('node:assert/strict');
const { kidLine, kidDetail, kidIsBeta, stamp } = require('../src/shared/kid.js');

test('a release: version, channel, and up to date or behind', () => {
  const kid = { appVersion: '1.23.0', appBuild: '1.23.0', appChannel: 'release' };
  assert.deepEqual(kidLine(kid, '1.23.0'), { text: 'Kavach Kid 1.23.0 · Release', status: 'up to date', kind: 'ok' });
  assert.deepEqual(kidLine(kid, '1.24.0'), { text: 'Kavach Kid 1.23.0 · Release', status: 'behind 1.24.0', kind: 'behind' });
  assert.deepEqual(kidLine({ appVersion: '1.9.0' }, '1.10.0').status, 'behind 1.10.0');   // numbers, not decimals
  assert.deepEqual(kidLine(kid, null), { text: 'Kavach Kid 1.23.0 · Release', status: '', kind: '' });
});

test('a Kid from 1.20.0 to 1.22.0 sends only appVersion and still reads as a release', () => {
  assert.deepEqual(kidLine({ appVersion: '1.21.0' }, '1.23.0'), { text: 'Kavach Kid 1.21.0 · Release', status: 'behind 1.23.0', kind: 'behind' });
});

test('a beta shows its own label and is never called up to date or behind', () => {
  const beta = { appVersion: '1.24.0', appBuild: '1.24.0-beta.412', appChannel: 'beta' };
  assert.deepEqual(kidLine(beta, '1.23.0'), { text: 'Kavach Kid 1.24.0-beta.412 · Beta', status: '', kind: 'beta' });
  assert.equal(kidIsBeta({ appBuild: '1.24.0-beta.412' }), true);
  assert.equal(kidIsBeta({ appBuild: '1.24.0', appChannel: 'release' }), false);
  assert.equal(kidIsBeta(null), false);
});

test('a strange build label is not shown', () => {
  for (const appBuild of ['<b>1.24.0-beta</b>', '9.9.9-beta.1', '1.24.0-beta.' + '9'.repeat(60), 42]) {
    assert.equal(kidLine({ appVersion: '1.24.0', appBuild, appChannel: 'beta' }, null).text, 'Kavach Kid 1.24.0 · Beta', String(appBuild));
  }
});

test('an older Kid keeps the wording it had', () => {
  assert.deepEqual(kidLine({ name: 'Redmi' }, '1.23.0'), { text: 'Kavach Kid older than 1.20.0', status: '', kind: '' });
  assert.deepEqual(kidLine(null, '1.23.0'), { text: 'Kavach Kid older than 1.20.0', status: '', kind: '' });
});

test('the detail line shows only what the Kid sent', () => {
  assert.equal(kidDetail({ appVersionCode: 1023000, appBuiltOn: '24-Dec-2026' }, '24-Dec-2026, 03:12'),
    'Build 1023000 · built 24-Dec-2026 · updated itself on 24-Dec-2026, 03:12');
  assert.equal(kidDetail({ appVersionCode: 1023000 }, ''), 'Build 1023000');
  assert.equal(kidDetail({ appVersionCode: 'x', appBuiltOn: 'y'.repeat(30) }, ''), '');
  assert.equal(kidDetail({}, ''), '');
  assert.equal(kidDetail(null, 'x'), '');
});

test('stamp writes 24-Dec-2026, 03:12 in the PC time zone and nothing for no time', () => {
  const ms = new Date(2026, 11, 24, 3, 12).getTime();
  assert.equal(stamp(ms), '24-Dec-2026, 03:12');
  assert.equal(stamp(null), '');
  assert.equal(stamp(0), '');
  assert.equal(stamp(NaN), '');
});
