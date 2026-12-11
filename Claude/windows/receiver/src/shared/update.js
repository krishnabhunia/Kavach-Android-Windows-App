'use strict';

/**
 * Update feed helpers (pure, unit-tested). The feed is latest.json in the
 * public kavach-releases repo, published by the release workflow:
 * { "version": "1.10.0",
 *   "android": { "KavachKid": { url, sha256 }, "KavachFamily": { url, sha256 } },
 *   "windows": { "installer": { url, sha256 }, "portable": { url, sha256 } } }
 */
const FEED_URL = 'https://github.com/krishnabhunia/kavach-releases/releases/latest/download/latest.json';
const ASSET_PREFIX = 'https://github.com/krishnabhunia/kavach-releases/releases/download/';

/** "1.10.0" -> [1, 10, 0]; "1.7" -> [1, 7, 0]; "-beta.N" ignored; invalid -> null. */
function parseVersion(v) {
  if (typeof v !== 'string') return null;
  const core = v.trim().split('-')[0];
  const parts = core.split('.');
  if (parts.length < 2 || parts.length > 3) return null;
  if (!parts.every((p) => /^\d+$/.test(p))) return null;
  const nums = parts.map(Number);
  while (nums.length < 3) nums.push(0);
  return nums;
}

/** Like a compare function; invalid versions sort lowest. */
function compareVersions(a, b) {
  const pa = parseVersion(a);
  const pb = parseVersion(b);
  if (!pa || !pb) return (pa ? 1 : 0) - (pb ? 1 : 0);
  for (let i = 0; i < 3; i++) if (pa[i] !== pb[i]) return pa[i] - pb[i];
  return 0;
}

function isNewer(remote, current) {
  return parseVersion(remote) !== null && compareVersions(remote, current) > 0;
}

/**
 * The Windows download to use from a parsed feed: the installer for an
 * installed app, the portable exe for the portable one. null when missing,
 * malformed, or not hosted in kavach-releases.
 */
function pickWindowsAsset(feed, portable) {
  if (!feed || typeof feed !== 'object' || parseVersion(feed.version) === null) return null;
  const w = feed.windows && feed.windows[portable ? 'portable' : 'installer'];
  if (!w || typeof w.url !== 'string' || typeof w.sha256 !== 'string') return null;
  if (!w.url.startsWith(ASSET_PREFIX) || !/^[0-9a-fA-F]{64}$/.test(w.sha256)) return null;
  const name = decodeURIComponent(w.url.slice(w.url.lastIndexOf('/') + 1));
  if (!/^[A-Za-z0-9._-]+\.exe$/.test(name)) return null;
  return { version: feed.version, url: w.url, sha256: w.sha256.toLowerCase(), name };
}

module.exports = { FEED_URL, ASSET_PREFIX, parseVersion, compareVersions, isNewer, pickWindowsAsset };
