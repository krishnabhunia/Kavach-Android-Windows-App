'use strict';

// Kavach Desktop — updates from the public kavach-releases repo (main process).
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
const { FEED_URL, isNewer, pickWindowsAsset } = require('./shared/update.js');

const RELEASES_PAGE = 'https://github.com/krishnabhunia/kavach-releases/releases/latest';
const MAX_FEED_BYTES = 64 * 1024;

let found = null;      // asset of a newer version, from the last check
let busy = false;

function isPortable() {
  return !!process.env.PORTABLE_EXECUTABLE_DIR;
}

function userAgent() {
  return 'KavachDesktop/' + app.getVersion() + ' (Windows)';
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

/** Downloads and starts the update; [status] gets progress text. Resolves { ok, error }. */
async function apply(status) {
  if (busy) return { ok: false, error: 'An update is already running.' };
  if (!found) return { ok: false, error: 'No update found. Check again.' };
  if (!app.isPackaged) {
    shell.openExternal(RELEASES_PAGE);
    return { ok: true };
  }
  busy = true;
  const asset = found;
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

module.exports = { check, apply };
