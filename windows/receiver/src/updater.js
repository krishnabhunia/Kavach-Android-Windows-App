'use strict';

// Kavach Desktop — updates from the Kavach repo's own GitHub Releases (main process).
// The installed app downloads the new installer and runs it; the portable app
// downloads the new portable exe next to the current one and restarts into it.
// The Mac app downloads the new disk image and swaps the app in its folder (mac.js).
// Every download must match the SHA-256 listed in the feed.
//
// "Update automatically" (Settings → Updates, ticked by default): one check a
// day; a newer full release is downloaded in the background and installed with
// no wizard once nobody is using the window (autoTick). Unticked: nothing is
// checked or installed unless the user asks. A beta is never installed by itself.

const { app, net, shell } = require('electron');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { spawn } = require('child_process');
const { Readable, Transform } = require('stream');
const { pipeline } = require('stream/promises');
const {
  FEED_URL, RELEASES_API, RELEASES_PAGE, isNewer, compareVersions, pickWindowsAsset, pickMacAsset, parseReleases, tagFeedUrl,
  dueForCheck, canInstallNow, needsAdmin, autoStep, mayInstallNow, needsRecheck, partFileName, isOldPart, silentInstallCommand, isRelease
} = require('./shared/update.js');
const mac = require('./mac.js');

const isMac = mac.isMac;

const STATE_FILE = 'update-state.json';

const MAX_FEED_BYTES = 64 * 1024;
// The releases list names every file of up to 100 releases, so it is far larger than one feed.
const MAX_LIST_BYTES = 4 * 1024 * 1024;

let found = null;      // asset of a newer version, from the last check
let busy = false;
let autoBusy = false;  // one automatic step at a time

function log(...args) {
  console.error('[KavachDesktop] update:', ...args);
}

// ---------- what the updater remembers between runs ----------
// { lastCheck, latest, seenVersion, lastUpdate: { from, to, at }, staged: { version, file, sha256, url, name },
//   manual: <version that cannot be installed silently on this PC>, note }

function statePath() {
  return path.join(app.getPath('userData'), STATE_FILE);
}

function readState() {
  try {
    const v = JSON.parse(fs.readFileSync(statePath(), 'utf8'));
    return v && typeof v === 'object' && !Array.isArray(v) ? v : {};
  } catch (e) {
    if (e && e.code !== 'ENOENT') log('state unreadable, starting fresh', e.message);
    return {};
  }
}

function writeState(patch) {
  const next = { ...readState(), ...patch };
  try {
    const file = statePath();
    fs.mkdirSync(path.dirname(file), { recursive: true });
    const tmp = file + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(next, null, 2), 'utf8');
    fs.renameSync(tmp, file);
  } catch (e) {
    log('state not saved', e.message);
  }
  return next;
}

/** Call at start: a version different from the one seen last time is remembered as the last update. */
function noteInstalled() {
  const current = app.getVersion();
  const st = readState();
  if (st.seenVersion === current) return;
  const patch = { seenVersion: current, staged: null, manual: null, note: null };
  if (typeof st.seenVersion === 'string') patch.lastUpdate = { from: st.seenVersion, to: current, at: Date.now() };
  removeStaged(st.staged);
  writeState(patch);
}

function removeStaged(staged) {
  if (!staged || typeof staged.file !== 'string' || isPortable()) return;   // a portable exe is the app itself
  try { fs.rmSync(staged.file, { force: true }); } catch (e) { log('old download not removed', e.message); }
}

/** A silent install is not possible: Windows would ask for an administrator, or the Mac app cannot replace itself where it is. */
function isAdminInstall() {
  if (isMac) return app.isPackaged && !mac.canSwap();
  return app.isPackaged && !isPortable() && needsAdmin(process.execPath, process.env);
}

function isPortable() {
  return !!process.env.PORTABLE_EXECUTABLE_DIR;
}

function userAgent() {
  return 'KavachDesktop/' + app.getVersion() + (isMac ? ' (macOS)' : ' (Windows)');
}

/** The download for this computer from a parsed feed: the Mac disk image, the Windows installer or the portable exe. */
function pickAsset(feed) {
  return isMac ? pickMacAsset(feed) : pickWindowsAsset(feed, isPortable());
}

/** A staged download written as a feed, so it is checked again exactly as a feed entry would be. */
function stagedFeed(staged) {
  const entry = { url: staged.url, sha256: staged.sha256 };
  if (isMac) return { version: staged.version, mac: { dmg: entry } };
  return { version: staged.version, windows: { [isPortable() ? 'portable' : 'installer']: entry } };
}

/** How this copy was installed, for Settings › Updates. */
function kindName() {
  if (!app.isPackaged) return 'Development build';
  if (isMac) return 'Mac app';
  return isPortable() ? 'Portable' : 'Installer';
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
    const asset = pickAsset(JSON.parse(text));
    found = asset && isNewer(asset.version, current) ? asset : null;
    writeState({ lastCheck: Date.now(), latest: asset ? asset.version : (readState().latest || null) });
    return { current, available: !!found, version: found ? found.version : null };
  } catch (e) {
    return { current, available: false, error: 'Update check failed: ' + (e && e.message ? e.message : String(e)) };
  }
}

/**
 * The part file for one download of [name] into [dir]: a name of its own, so a background
 * download and a by-hand update of the same file cannot collide. Old left-overs are cleared away.
 */
function newPartFile(dir, name) {
  try {
    const now = Date.now();
    for (const f of fs.readdirSync(dir)) {
      const full = path.join(dir, f);
      if (isOldPart(f, name, fs.statSync(full).mtimeMs, now)) fs.rmSync(full, { force: true });
    }
  } catch (e) {
    log('old part files could not be cleared', e && e.message ? e.message : e);
  }
  return path.join(dir, partFileName(name, crypto.randomBytes(6).toString('hex')));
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
  const kind = kindName();
  try {
    const versions = parseReleases(await fetchJson(RELEASES_API, MAX_LIST_BYTES), isMac ? '.dmg' : null);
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
    asset = pickAsset(await fetchJson(tagFeedUrl(String(tag)), MAX_FEED_BYTES));
  } catch (e) {
    return { ok: false, error: 'Could not read that version: ' + (e && e.message ? e.message : String(e)) };
  }
  if (!asset) return { ok: false, error: 'That version has no ' + (isMac ? 'Mac' : 'Windows') + ' download.' };
  if (compareVersions(asset.version, app.getVersion()) === 0) return { ok: false, error: 'That version is already installed.' };
  return install(asset, status);
}

/** Downloads and starts the update; [status] gets progress text. Resolves { ok, error }. */
async function apply(status) {
  if (busy) return { ok: false, error: 'An update is already running.' };
  if (!found || !found.url) return { ok: false, error: 'No update found. Check again.' };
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
    const part = newPartFile(dir, asset.name);
    status('Downloading Kavach Desktop ' + asset.version + '…');
    await download(asset, part, (pct) => status('Downloading Kavach Desktop ' + asset.version + '… ' + pct + '%'));
    fs.renameSync(part, dest);
    if (isMac) {
      if (!mac.canSwap()) {
        // Run from the disk image, or from a folder this user cannot write to: the app cannot
        // replace itself, so the new disk image is opened for the user to drag it over.
        const failed = await shell.openPath(dest);
        if (failed) throw new Error(failed);
        status('Drag Kavach Desktop onto Applications in the window that opened, then open it again.');
        busy = false;
        return { ok: true };
      }
      status('Installing Kavach Desktop ' + asset.version + '…');
      // A script waits for this app to close, swaps the app and opens the new one (mac.js).
      await mac.swap(dest, false);
      setTimeout(() => app.exit(0), 300);
    } else if (isPortable()) {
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

// ---------- "Update automatically" ----------

function sha256File(file) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    fs.createReadStream(file).on('error', reject).on('data', (c) => hash.update(c)).on('end', () => resolve(hash.digest('hex')));
  });
}

/** Where a background download waits: beside the portable exe, or in the app's own data folder. */
function stageDir() {
  return isPortable() ? process.env.PORTABLE_EXECUTABLE_DIR : path.join(app.getPath('userData'), 'updates');
}

async function stage(asset) {
  const dir = stageDir();
  fs.mkdirSync(dir, { recursive: true });
  const dest = path.join(dir, asset.name);
  const part = newPartFile(dir, asset.name);
  await download(asset, part, () => {});
  fs.renameSync(part, dest);
  writeState({ staged: { version: asset.version, file: dest, sha256: asset.sha256, url: asset.url, name: asset.name }, note: null });
}

/**
 * Installs the staged download with no wizard and brings the app back. Resolves false when it did not start.
 * [live] gives { auto, window } as they are now; it is asked after the file check, just before the app closes.
 */
async function installStaged(staged, live) {
  if (!staged || !fs.existsSync(staged.file) || (await sha256File(staged.file)) !== staged.sha256) {
    log('the downloaded update is missing or changed; it is downloaded again');
    found = null;
    writeState({ staged: null, lastCheck: 0 });   // the next tick checks again and downloads afresh
    return false;
  }
  const now = live();
  if (!mayInstallNow(now)) {
    log('the box was unticked or the window is in use again; the update waits');
    return false;
  }
  const hidden = !!(now.window && now.window.hidden);
  if (isMac) {
    if (!mac.canSwap()) {
      writeState({ manual: staged.version, note: 'Kavach Desktop cannot replace itself where it is now. Use "Update to v' + staged.version + '" at the top.' });
      return false;
    }
    // The script waits for this app to close, swaps the app in its folder and opens it again.
    await mac.swap(staged.file, hidden);
    setTimeout(() => app.exit(0), 300);
    return true;
  }
  if (isPortable()) {
    app.relaunch({ execPath: staged.file, args: hidden ? ['--hidden'] : [] });
    app.exit(0);
    return true;
  }
  const command = silentInstallCommand(staged.file, process.execPath, hidden);
  if (!command) {
    // Remembered, so this version is not tried again every few minutes: the page shows the button instead.
    writeState({ manual: staged.version, note: 'A folder name on this PC does not allow a silent install. Use "Update to v' + staged.version + '" at the top.' });
    return false;
  }
  await new Promise((resolve, reject) => {
    // cmd waits for this app to close, runs the Setup silently, then starts the app again.
    const child = spawn(process.env.ComSpec || 'cmd.exe', ['/d', '/s', '/c', '"' + command + '"'],
      { detached: true, stdio: 'ignore', windowsHide: true, windowsVerbatimArguments: true });
    child.once('error', reject);
    child.once('spawn', () => { child.unref(); resolve(); });
  });
  setTimeout(() => app.exit(0), 300);
  return true;
}

/**
 * One step of "Update automatically"; main calls it every few minutes.
 * [env]: { auto, window: { hidden, minimized, idleSeconds, unfocusedSeconds }, live }.
 * [env.live] returns { auto, window } as they are at that moment; a step that takes time asks it again.
 * Resolves true when something the page shows has changed.
 */
async function autoTick(env) {
  if (autoBusy || busy || !app.isPackaged || !env || !env.auto) return false;
  const live = () => (typeof env.live === 'function' ? env.live() : env) || {};
  autoBusy = true;
  try {
    let st = readState();
    let changed = false;
    // The staged download brings a found version back after a restart only when its address was saved with it.
    const stagedBack = st.staged && typeof st.staged.url === 'string' ? st.staged.version : null;
    const recheck = needsRecheck({ found: found ? found.version : null, latest: st.latest, current: app.getVersion(), staged: stagedBack });
    if (dueForCheck(Date.now(), st.lastCheck) || recheck) {
      const r = await check();
      if (r.error) { log(r.error); return false; }   // lastCheck is not written on a failure, so the next tick tries again
      st = readState();
      changed = true;
      if (live().auto !== true) return true;   // unticked while the feed was read
    } else if (!found && st.staged && isRelease(st.staged.version) && isNewer(st.staged.version, app.getVersion())) {
      // After a restart the download is still waiting to be installed. The asset is checked again as a
      // feed entry would be, so "Update to vx.y.z" can also fetch it by hand.
      found = pickAsset(stagedFeed(st.staged)) || { version: st.staged.version };
    }
    const version = found ? found.version : null;
    const step = autoStep({
      auto: true, found: version, current: app.getVersion(), admin: isAdminInstall() || (!!version && st.manual === version),
      staged: st.staged ? st.staged.version : null, canInstall: canInstallNow(live().window)
    });
    if (step === 'download' && found && found.url) {
      await stage(found);
      return true;
    }
    if (step === 'install') {
      const started = await installStaged(st.staged, live);
      return started || changed;
    }
    return changed;
  } catch (e) {
    log('automatic update failed; it is tried again later', e && e.message ? e.message : e);
    writeState({ note: 'Automatic update failed: ' + (e && e.message ? e.message : String(e)) });
    return true;
  } finally {
    autoBusy = false;
  }
}

/** Everything Settings → Updates and the top bar show. */
function state(auto) {
  const st = readState();
  const current = app.getVersion();
  const stagedOk = st.staged && isNewer(st.staged.version, current) ? st.staged.version : null;
  return {
    auto: !!auto,
    current,
    kind: kindName(),
    mac: isMac,
    lastCheck: typeof st.lastCheck === 'number' ? st.lastCheck : 0,
    latest: typeof st.latest === 'string' ? st.latest : null,
    lastUpdate: st.lastUpdate && typeof st.lastUpdate === 'object' ? st.lastUpdate : null,
    available: found ? found.version : null,
    staged: stagedOk,
    needsAdmin: isAdminInstall(),
    // A silent install of this version was refused on this PC: the page offers "Update to vx.y.z" instead.
    needsManual: !!found && typeof st.manual === 'string' && st.manual === found.version,
    note: typeof st.note === 'string' ? st.note : null
  };
}

module.exports = { check, apply, listVersions, applyVersion, isPortable, noteInstalled, autoTick, state };
