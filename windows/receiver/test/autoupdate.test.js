'use strict';

// "Update automatically" (Settings → Updates): one check a day, full releases only,
// install with no wizard while nobody is using the window.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const path = require('path');
const u = require('../src/shared/update.js');

const read = (rel) => fs.readFileSync(path.join(__dirname, '..', rel), 'utf8');

test('only a full release counts: any suffix is refused', () => {
  for (const ok of ['1.24.0', '1.24', ' 1.24.0 ']) assert.equal(u.isRelease(ok), true, ok);
  for (const bad of ['1.24.0-beta.7', '1.24.0-beta007', '1.24.0 beta', 'v1.24.0', '', null, undefined, 1.24]) {
    assert.equal(u.isRelease(bad), false, String(bad));
  }
});

test('a beta is never installed by itself, even if a feed were to name it', () => {
  // isNewer ignores the suffix, so the release guard is what keeps a beta out.
  assert.equal(u.isNewer('1.24.0-beta.7', '1.23.0'), true);
  const base = { auto: true, current: '1.23.0', staged: null, canInstall: true, admin: false };
  assert.equal(u.autoStep({ ...base, found: '1.24.0-beta.7' }), 'nothing');
  assert.equal(u.autoStep({ ...base, found: '1.24.0' }), 'download');
});

test('one check a day, not hourly', () => {
  const now = Date.UTC(2026, 11, 24, 12, 0, 0);
  assert.equal(u.DAY_MS, 24 * 60 * 60 * 1000);
  assert.equal(u.dueForCheck(now, 0), true);
  assert.equal(u.dueForCheck(now, undefined), true);
  assert.equal(u.dueForCheck(now, now - 60 * 60 * 1000), false);          // an hour ago: not yet
  assert.equal(u.dueForCheck(now, now - (u.DAY_MS - 1)), false);
  assert.equal(u.dueForCheck(now, now - u.DAY_MS), true);
  assert.equal(u.dueForCheck(now, now + 5000), true);                     // clock went backwards
});

test('installing waits until nobody is using the window', () => {
  const busy = { hidden: false, minimized: false, idleSeconds: 10, unfocusedSeconds: 0 };
  assert.equal(u.canInstallNow(busy), false);
  assert.equal(u.canInstallNow({ ...busy, hidden: true }), true);         // closed to the tray
  assert.equal(u.canInstallNow({ ...busy, minimized: true }), true);
  assert.equal(u.canInstallNow({ ...busy, idleSeconds: 299 }), false);
  assert.equal(u.canInstallNow({ ...busy, idleSeconds: 300 }), true);     // PC untouched for 5 minutes
  assert.equal(u.canInstallNow({ ...busy, unfocusedSeconds: 300 }), true); // working in another program
  assert.equal(u.canInstallNow(null), false);
});

test('the steps: nothing, download, wait, install, or the button for an all-users install', () => {
  const s = { auto: true, found: '1.24.0', current: '1.23.0', staged: null, canInstall: false, admin: false };
  assert.equal(u.autoStep({ ...s, auto: false }), 'nothing');             // unticked: nothing by itself
  assert.equal(u.autoStep({ ...s, found: null }), 'nothing');
  assert.equal(u.autoStep({ ...s, found: '1.23.0' }), 'nothing');
  assert.equal(u.autoStep({ ...s, found: '1.22.0' }), 'nothing');
  assert.equal(u.autoStep(s), 'download');
  assert.equal(u.autoStep({ ...s, staged: '1.23.5' }), 'download');       // an older download does not count
  assert.equal(u.autoStep({ ...s, staged: '1.24.0' }), 'wait');
  assert.equal(u.autoStep({ ...s, staged: '1.24.0', canInstall: true }), 'install');
  assert.equal(u.autoStep({ ...s, admin: true, staged: '1.24.0', canInstall: true }), 'button');
  assert.equal(u.autoStep(null), 'nothing');
});

test('an install under Program Files needs an administrator', () => {
  const env = { ProgramFiles: 'C:\\Program Files', 'ProgramFiles(x86)': 'C:\\Program Files (x86)' };
  assert.equal(u.needsAdmin('C:\\Program Files\\Kavach Desktop\\Kavach Desktop.exe', env), true);
  assert.equal(u.needsAdmin('c:\\program files (x86)\\Kavach Desktop\\Kavach Desktop.exe', env), true);
  assert.equal(u.needsAdmin('C:\\Users\\k\\AppData\\Local\\Programs\\Kavach Desktop\\Kavach Desktop.exe', env), false);
  assert.equal(u.needsAdmin('C:\\Program Files Extra\\Kavach Desktop.exe', env), false);
  assert.equal(u.needsAdmin('C:\\x\\Kavach Desktop.exe', {}), false);
});

test('the silent install line quotes both paths and refuses paths it cannot quote', () => {
  const cmd = u.silentInstallCommand('C:\\Users\\k d\\AppData\\Roaming\\Kavach\\updates\\KavachDesktop_Setup_1.24.0.exe', 'C:\\Users\\k d\\App\\Kavach Desktop.exe', false);
  assert.equal(cmd, 'ping -n 3 127.0.0.1 >nul & "C:\\Users\\k d\\AppData\\Roaming\\Kavach\\updates\\KavachDesktop_Setup_1.24.0.exe" --updated /S & start "" "C:\\Users\\k d\\App\\Kavach Desktop.exe"');
  assert.match(u.silentInstallCommand('C:\\a.exe', 'C:\\b.exe', true), / --hidden$/);
  for (const bad of ['C:\\a"b.exe', 'C:\\%TEMP%\\a.exe', 'C:\\a\nb.exe', '']) {
    assert.equal(u.silentInstallCommand(bad, 'C:\\b.exe', false), null, JSON.stringify(bad));
    assert.equal(u.silentInstallCommand('C:\\a.exe', bad, false), null, JSON.stringify(bad));
  }
});

test('the newest known release is the newer of this app and the last check', () => {
  assert.equal(u.newestKnown('1.23.0', '1.24.0'), '1.24.0');
  assert.equal(u.newestKnown('1.23.0', '1.22.0'), '1.23.0');
  assert.equal(u.newestKnown('1.23.0', null), '1.23.0');
  assert.equal(u.newestKnown(null, '1.24.0'), '1.24.0');
  assert.equal(u.newestKnown(null, 'junk'), null);
});

test('the build label names the channel and must belong to the version', () => {
  assert.equal(u.channelOf('1.23.0'), 'Release');
  assert.equal(u.channelOf('1.24.0-beta.412'), 'Beta');
  assert.equal(u.channelOf(undefined), 'Release');
  assert.equal(u.buildLabel({ label: '1.24.0-beta.412' }, '1.24.0'), '1.24.0-beta.412');
  assert.equal(u.buildLabel({ label: '9.9.9-beta.1' }, '1.24.0'), '1.24.0');
  assert.equal(u.buildLabel({ label: '<b>1.24.0</b>' }, '1.24.0'), '1.24.0');
  assert.equal(u.buildLabel(null, '1.24.0'), '1.24.0');
});

// ---------- the wiring: these fail if a later change brings back hourly checks or drops the tick box ----------

test('the page no longer checks on a timer; the main process checks once a day', () => {
  const app = read('src/renderer/app.js');
  assert.doesNotMatch(app, /setInterval\(checkForUpdate/);
  assert.doesNotMatch(app, /UPDATE_CHECK_EVERY_MS/);
  const main = read('src/main.js');
  assert.match(main, /const now = \(\) => \(\{ auto: readSettings\(\)\.autoUpdate === true, window: windowUse\(\) \}\);/);
  assert.match(main, /updater\.autoTick\(\{ \.\.\.now\(\), live: now \}\)/);
  const updater = read('src/updater.js');
  assert.match(updater, /if \(autoBusy \|\| busy \|\| !app\.isPackaged \|\| !env \|\| !env\.auto\) return false;/);
  assert.match(updater, /dueForCheck\(Date\.now\(\), st\.lastCheck\)/);
});

test('Settings → Updates has the tick box, and the by-hand list is hidden until it is unticked', () => {
  const html = read('src/renderer/index.html');
  assert.match(html, /<input type="checkbox" id="updAuto" \/>/);
  assert.match(html, /<div id="updManual" hidden>/);
  assert.match(html, /id="updLocked"/);
  const settings = read('src/renderer/settings.js');
  assert.match(settings, /\$\('updManual'\)\.hidden = !!u\.auto;/);
  assert.match(settings, /\$\('updLocked'\)\.hidden = !u\.auto;/);
  assert.match(read('src/main.js'), /autoUpdate: true \};/);   // ticked from the first start
});

test('a silent install that this PC refuses falls back to the button and is not tried again', () => {
  const updater = read('src/updater.js');
  // The refusal is remembered for that version ...
  assert.match(updater, /writeState\(\{ manual: staged\.version, note: /);
  // ... which turns the step into 'button', so the install is not retried every few minutes ...
  assert.match(updater, /admin: isAdminInstall\(\) \|\| \(!!version && st\.manual === version\)/);
  const s = { auto: true, found: '1.24.0', current: '1.23.0', staged: '1.24.0', canInstall: true };
  assert.equal(u.autoStep({ ...s, admin: true }), 'button');
  // ... and the page shows "Update to vx.y.z" while the box stays ticked.
  assert.match(updater, /needsManual: !!found && typeof st\.manual === 'string' && st\.manual === found\.version/);
  assert.match(read('src/renderer/app.js'), /const byHand = !updateInfo\.auto \|\| updateInfo\.needsAdmin \|\| updateInfo\.needsManual;/);
  // A new version clears it (noteInstalled).
  assert.match(updater, /staged: null, manual: null, note: null/);
});

test('after a restart a known newer release is looked up again, so the button comes back', () => {
  const s = { found: null, latest: '1.24.0', current: '1.23.0', staged: null };
  assert.equal(u.needsRecheck(s), true);                                   // all-users install: nothing was staged
  assert.equal(u.needsRecheck({ ...s, staged: '1.24.0' }), false);         // the waiting download brings it back
  assert.equal(u.needsRecheck({ ...s, staged: '1.23.5' }), true);          // an older download does not
  assert.equal(u.needsRecheck({ ...s, found: '1.24.0' }), false);          // still in memory
  assert.equal(u.needsRecheck({ ...s, latest: '1.23.0' }), false);         // nothing newer is known
  assert.equal(u.needsRecheck({ ...s, latest: '1.24.0-beta.7' }), false);  // a beta never counts
  assert.equal(u.needsRecheck({ ...s, latest: null }), false);
  assert.equal(u.needsRecheck(null), false);
  assert.match(read('src/updater.js'), /if \(dueForCheck\(Date\.now\(\), st\.lastCheck\) \|\| recheck\) \{/);
});

test('the box and the window are asked again just before the app closes to install', () => {
  const idle = { hidden: true, minimized: false, idleSeconds: 0, unfocusedSeconds: 0 };
  const inUse = { hidden: false, minimized: false, idleSeconds: 3, unfocusedSeconds: 0 };
  assert.equal(u.mayInstallNow({ auto: true, window: idle }), true);
  assert.equal(u.mayInstallNow({ auto: false, window: idle }), false);     // unticked meanwhile
  assert.equal(u.mayInstallNow({ auto: true, window: inUse }), false);     // opened again meanwhile
  assert.equal(u.mayInstallNow({ auto: 'yes', window: idle }), false);
  assert.equal(u.mayInstallNow({ auto: true }), false);
  assert.equal(u.mayInstallNow(null), false);
  const src = read('src/updater.js');
  const body = src.slice(src.indexOf('async function installStaged('), src.indexOf('async function autoTick('));
  // asked after the file check and before either way of closing the app
  assert.ok(body.indexOf('sha256File(') < body.indexOf('mayInstallNow(now)'));
  assert.ok(body.indexOf('mayInstallNow(now)') < body.indexOf('app.relaunch('));
  assert.ok(body.indexOf('mayInstallNow(now)') < body.indexOf('spawn('));
  assert.match(read('src/main.js'), /autoTick\(\{ \.\.\.now\(\), live: now \}\)/);
});

test('a background download and a by-hand update never share a part file', () => {
  const a = u.partFileName('KavachDesktop-1.24.0-portable.exe', 'a1b2');
  const b = u.partFileName('KavachDesktop-1.24.0-portable.exe', 'c3d4');
  assert.equal(a, 'KavachDesktop-1.24.0-portable.exe.a1b2.part');
  assert.notEqual(a, b);
  const now = 1800000000000;
  const old = now - 6 * 60 * 60 * 1000 - 1;
  assert.equal(u.isOldPart(a, 'KavachDesktop-1.24.0-portable.exe', old, now), true);
  assert.equal(u.isOldPart(a, 'KavachDesktop-1.24.0-portable.exe', now - 60000, now), false);   // a download that is running
  assert.equal(u.isOldPart('KavachDesktop-1.24.0-portable.exe', 'KavachDesktop-1.24.0-portable.exe', old, now), false);   // the exe itself
  assert.equal(u.isOldPart('notes.part', 'KavachDesktop-1.24.0-portable.exe', old, now), false);   // somebody else's file
  assert.equal(u.isOldPart(a, '', old, now), false);
  const src = read('src/updater.js');
  assert.doesNotMatch(src, /dest \+ '\.part'/);
  assert.equal(src.split('newPartFile(dir, asset.name)').length - 1, 2);   // the background download and the by-hand update
});
