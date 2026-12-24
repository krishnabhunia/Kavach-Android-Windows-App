#!/usr/bin/env node
'use strict';
/**
 * Release gate: latest.json must be readable by the apps' own update code, or
 * the release is not published. Kavach Desktop's parser is used as it ships;
 * the Android rule (UpdateManifest.kt) is the same check on the two APK entries.
 *
 * Usage: check_update_feed.js <latest.json> [<expected version>]
 */
const fs = require('fs');
const path = require('path');
const u = require(path.join(__dirname, '..', 'windows', 'receiver', 'src', 'shared', 'update.js'));

function problems(feed, expected) {
  const out = [];
  if (!feed || typeof feed !== 'object' || Array.isArray(feed)) return ['the feed is not a JSON object'];
  if (u.parseVersion(feed.version) === null) return ['version ' + JSON.stringify(feed.version) + ' is not x.y or x.y.z'];
  if (expected && feed.version !== expected) out.push('version is ' + feed.version + ', expected ' + expected);
  for (const [label, portable] of [['windows.installer', false], ['windows.portable', true]]) {
    if (!u.pickWindowsAsset(feed, portable)) out.push(label + ' is not accepted by Kavach Desktop');
  }
  if (!u.pickMacAsset(feed)) out.push('mac.dmg is not accepted by Kavach Desktop for macOS');
  for (const app of ['KavachKid', 'KavachFamily']) {
    const e = feed.android && feed.android[app];
    const asset = e && typeof e.url === 'string' ? u.assetParts(e.url) : null;
    const ok = asset && asset.tag === 'claude-v' + feed.version && /\.apk$/.test(asset.name) &&
      typeof e.sha256 === 'string' && /^[0-9a-fA-F]{64}$/.test(e.sha256);
    if (!ok) out.push('android.' + app + ' is not accepted by the Android apps');
  }
  return out;
}

function main(argv) {
  if (argv.length < 3 || argv.length > 4) {
    console.error('Usage: check_update_feed.js <latest.json> [<expected version>]');
    return 2;
  }
  let feed;
  try {
    feed = JSON.parse(fs.readFileSync(argv[2], 'utf8'));
  } catch (e) {
    console.error('Update feed ' + argv[2] + ' cannot be read: ' + (e && e.message ? e.message : e));
    return 1;
  }
  const bad = problems(feed, argv[3]);
  if (bad.length) {
    for (const b of bad) console.error('Update feed: ' + b);
    return 1;
  }
  console.log('Update feed ' + feed.version + ': every entry is accepted by the apps.');
  return 0;
}

if (require.main === module) process.exit(main(process.argv));
module.exports = { problems };
