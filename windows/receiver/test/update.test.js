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
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'claude-v1.10.0/x.exe', sha256: 'abc' } }), false), null);
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'claude-v1.10.0/..%2F..%2Fx.exe', sha256: sha } }), false), null);
  assert.equal(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'claude-v1.10.0/x.msi', sha256: sha } }), false), null);
  // Control: the same entry with a good hash and an .exe name is accepted.
  assert.ok(u.pickWindowsAsset(feed({ installer: { url: u.ASSET_PREFIX + 'claude-v1.10.0/x.exe', sha256: sha } }), false));
  assert.equal(u.pickWindowsAsset({ version: 'latest', windows: {} }, false), null);
  assert.equal(u.pickWindowsAsset(null, true), null);
});

test('the feed lives in the public Kavach repo, at a fixed address', () => {
  assert.equal(u.REPO, 'krishnabhunia/kavach-android-windows-app');
  assert.equal(u.ASSET_PREFIX, 'https://github.com/krishnabhunia/kavach-android-windows-app/releases/download/');
  assert.equal(u.FEED_URL, u.ASSET_PREFIX + 'claude-feed/latest.json');
  assert.equal(u.tagFeedUrl('claude-v1.10.0'), u.ASSET_PREFIX + 'claude-v1.10.0/latest.json');
  assert.ok(u.RELEASES_API.startsWith('https://api.github.com/repos/' + u.REPO + '/releases'));
});

test('assetParts accepts only <tag>/<name> inside the Kavach repo', () => {
  assert.deepEqual(u.assetParts(u.ASSET_PREFIX + 'claude-v1.10.0/a.exe'), { tag: 'claude-v1.10.0', name: 'a.exe' });
  // GitHub writes the repo as Kavach-Android-Windows-App; owner and repo compare without case.
  assert.deepEqual(
    u.assetParts('https://github.com/krishnabhunia/Kavach-Android-Windows-App/releases/download/claude-v1.10.0/a.exe'),
    { tag: 'claude-v1.10.0', name: 'a.exe' }
  );
  for (const bad of [
    'https://github.com/krishnabhunia/kavach-releases/releases/download/claude-v1.10.0/a.exe',
    'https://github.com/someone-else/kavach-android-windows-app/releases/download/claude-v1.10.0/a.exe',
    'http://github.com/krishnabhunia/kavach-android-windows-app/releases/download/claude-v1.10.0/a.exe',
    u.ASSET_PREFIX + '../../../../evil/repo/releases/download/t/a.exe',
    u.ASSET_PREFIX + 'claude-v1.10.0/../a.exe',
    u.ASSET_PREFIX + 'claude-v1.10.0/a.exe?x=1',
    u.ASSET_PREFIX + 'claude-v1.10.0/a.exe#x',
    u.ASSET_PREFIX + 'claude-v1.10.0/sub/a.exe',
    u.ASSET_PREFIX + 'claude-v1.10.0/',
    u.ASSET_PREFIX + 'a.exe',
    u.ASSET_PREFIX,
    '',
    null
  ]) assert.equal(u.assetParts(bad), null, String(bad));
});

test('pickWindowsAsset takes the file only from that version\'s own release', () => {
  const other = { url: u.ASSET_PREFIX + 'v1.6.0/KavachDesktop_Setup_1.10.0.exe', sha256: sha };
  assert.equal(u.pickWindowsAsset(feed({ installer: other }), false), null);
  const older = { url: u.ASSET_PREFIX + 'claude-v1.9.0/KavachDesktop_Setup_1.9.0.exe', sha256: sha };
  assert.equal(u.pickWindowsAsset(feed({ installer: older }), false), null);
});

test('parseReleases lists only published claude-v releases that carry latest.json', () => {
  const withFeed = [{ name: 'Kavach_Claude_1.0.zip' }, { name: 'latest.json' }];
  const list = u.parseReleases([
    { tag_name: 'claude-v1.19.1', published_at: '2026-12-15T10:00:00Z', assets: withFeed },
    { tag_name: 'claude-v1.20.0', published_at: '2026-12-16T10:00:00Z', assets: withFeed },
    { tag_name: 'claude-v1.19.0', assets: [{ name: 'Kavach_Claude_1.19.0.zip' }] }, // zip only: not installable
    { tag_name: 'claude-v1.18.0' },                                                  // no assets listed
    { tag_name: 'claude-v1.21.0', draft: true, assets: withFeed },
    { tag_name: 'claude-feed', prerelease: true, assets: [{ name: 'latest.json' }] }, // the feed itself
    { tag_name: 'v2.0.0', assets: withFeed },                                         // the parallel apps
    { tag_name: 'claude-v1.19.2', assets: withFeed }
  ]);
  assert.deepEqual(list.map((r) => r.version), ['1.20.0', '1.19.2', '1.19.1']);
  assert.equal(list[0].publishedAt, '2026-12-16T10:00:00Z');
  assert.equal(list[1].publishedAt, null);
  assert.deepEqual(u.parseReleases({}), []);
  assert.deepEqual(u.parseReleases('junk'), []);
});

// Class-wide gate: the apps once read a second repo (kavach-releases) that was
// never created, so no app could ever see an update. No source file of any app,
// script or the release workflow may name it again.
test('no app, script or workflow reads the retired kavach-releases repo', () => {
  const fs = require('node:fs');
  const path = require('node:path');
  const claude = path.join(__dirname, '..', '..', '..');
  const roots = [
    path.join(claude, 'windows', 'receiver', 'src'),
    path.join(claude, 'android'),
    path.join(claude, 'scripts'),
    path.join(claude, '.github', 'workflows', 'claude-release.yml') // `claude` is the repo root since the app left Claude/
  ];
  const skipDir = new Set(['node_modules', 'build', '.gradle', 'dist', 'test', 'androidTest']);
  const hits = [];
  const walk = (p) => {
    const st = fs.statSync(p);
    if (st.isDirectory()) {
      for (const name of fs.readdirSync(p)) if (!skipDir.has(name)) walk(path.join(p, name));
    } else if (/\.(js|kt|kts|py|sh|yml|xml|json)$/.test(p) && st.size < 2 * 1024 * 1024) {
      if (/kavach-releases|KAVACH_RELEASES_TOKEN/i.test(fs.readFileSync(p, 'utf8'))) hits.push(path.relative(claude, p));
    }
  };
  roots.forEach(walk);
  assert.deepEqual(hits, []);
});
