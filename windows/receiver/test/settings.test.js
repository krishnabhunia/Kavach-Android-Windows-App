'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const s = require('../src/shared/settings.js');
const u = require('../src/shared/update.js');
const f = require('../src/shared/format.js');

test('display name: alias first, then model, then id', () => {
  assert.equal(s.displayName({ alias: ' Riya ', name: 'SM-A515F' }, 'abcdefghij'), 'Riya');
  assert.equal(s.displayName({ name: 'SM-A515F' }, 'abcdefghij'), 'SM-A515F');
  assert.equal(s.displayName({}, 'abcdefghij'), 'abcdefgh');
});

test('rename: 1-40 characters, spaces squeezed', () => {
  assert.equal(s.cleanAlias('  Riya   phone '), 'Riya phone');
  assert.equal(s.cleanAlias('   '), null);
  assert.equal(s.cleanAlias('x'.repeat(41)), null);
});

test('remove is confirmed by typing the phone name', () => {
  assert.ok(s.isRemoveConfirmed(' riya  phone ', 'Riya phone'));
  assert.ok(s.isRemoveConfirmed('Riya phone', 'Riya phone'));
  assert.ok(!s.isRemoveConfirmed('Riya', 'Riya phone'));
  assert.ok(!s.isRemoveConfirmed('REMOVE', 'Riya phone'));
  assert.ok(!s.isRemoveConfirmed('', ''));
});

test('battery alert once per drop below 15% while not charging', () => {
  assert.ok(s.batteryAlert({ level: 20 }, { level: 14 }));
  assert.ok(!s.batteryAlert({ level: 14 }, { level: 12 }));
  assert.ok(!s.batteryAlert({ level: 20 }, { level: 10, charging: true }));
  assert.ok(s.batteryAlert({ level: 10, charging: true }, { level: 10 }));
  assert.ok(s.batteryAlert(null, { level: 5 }));
  assert.ok(!s.batteryAlert(null, { level: 15 }));
});

test('silent after 24 h, missed and rejected calls', () => {
  const now = 10 * 86400000;
  assert.ok(s.isSilent(now - 86400000, now));
  assert.ok(!s.isSilent(now - 86399999, now));
  assert.ok(!s.isSilent(null, now));
  assert.ok(s.isMissedCall('missed') && s.isMissedCall('rejected') && !s.isMissedCall('in'));
});

test('accounts: upsert replaces by key or uid, remove by key, parse rejects junk', () => {
  let l = s.upsertAccount([], { key: '[DEFAULT]', email: 'a@x', uid: 'A' });
  l = s.upsertAccount(l, { key: 'acct-2', email: 'b@x', uid: 'B' });
  l = s.upsertAccount(l, { key: 'acct-3', email: 'a@x', uid: 'A' });
  assert.deepEqual(l.map((a) => a.key), ['acct-2', 'acct-3']);
  assert.deepEqual(s.removeAccount(l, 'acct-2').map((a) => a.key), ['acct-3']);
  assert.deepEqual(s.parseAccounts('{"x":1}'), []);
  assert.deepEqual(s.parseAccounts('nope'), []);
  assert.deepEqual(s.parseAccounts('[{"key":"k","uid":"u"},{"key":1}]'), [{ key: 'k', email: '', uid: 'u' }]);
});

test('release date format and mailto', () => {
  assert.equal(s.formatReleaseDate(Date.UTC(2026, 11, 12, 12)), '12-Dec-2026');
  const url = s.mailtoUrl({ appName: 'Kavach Desktop', version: '1.11.0', type: 'Bug', when: '12-Dec-2026 10:00', os: 'Windows 11' });
  assert.ok(url.startsWith('mailto:kri.subsc@gmail.com?subject=' + encodeURIComponent('[Kavach Desktop 1.11.0] Bug')));
  assert.ok(decodeURIComponent(url).includes('Report type: Bug'));
  assert.ok(s.isAllowedExternal(url));
  assert.ok(s.isAllowedExternal(s.LINKEDIN_URL) && s.isAllowedExternal(s.FACEBOOK_URL));
  assert.ok(!s.isAllowedExternal('https://evil.example/'));
  assert.ok(!s.isAllowedExternal('mailto:someone@else?x'));
});

test('releases list: claude-v tags only, newest first, drafts skipped', () => {
  // Since 1.19.1 a release counts only when it carries its own latest.json (see update.test.js).
  const assets = [{ name: 'latest.json' }];
  const list = u.parseReleases([
    { tag_name: 'claude-v1.10.0', published_at: '2026-12-11T10:00:00Z', assets },
    { tag_name: 'claude-v1.11.0', published_at: '2026-12-12T10:00:00Z', assets },
    { tag_name: 'claude-v1.9.0', draft: true, assets },
    { tag_name: 'v2.0.0', assets },
    { tag_name: 'claude-v1.10.1', assets }
  ]);
  assert.deepEqual(list.map((r) => r.version), ['1.11.0', '1.10.1', '1.10.0']);
  assert.deepEqual(u.parseReleases({}), []);
  assert.equal(u.tagFeedUrl('claude-v1.10.0'), u.ASSET_PREFIX + 'claude-v1.10.0/latest.json');
});

test('locate status explains failures', () => {
  assert.equal(f.locateStatus('failed', 'location_off'), 'The phone could not get a location: location is turned off on the phone.');
  assert.equal(f.locateStatus('failed', 'weird'), 'The phone could not get a location.');
  assert.equal(f.locateStatus('done'), 'Location received.');
});

test('releaseDateFromBuildInfo shows the build day, or nothing', () => {
  // Local-time formatting: build the expected text the same way.
  const iso = '2026-12-15T08:27:22Z';
  assert.equal(s.releaseDateFromBuildInfo({ builtAt: iso }), s.formatReleaseDate(Date.parse(iso)));
  assert.match(s.releaseDateFromBuildInfo({ builtAt: iso }), /^1[56]-Dec-2026$/);
  for (const bad of [null, undefined, {}, { builtAt: '' }, { builtAt: 'yesterday' }, { builtAt: 12345 }]) {
    assert.equal(s.releaseDateFromBuildInfo(bad), '', JSON.stringify(bad));
  }
});
