'use strict';

/**
 * Update feed helpers (pure, unit-tested). The Kavach repo is public, so the
 * apps read updates from its own GitHub Releases. Every release claude-v<x.y.z>
 * carries the app files and its own latest.json; the release workflow also
 * copies the newest latest.json to the fixed release "claude-feed", which is
 * what "Check for updates" reads (a fixed address, so the parallel v* releases
 * in the same repo can never displace it):
 * { "version": "1.10.0",
 *   "android": { "KavachKid": { url, sha256 }, "KavachFamily": { url, sha256 } },
 *   "windows": { "installer": { url, sha256 }, "portable": { url, sha256 } } }
 */
const REPO = 'krishnabhunia/kavach-android-windows-app';
const FEED_TAG = 'claude-feed';
const ASSET_PREFIX = 'https://github.com/' + REPO + '/releases/download/';
const FEED_URL = ASSET_PREFIX + FEED_TAG + '/latest.json';
const RELEASES_PAGE = 'https://github.com/' + REPO + '/releases';
// Every published version (Settings → Updates → Other versions); unauthenticated, 60 calls/hour.
const RELEASES_API = 'https://api.github.com/repos/' + REPO + '/releases?per_page=100';

const SEGMENT = /^[A-Za-z0-9._-]+$/;

/**
 * { tag, name } when [url] is a release asset of the Kavach repo
 * (https://github.com/<repo>/releases/download/<tag>/<name>), else null.
 * Owner and repo compare without case (GitHub does the same). Exactly two
 * plain path segments are allowed after the prefix, so "..", an encoded
 * slash, a query or a fragment can never point the download elsewhere.
 */
function assetParts(url) {
  if (typeof url !== 'string' || url.length <= ASSET_PREFIX.length) return null;
  if (url.slice(0, ASSET_PREFIX.length).toLowerCase() !== ASSET_PREFIX) return null;
  const parts = url.slice(ASSET_PREFIX.length).split('/');
  if (parts.length !== 2) return null;
  for (const p of parts) if (!SEGMENT.test(p) || p === '.' || p === '..') return null;
  return { tag: parts[0], name: parts[1] };
}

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
 * malformed, or not a release asset of the Kavach repo.
 */
function pickWindowsAsset(feed, portable) {
  if (!feed || typeof feed !== 'object' || parseVersion(feed.version) === null) return null;
  const w = feed.windows && feed.windows[portable ? 'portable' : 'installer'];
  if (!w || typeof w.url !== 'string' || typeof w.sha256 !== 'string') return null;
  const asset = assetParts(w.url);
  if (!asset || !/^[0-9a-fA-F]{64}$/.test(w.sha256)) return null;
  // The file must sit in this version's own release, never in another tag of the repo.
  if (asset.tag !== 'claude-v' + feed.version) return null;
  if (!/\.exe$/.test(asset.name)) return null;
  return { version: feed.version, url: w.url, sha256: w.sha256.toLowerCase(), name: asset.name };
}

/**
 * The GitHub releases list -> [{ version, tag, publishedAt }], newest version
 * first. Only published (not draft) claude-v<x.y[.z]> releases that carry
 * their own latest.json count: releases up to 1.19.0 hold only the zip and
 * cannot be installed from inside the app, so they are not offered.
 */
function parseReleases(list) {
  if (!Array.isArray(list)) return [];
  const out = [];
  for (const r of list) {
    if (!r || r.draft || typeof r.tag_name !== 'string') continue;
    const m = /^claude-v(\d+\.\d+(?:\.\d+)?)$/.exec(r.tag_name);
    if (!m) continue;
    if (!Array.isArray(r.assets) || !r.assets.some((a) => a && a.name === 'latest.json')) continue;
    out.push({ version: m[1], tag: r.tag_name, publishedAt: typeof r.published_at === 'string' ? r.published_at : null });
  }
  return out.sort((a, b) => compareVersions(b.version, a.version));
}

/** latest.json of one release (each release carries its own feed). */
function tagFeedUrl(tag) {
  return ASSET_PREFIX + encodeURIComponent(tag) + '/latest.json';
}

module.exports = {
  REPO, FEED_TAG, FEED_URL, ASSET_PREFIX, RELEASES_API, RELEASES_PAGE,
  parseVersion, compareVersions, isNewer, assetParts, pickWindowsAsset, parseReleases, tagFeedUrl
};
