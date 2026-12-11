'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const u = require('../src/shared/update.js');

test('versions compare as numbers, not decimals', () => {
  assert.ok(u.isNewer('1.10.0', '1.9.0'));
  assert.ok(u.isNewer('1.7', '1.6.2'));
  assert.ok(u.isNewer('2.0.0', '1.99.9'));
  assert.ok(!u.isNewer('1.9.0', '1.9'));
  assert.ok(!u.isNewer('1.8.0', '1.9.0'));
  assert.ok(!u.isNewer('junk', '1.0.0'));
  assert.ok(u.isNewer('1.0.0', 'junk'));
  assert.deepEqual(u.parseVersion('1.10.0-beta.5'), [1, 10, 0]);
  assert.equal(u.parseVersion('1'), null);
  assert.equal(u.parseVersion('1.2.3.4'), null);
});

const sha = 'a'.repeat(64);
const feed = (over = {}) => ({
  version: '1.10.0',
  windows: {
    installer: { url: u.ASSET_PREFIX + 'claude-v1.10.0/KavachDesktop_Setup_1.10.0.exe', sha256: sha },
    portable: { url: u.ASSET_PREFIX + 'claude-v1.10.0/KavachDesktop_1.10.0.exe', sha256: 'B'.repeat(64) },
    ...over
  }
});

test('pickWindowsAsset picks installer or portable', () => {
  const i = u.pickWindowsAsset(feed(), false);
  assert.equal(i.name, 'KavachDesktop_Setup_1.10.0.exe');
  assert.equal(i.version, '1.10.0');
  const p = u.pickWindowsAsset(feed(), true);
  assert.equal(p.name, 'KavachDesktop_1.10.0.exe');
  assert.equal(p.sha256, 'b'.repeat(64));
});

test('pickWindowsAsset rejects foreign hosts, bad hashes, bad names, junk', () => {
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: 'https://evil.example/x.exe', sha256: sha } }), false), null);
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'v/x.exe', sha256: 'abc' } }), false), null);
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'v/..%2F..%2Fx.exe', sha256: sha } }), false), null);
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'v/x.msi', sha256: sha } }), false), null);
  assert.equal(u.pickWindowsAsset({ version: 'latest', windows: {} }, false), null);
  assert.equal(u.pickWindowsAsset(null, true), null);
});
