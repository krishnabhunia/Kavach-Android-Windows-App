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
 *   "windows": { "installer": { url, sha256 }, "portable": { url, sha256 } },
 *   "mac": { "dmg": { url, sha256 } } }      (since 1.25.0; Apple silicon)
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
 * The Mac download from a parsed feed: the disk image the app installs itself
 * from. null when missing (every release before 1.25.0), malformed, or not a
 * release asset of the Kavach repo.
 */
function pickMacAsset(feed) {
  if (!feed || typeof feed !== 'object' || parseVersion(feed.version) === null) return null;
  const d = feed.mac && feed.mac.dmg;
  if (!d || typeof d.url !== 'string' || typeof d.sha256 !== 'string') return null;
  const asset = assetParts(d.url);
  if (!asset || !/^[0-9a-fA-F]{64}$/.test(d.sha256)) return null;
  if (asset.tag !== 'claude-v' + feed.version) return null;
  if (!/\.dmg$/.test(asset.name)) return null;
  return { version: feed.version, url: d.url, sha256: d.sha256.toLowerCase(), name: asset.name };
}

/**
 * The GitHub releases list -> [{ version, tag, publishedAt }], newest version
 * first. Only published (not draft) claude-v<x.y[.z]> releases that carry
 * their own latest.json count: releases up to 1.19.0 hold only the zip and
 * cannot be installed from inside the app, so they are not offered.
 * [needs], when given, is a file ending the release must also carry: the Mac
 * app passes '.dmg', so versions from before the Mac app are not offered there.
 */
function parseReleases(list, needs) {
  if (!Array.isArray(list)) return [];
  const out = [];
  for (const r of list) {
    if (!r || r.draft || typeof r.tag_name !== 'string') continue;
    const m = /^claude-v(\d+\.\d+(?:\.\d+)?)$/.exec(r.tag_name);
    if (!m) continue;
    if (!Array.isArray(r.assets) || !r.assets.some((a) => a && a.name === 'latest.json')) continue;
    if (needs && !r.assets.some((a) => a && typeof a.name === 'string' && a.name.endsWith(needs))) continue;
    out.push({ version: m[1], tag: r.tag_name, publishedAt: typeof r.published_at === 'string' ? r.published_at : null });
  }
  return out.sort((a, b) => compareVersions(b.version, a.version));
}

/** latest.json of one release (each release carries its own feed). */
function tagFeedUrl(tag) {
  return ASSET_PREFIX + encodeURIComponent(tag) + '/latest.json';
}

// ---------- "Update automatically" (Settings → Updates) ----------

const DAY_MS = 24 * 60 * 60 * 1000;
/** The window counts as idle after this long without use. */
const IDLE_SECONDS = 5 * 60;

/** true for x.y or x.y.z only: a version with any suffix (1.24.0-beta.7) is never installed by itself. */
function isRelease(v) {
  return typeof v === 'string' && /^\d+\.\d+(\.\d+)?$/.test(v.trim());
}

/** One check a day: due when there was none, the last is a day old, or the clock went backwards. */
function dueForCheck(now, lastCheck) {
  if (typeof lastCheck !== 'number' || !(lastCheck > 0) || lastCheck > now) return true;
  return now - lastCheck >= DAY_MS;
}

/**
 * Installing closes the app for a moment, so it waits until nobody is using
 * it: the window is hidden (tray) or minimised, or the PC or the window has
 * not been used for five minutes.
 */
function canInstallNow(w) {
  if (!w) return false;
  return !!w.hidden || !!w.minimized || Number(w.idleSeconds) >= IDLE_SECONDS || Number(w.unfocusedSeconds) >= IDLE_SECONDS;
}

/**
 * An app installed for all users sits under Program Files; its installer
 * needs an administrator, which cannot be given without a prompt. Such an
 * install keeps the "Update to vx.y.z" button instead.
 */
function needsAdmin(execPath, env) {
  const p = String(execPath || '').toLowerCase();
  const e = env || {};
  const roots = [e.ProgramFiles, e['ProgramFiles(x86)'], e.ProgramW6432]
    .filter((r) => typeof r === 'string' && r.trim())
    .map((r) => r.trim().toLowerCase().replace(/[\\/]+$/, '') + '\\');
  return roots.some((r) => p.startsWith(r));
}

/**
 * What "Update automatically" does next:
 * 'nothing' | 'button' (needs an administrator: show the button) |
 * 'download' | 'wait' (downloaded, the window is in use) | 'install'.
 */
function autoStep(s) {
  if (!s || !s.auto) return 'nothing';
  if (!isRelease(s.found) || !isNewer(s.found, s.current)) return 'nothing';
  if (s.admin) return 'button';
  if (s.staged !== s.found) return 'download';
  return s.canInstall ? 'install' : 'wait';
}

/** A part file older than this belongs to no running download. */
const OLD_PART_MS = 6 * 60 * 60 * 1000;

/**
 * Every download writes to a part file of its own ([token] is unique per
 * attempt), so a background download and a click on "Update to vx.y.z" for the
 * same file never write to, rename or delete each other's part.
 */
function partFileName(name, token) {
  return String(name) + '.' + String(token) + '.part';
}

/** True for a left-over part of [name] (from a download that was cut off) that may be cleared away. */
function isOldPart(fileName, name, modifiedMs, now) {
  const f = String(fileName || '');
  const n = String(name || '');
  if (!n || !f.startsWith(n + '.') || !f.endsWith('.part')) return false;
  return Number(now) - Number(modifiedMs) > OLD_PART_MS;
}

/**
 * Asked again at the last moment before the app closes itself to install:
 * reading the feed and checking the file take time, and meanwhile the box may
 * have been unticked or the window opened again. [now] is { auto, window }.
 */
function mayInstallNow(now) {
  return !!now && now.auto === true && canInstallNow(now.window);
}

/**
 * After a restart the found update is no longer in memory. When a newer full
 * release is known from the last check and no download is waiting to bring it
 * back, the feed is read again at once instead of a day later - otherwise an
 * install that needs the "Update to vx.y.z" button would lose its button.
 */
function needsRecheck(s) {
  if (!s || s.found) return false;
  if (!isRelease(s.latest) || !isNewer(s.latest, s.current)) return false;
  return !(typeof s.staged === 'string' && s.staged === s.latest);
}

/** The newest full release this app knows of: its own version or the one the last check saw. */
function newestKnown(ownRelease, latest) {
  const own = parseVersion(ownRelease) ? ownRelease.trim() : null;
  const seen = parseVersion(latest) ? latest.trim() : null;
  if (!own) return seen;
  if (!seen) return own;
  return compareVersions(seen, own) > 0 ? seen : own;
}

/**
 * The line for "cmd.exe /d /s /c": wait two seconds for this app to close,
 * run the Setup without its wizard, then start the app again. null when a
 * path cannot be quoted safely (a double quote, a percent sign or a line
 * break), in which case the caller falls back to the button.
 */
function silentInstallCommand(setupPath, exePath, hidden) {
  const bad = /["%\r\n]/;
  if (typeof setupPath !== 'string' || typeof exePath !== 'string' || !setupPath || !exePath) return null;
  if (bad.test(setupPath) || bad.test(exePath)) return null;
  return 'ping -n 3 127.0.0.1 >nul & "' + setupPath + '" --updated /S & start "" "' + exePath + '"' + (hidden ? ' --hidden' : '');
}

/** "Release", or "Beta" for a build label such as 1.24.0-beta.412. */
function channelOf(label) {
  return typeof label === 'string' && /-beta/i.test(label) ? 'Beta' : 'Release';
}

/** The build label from build-info.json, when it is plain and belongs to [version]; else [version]. */
function buildLabel(info, version) {
  const l = info && typeof info.label === 'string' ? info.label.trim() : '';
  return /^[0-9A-Za-z.\-]{1,40}$/.test(l) && typeof version === 'string' && l.startsWith(version) ? l : version;
}

module.exports = {
  REPO, FEED_TAG, FEED_URL, ASSET_PREFIX, RELEASES_API, RELEASES_PAGE,
  parseVersion, compareVersions, isNewer, assetParts, pickWindowsAsset, pickMacAsset, parseReleases, tagFeedUrl,
  DAY_MS, IDLE_SECONDS, isRelease, dueForCheck, canInstallNow, needsAdmin, autoStep, mayInstallNow, needsRecheck, partFileName, isOldPart, newestKnown,
  silentInstallCommand, channelOf, buildLabel
};
