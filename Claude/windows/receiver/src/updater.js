'use strict';

// Kavach Desktop — updates from the Kavach repo's own GitHub Releases (main process).
// The installed app downloads the new installer and runs it; the portable app
// downloads the new portable exe next to the current one and restarts into it.
// Every download must match the SHA-256 listed in the feed.

const { app, net, shell } = require('electron');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { spawn } = require('child_process');
const { Readable, Transform } = require('stream');
const { pipeline } = require('stream/promises');
const {
  FEED_URL, RELEASES_API, RELEASES_PAGE, isNewer, compareVersions, pickWindowsAsset, parseReleases, tagFeedUrl
} = require('./shared/update.js');

const MAX_FEED_BYTES = 64 * 1024;
// The releases list names every file of up to 100 releases, so it is far larger than one feed.
const MAX_LIST_BYTES = 4 * 1024 * 1024;

let found = null;      // asset of a newer version, from the last check
let busy = false;

function isPortable() {
  return !!process.env.PORTABLE_EXECUTABLE_DIR;
}

function userAgent() {
  return 'KavachDesktop/' + app.getVersion() + ' (Windows)';
}

async function fetchJson(url, maxBytes) {
  const res = await net.fetch(url, { headers: { 'User-Agent': userAgent(), Accept: 'application/json' }, cache: 'no-store' });
  if (res.status === 404) throw new Error('not published yet');
  if (!res.ok) throw new Error('the server answered HTTP ' + res.status);
  const text = await res.text();
  if (text.length > maxBytes) throw new Error('the answer is too large');
  return JSON.parse(text);
}

async function check() {
  const current = app.getVersion();
  try {
    const res = await net.fetch(FEED_URL, { headers: { 'User-Agent': userAgent() }, cache: 'no-store' });
    if (res.status === 404) return { current, available: false, error: 'No update feed published yet.' };
    if (!res.ok) return { current, available: false, error: 'Update server answered HTTP ' + res.status + '.' };
    const text = await res.text();
    if (text.length > MAX_FEED_BYTES) return { current, available: false, error: 'Update feed is too large.' };
    const asset = pickWindowsAsset(JSON.parse(text), isPortable());
    found = asset && isNewer(asset.version, current) ? asset : null;
    return { current, available: !!found, version: found ? found.version : null };
  } catch (e) {
    return { current, available: false, error: 'Update check failed: ' + (e && e.message ? e.message : String(e)) };
  }
}

async function download(asset, dest, onProgress) {
  const res = await net.fetch(asset.url, { headers: { 'User-Agent': userAgent() } });
  if (!res.ok || !res.body) throw new Error('download answered HTTP ' + res.status);
  const total = Number(res.headers.get('content-length')) || 0;
  const hash = crypto.createHash('sha256');
  let got = 0;
  let lastPct = -1;
  const meter = new Transform({
    transform(chunk, _enc, done) {
      hash.update(chunk);
      got += chunk.length;
      const pct = total ? Math.floor((got * 100) / total) : -1;
      if (pct !== lastPct && pct % 5 === 0) { lastPct = pct; onProgress(pct); }
      done(null, chunk);
    }
  });
  try {
    // pipeline rejects on a failure in any stream (network, disk full, unwritable folder).
    await pipeline(Readable.fromWeb(res.body), meter, fs.createWriteStream(dest));
  } catch (e) {
    fs.rmSync(dest, { force: true });
    throw e;
  }
  if (hash.digest('hex') !== asset.sha256) {
    fs.rmSync(dest, { force: true });
    throw new Error('the downloaded file failed its checksum - try again');
  }
}

/** Every published version for Settings → Updates → Other versions. */
async function listVersions() {
  const current = app.getVersion();
  const kind = isPortable() ? 'Portable' : (app.isPackaged ? 'Installer' : 'Development build');
  try {
    const versions = parseReleases(await fetchJson(RELEASES_API, MAX_LIST_BYTES));
    return { current, kind, versions };
  } catch (e) {
    if (e && e.message === 'not published yet') return { current, kind, versions: [], error: 'No versions published yet.' };
    return { current, kind, versions: [], error: 'Could not list versions: ' + (e && e.message ? e.message : String(e)) };
  }
}

/** Installs one chosen version (upgrade or downgrade) from its own release feed. */
async function applyVersion(tag, status) {
  if (busy) return { ok: false, error: 'An update is already running.' };
  let asset;
  try {
    asset = pickWindowsAsset(await fetchJson(tagFeedUrl(String(tag)), MAX_FEED_BYTES), isPortable());
  } catch (e) {
    return { ok: false, error: 'Could not read that version: ' + (e && e.message ? e.message : String(e)) };
  }
  if (!asset) return { ok: false, error: 'That version has no Windows download.' };
  if (compareVersions(asset.version, app.getVersion()) === 0) return { ok: false, error: 'That version is already installed.' };
  return install(asset, status);
}

/** Downloads and starts the update; [status] gets progress text. Resolves { ok, error }. */
async function apply(status) {
  if (busy) return { ok: false, error: 'An update is already running.' };
  if (!found) return { ok: false, error: 'No update found. Check again.' };
  return install(found, status);
}

async function install(asset, status) {
  if (!app.isPackaged) {
    shell.openExternal(RELEASES_PAGE);
    return { ok: true };
  }
  busy = true;
  try {
    const dir = isPortable()
      ? process.env.PORTABLE_EXECUTABLE_DIR                 // new portable exe sits next to the old one
      : path.join(app.getPath('temp'), 'kavach-update');
    fs.mkdirSync(dir, { recursive: true });
    const dest = path.join(dir, asset.name);
    const part = dest + '.part';
    status('Downloading Kavach Desktop ' + asset.version + '…');
    await download(asset, part, (pct) => status('Downloading Kavach Desktop ' + asset.version + '… ' + pct + '%'));
    fs.renameSync(part, dest);
    if (isPortable()) {
      status('Restarting into Kavach Desktop ' + asset.version + '…');
      // Start the new exe only after this one has exited (it holds the single-instance lock).
      app.relaunch({ execPath: dest, args: [] });
      app.exit(0);
    } else {
      status('Starting the installer…');
      // Quit only once Windows has really started the installer (it can refuse,
      // e.g. blocked by antivirus); a launch error is reported instead.
      await new Promise((resolve, reject) => {
        const child = spawn(dest, [], { detached: true, stdio: 'ignore' });
        child.once('error', reject);
        child.once('spawn', () => { child.unref(); resolve(); });
      });
      setTimeout(() => app.quit(), 500);
    }
    return { ok: true };
  } catch (e) {
    busy = false;
    return { ok: false, error: 'Update failed: ' + (e && e.message ? e.message : String(e)) };
  }
}

module.exports = { check, apply, listVersions, applyVersion, isPortable };
