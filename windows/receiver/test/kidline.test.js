'use strict';

// The exact Kavach Kid version of a child's phone, as Kavach Desktop words it.
const test = require('node:test');
const assert = require('node:assert/strict');
const { kidLine, kidBehind, kidDetail, kidIsBeta, stamp } = require('../src/shared/kid.js');

test('a release shows only its version: red when behind, the default colour when it is the latest (VB1)', () => {
  const kid = { appVersion: '1.23.0', appBuild: '1.23.0', appChannel: 'release' };
  assert.deepEqual(kidLine(kid, '1.23.0'), { text: 'Kavach Kid 1.23.0', kind: '', tip: '' });
  assert.deepEqual(kidLine(kid, '1.24.0'), { text: 'Kavach Kid 1.23.0', kind: 'behind', tip: 'Newest release is 1.24.0' });
  assert.equal(kidLine({ appVersion: '1.9.0' }, '1.10.0').kind, 'behind');   // numbers, not decimals
  assert.equal(kidLine({ appVersion: '1.10.0' }, '1.9.0').kind, '');
  assert.deepEqual(kidLine(kid, null), { text: 'Kavach Kid 1.23.0', kind: '', tip: '' });   // nothing known to compare with
  // No word for the channel and no "up to date" / "behind" any more: red alone says it.
  for (const newest of ['1.23.0', '1.24.0', null]) assert.doesNotMatch(kidLine(kid, newest).text, /Release|up to date|behind/);
});

test('a Kid from 1.20.0 to 1.22.0 sends only appVersion and is compared the same way', () => {
  assert.deepEqual(kidLine({ appVersion: '1.21.0' }, '1.23.0'), { text: 'Kavach Kid 1.21.0', kind: 'behind', tip: 'Newest release is 1.23.0' });
  assert.deepEqual(kidLine({ appVersion: '1.21.0' }, '1.21.0'), { text: 'Kavach Kid 1.21.0', kind: '', tip: '' });
});

test('a beta shows its beta name; it is red unless its number is above the newest full release', () => {
  const beta = { appVersion: '1.24.0', appBuild: '1.24.0-beta.412', appChannel: 'beta' };
  assert.deepEqual(kidLine(beta, '1.23.0'), { text: 'Kavach Kid 1.24.0-beta.412', kind: '', tip: '' });                              // a newer beta
  assert.deepEqual(kidLine(beta, '1.24.0'), { text: 'Kavach Kid 1.24.0-beta.412', kind: 'behind', tip: 'Newest release is 1.24.0' }); // its release is out
  const old = { appVersion: '1.22.0', appBuild: '1.22.0-beta.88', appChannel: 'beta' };
  assert.deepEqual(kidLine(old, '1.23.0'), { text: 'Kavach Kid 1.22.0-beta.88', kind: 'behind', tip: 'Newest release is 1.23.0' });
  assert.deepEqual(kidLine(beta, null), { text: 'Kavach Kid 1.24.0-beta.412', kind: '', tip: '' });
  assert.equal(kidBehind(beta, '1.23.0'), false);
  assert.equal(kidBehind(old, '1.23.0'), true);
  assert.equal(kidIsBeta({ appBuild: '1.24.0-beta.412' }), true);
  assert.equal(kidIsBeta({ appBuild: '1.24.0', appChannel: 'release' }), false);
  assert.equal(kidIsBeta(null), false);
});

test('a strange build label is not shown', () => {
  for (const appBuild of ['<b>1.24.0-beta</b>', '9.9.9-beta.1', '1.24.0-beta.' + '9'.repeat(60), 42]) {
    assert.equal(kidLine({ appVersion: '1.24.0', appBuild, appChannel: 'beta' }, null).text, 'Kavach Kid 1.24.0', String(appBuild));
  }
});

test('an older Kid keeps the wording it had, and is red: it is never the latest', () => {
  assert.deepEqual(kidLine({ name: 'Redmi' }, '1.23.0'), { text: 'Kavach Kid older than 1.20.0', kind: 'behind', tip: 'Newest release is 1.23.0' });
  assert.deepEqual(kidLine({ name: 'Redmi' }, null), { text: 'Kavach Kid older than 1.20.0', kind: 'behind', tip: '' });
  assert.deepEqual(kidLine(null, '1.23.0'), { text: 'Kavach Kid older than 1.20.0', kind: '', tip: '' });   // no phone chosen
  assert.equal(kidBehind(null, '1.23.0'), false);
});

test('the detail line shows only what the Kid sent', () => {
  assert.equal(kidDetail({ appVersionCode: 1023000, appBuiltOn: '24-Dec-2026' }, '24-Dec-2026, 03:12'),
    'Build 1023000 · built 24-Dec-2026 · updated itself on 24-Dec-2026, 03:12');
  assert.equal(kidDetail({ appVersionCode: 1023000 }, ''), 'Build 1023000');
  assert.equal(kidDetail({ appVersionCode: 'x', appBuiltOn: 'y'.repeat(30) }, ''), '');
  assert.equal(kidDetail({}, ''), '');
  assert.equal(kidDetail(null, 'x'), '');
  // A Kid that is behind names the newest release at the end; one that is the latest does not.
  assert.equal(kidDetail({ appVersion: '1.21.0', appVersionCode: 1021000, appBuiltOn: '20-Dec-2026' }, '', '1.23.0'),
    'Build 1021000 · built 20-Dec-2026 · newest release is 1.23.0');
  assert.equal(kidDetail({ appVersion: '1.23.0', appVersionCode: 1023000 }, '', '1.23.0'), 'Build 1023000');
  assert.equal(kidDetail({ name: 'old Kid' }, '', '1.23.0'), 'newest release is 1.23.0');
  assert.equal(kidDetail({ appVersion: '1.21.0' }, '', null), '');
});

test('stamp writes 24-Dec-2026, 03:12 in the PC time zone and nothing for no time', () => {
  const ms = new Date(2026, 11, 24, 3, 12).getTime();
  assert.equal(stamp(ms), '24-Dec-2026, 03:12');
  assert.equal(stamp(null), '');
  assert.equal(stamp(0), '');
  assert.equal(stamp(NaN), '');
});
