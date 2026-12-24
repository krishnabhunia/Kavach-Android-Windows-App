'use strict';
// Kavach Desktop for macOS (MAC1, 1.25.0): the same app as on Windows. These
// tests cover what macOS does differently: the Mac download in the update feed,
// replacing the app with a new version, opening at login, and the wiring that
// keeps the Windows app exactly as it was.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const path = require('path');
const u = require('../src/shared/update.js');
const m = require('../src/shared/mac.js');
const feedCheck = require('../../../scripts/check_update_feed.js');

// A Windows checkout has CRLF line ends; the checks below are written for LF.
const read = (rel) => fs.readFileSync(path.join(__dirname, '..', rel), 'utf8').replace(/\r\n/g, '\n');
const sha = 'a'.repeat(64);
const feed = (over = {}) => ({
  version: '1.25.0',
  android: {
    KavachKid: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachKid_1.25.0.apk', sha256: sha },
    KavachFamily: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachFamily_1.25.0.apk', sha256: sha }
  },
  windows: {
    installer: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_Setup_1.25.0.exe', sha256: sha },
    portable: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_1.25.0.exe', sha256: sha }
  },
  mac: { dmg: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_1.25.0.dmg', sha256: 'B'.repeat(64) } },
  ...over
});

// ---------- the Mac download in the update feed ----------

test('pickMacAsset takes the disk image of the feed\'s own release', () => {
  const a = u.pickMacAsset(feed());
  assert.deepEqual(a, {
    version: '1.25.0',
    url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_1.25.0.dmg',
    sha256: 'b'.repeat(64),
    name: 'KavachDesktop_1.25.0.dmg'
  });
});

test('pickMacAsset refuses a feed without a Mac download, or one that points elsewhere', () => {
  const dmg = (over) => feed({ mac: { dmg: { url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_1.25.0.dmg', sha256: sha, ...over } } });
  assert.equal(u.pickMacAsset(feed({ mac: undefined })), null);                 // every release before 1.25.0
  assert.equal(u.pickMacAsset(feed({ mac: {} })), null);
  assert.equal(u.pickMacAsset(dmg({ sha256: 'abc' })), null);
  assert.equal(u.pickMacAsset(dmg({ url: 'https://example.com/KavachDesktop_1.25.0.dmg' })), null);
  assert.equal(u.pickMacAsset(dmg({ url: u.ASSET_PREFIX + 'claude-v1.24.0/KavachDesktop_1.24.0.dmg' })), null);   // another release's file
  assert.equal(u.pickMacAsset(dmg({ url: u.ASSET_PREFIX + 'claude-v1.25.0/KavachDesktop_1.25.0.exe' })), null);   // not a disk image
  assert.equal(u.pickMacAsset(dmg({ url: u.ASSET_PREFIX + 'claude-v1.25.0/../x/KavachDesktop_1.25.0.dmg' })), null);
  assert.equal(u.pickMacAsset({ ...feed(), version: 'junk' }), null);
  assert.equal(u.pickMacAsset(null), null);
});

test('the Windows downloads are picked exactly as before when the feed also has a Mac entry', () => {
  assert.equal(u.pickWindowsAsset(feed(), false).name, 'KavachDesktop_Setup_1.25.0.exe');
  assert.equal(u.pickWindowsAsset(feed(), true).name, 'KavachDesktop_1.25.0.exe');
  assert.equal(u.pickWindowsAsset(feed({ mac: undefined }), false).name, 'KavachDesktop_Setup_1.25.0.exe');
});

test('the release gate wants the Mac download in every new feed', () => {
  assert.deepEqual(feedCheck.problems(feed(), '1.25.0'), []);
  assert.deepEqual(feedCheck.problems(feed({ mac: undefined }), '1.25.0'), ['mac.dmg is not accepted by Kavach Desktop for macOS']);
});

test('Other versions on the Mac lists only releases that carry a disk image', () => {
  const rel = (v, names) => ({ tag_name: 'claude-v' + v, draft: false, published_at: '2026-12-24T10:00:00Z', assets: names.map((name) => ({ name })) });
  const list = [
    rel('1.24.0', ['latest.json', 'KavachDesktop_Setup_1.24.0.exe']),
    rel('1.25.0', ['latest.json', 'KavachDesktop_Setup_1.25.0.exe', 'KavachDesktop_1.25.0.dmg']),
    rel('1.26.0', ['latest.json', 'KavachDesktop_1.26.0.dmg'])
  ];
  assert.deepEqual(u.parseReleases(list).map((r) => r.version), ['1.26.0', '1.25.0', '1.24.0']);          // Windows: unchanged
  assert.deepEqual(u.parseReleases(list, null).map((r) => r.version), ['1.26.0', '1.25.0', '1.24.0']);
  assert.deepEqual(u.parseReleases(list, '.dmg').map((r) => r.version), ['1.26.0', '1.25.0']);             // Mac: none from before the Mac app
});

// ---------- where the app sits, and whether it can replace itself there ----------

test('bundlePath finds the app bundle of the running program', () => {
  assert.equal(m.bundlePath('/Applications/Kavach Desktop.app/Contents/MacOS/Kavach Desktop'), '/Applications/Kavach Desktop.app');
  assert.equal(m.bundlePath('/Users/k/Apps/Kavach Desktop.app/Contents/MacOS/Kavach Desktop'), '/Users/k/Apps/Kavach Desktop.app');
  assert.equal(m.bundlePath('/repo/node_modules/electron/dist/electron'), null);      // a development run on Linux
  assert.equal(m.bundlePath('C:\\Program Files\\Kavach Desktop\\Kavach Desktop.exe'), null);
  assert.equal(m.bundlePath(''), null);
  assert.equal(m.bundlePath(undefined), null);
});

test('the app replaces itself only from a real folder, under its own name', () => {
  assert.equal(m.canReplaceAt('/Applications/Kavach Desktop.app'), true);
  assert.equal(m.canReplaceAt('/Users/k/Applications/Kavach Desktop.app'), true);
  assert.equal(m.canReplaceAt('/Volumes/Kavach Desktop/Kavach Desktop.app'), false);   // opened from the disk image
  assert.equal(m.canReplaceAt('/private/var/folders/ab/T/AppTranslocation/1F2E/d/Kavach Desktop.app'), false);   // never moved out of Downloads
  assert.equal(m.canReplaceAt('/Applications/Kavach.app'), false);                     // renamed: not found in the disk image
  assert.equal(m.canReplaceAt('Kavach Desktop.app'), false);
  assert.equal(m.canReplaceAt(null), false);
});

// ---------- the update script ----------

test('the update script takes every path as an argument, never inside its text', () => {
  const args = m.updateArgs(4321, '/Users/k/Library/x/KavachDesktop_1.26.0.dmg', '/Applications/Kavach Desktop.app', true, '/Users/k/log.txt');
  assert.deepEqual(args, ['4321', '/Users/k/Library/x/KavachDesktop_1.26.0.dmg', '/Applications/Kavach Desktop.app', 'hidden', '/Users/k/log.txt']);
  assert.equal(m.updateArgs(1, 'a', 'b', false, '')[3], 'shown');
  const s = m.UPDATE_SCRIPT;
  assert.match(s, /^#!\/bin\/sh\n/);
  assert.match(s, /PID="\$1"; DMG="\$2"; APP="\$3"; MODE="\$4"; LOG="\$5"/);
  assert.doesNotMatch(s, /\/Applications\//);          // no path of its own
  assert.doesNotMatch(s, /\beval\b/);
  assert.doesNotMatch(s, /\bsudo\b/);                  // never asks for a password
  assert.doesNotMatch(s, /xattr/);                     // never clears a macOS quarantine flag
});

test('the update script keeps the old app unless the new one is complete and its signature verifies', () => {
  const s = m.UPDATE_SCRIPT;
  const at = (text) => { const i = s.indexOf(text); assert.ok(i >= 0, 'missing: ' + text); return i; };
  // waits for the app to close, copies the new app beside the old one, checks it, and only then swaps
  assert.ok(at('while kill -0 "$PID"') < at('/usr/bin/hdiutil attach'));
  assert.ok(at('/usr/bin/ditto "$MNT/Kavach Desktop.app" "$NEW"') < at('/usr/bin/codesign --verify --deep --strict "$NEW"'));
  assert.ok(at('/usr/bin/codesign --verify --deep --strict "$NEW"') < at('mv "$APP" "$OLD"'));
  assert.ok(at('mv "$APP" "$OLD"') < at('mv "$NEW" "$APP"'));
  assert.ok(at('mv "$NEW" "$APP"') < at('rm -rf "$OLD"'));
  // a failure puts the old app back and opens it again, so alerts keep coming
  const fail = s.slice(at('fail() {'), at('case "$APP" in'));
  assert.match(fail, /if \[ ! -d "\$APP" \] && \[ -d "\$OLD" \]; then mv "\$OLD" "\$APP"; fi/);
  assert.match(fail, /reopen\n\s*exit 1/);
  // it only ever touches an app called Kavach Desktop.app
  assert.match(s, /\*\) echo "FAILED: not the Kavach Desktop app: \$APP"; exit 1 ;;/);
  // opened hidden when the window was hidden (closed to the menu bar)
  assert.match(s, /if \[ "\$MODE" = "hidden" \]; then \/usr\/bin\/open "\$APP" --args --hidden; else \/usr\/bin\/open "\$APP"; fi/);
});

// ---------- open at login ----------

test('"Open at login" is a launch agent that opens the app hidden', () => {
  assert.equal(m.loginAgentFile('/Users/krishna'), '/Users/krishna/Library/LaunchAgents/com.krishna.kavach.desktop.login.plist');
  assert.equal(m.loginAgentFile('/Users/krishna/'), '/Users/krishna/Library/LaunchAgents/com.krishna.kavach.desktop.login.plist');
  const p = m.loginAgentPlist('/Applications/Kavach Desktop.app');
  assert.match(p, /<key>Label<\/key>\n\s*<string>com\.krishna\.kavach\.desktop\.login<\/string>/);
  assert.match(p, /<string>\/usr\/bin\/open<\/string>\n\s*<string>-a<\/string>\n\s*<string>\/Applications\/Kavach Desktop\.app<\/string>\n\s*<string>--args<\/string>\n\s*<string>--hidden<\/string>/);
  assert.match(p, /<key>RunAtLoad<\/key>\n\s*<true\/>/);
  assert.doesNotMatch(p, /KeepAlive/);                 // opened once at login, never restarted behind the user's back
});

test('a folder name cannot break out of the launch agent file', () => {
  const p = m.loginAgentPlist('/Users/a&b/<x>"y"/Kavach Desktop.app');
  assert.match(p, /<string>\/Users\/a&amp;b\/&lt;x&gt;&quot;y&quot;\/Kavach Desktop\.app<\/string>/);
  assert.equal(p.split('<string>').length - 1, 6);     // the label and the five arguments, nothing more
});

test('the feedback mail says macOS, not the kernel name', () => {
  assert.equal(m.systemLabel('15.2', 'arm64'), 'macOS 15.2 (arm64)');
  assert.equal(m.systemLabel('', 'arm64'), 'macOS (arm64)');
  assert.equal(m.systemLabel(undefined, undefined), 'macOS (unknown)');
});

// ---------- the wiring: one code for Windows and the Mac ----------

test('Windows keeps no menu and its tray icon; the Mac gets a menu, a menu-bar icon and the Dock click', () => {
  const main = read('src/main.js');
  assert.match(main, /Menu\.setApplicationMenu\(isMac\n\s*\? Menu\.buildFromTemplate\(mac\.menuTemplate\(/);
  assert.match(main, /\n\s*: null\);/);
  assert.match(main, /new Tray\(isMac \? mac\.menuBarImage\(\) : nativeImage\.createFromDataURL\(TRAY_PNG\)\)/);
  assert.match(main, /app\.on\('activate', \(_e, hasVisibleWindows\) => \{ if \(dockClicks && !hasVisibleWindows\) showWindow\(\); \}\);/);
  // "Start with Windows" on Windows is unchanged; on the Mac the same setting writes the launch agent.
  assert.match(main, /if \(isMac\) \{\n\s*try \{ mac\.setOpenAtLogin\(settings\.startWithWindows\); \}/);
  assert.match(main, /app\.setLoginItemSettings\(\{ openAtLogin: settings\.startWithWindows, path: exe, args: \['--hidden'\] \}\);/);
  const macJs = read('src/mac.js');
  assert.match(macJs, /const isMac = process\.platform === 'darwin';/);
  assert.match(macJs, /\{ label: 'Settings…', accelerator: 'Command\+,', click: \(\) => actions\.settings\(null\) \}/);
  assert.match(macJs, /\{ label: 'Quit Kavach Desktop', accelerator: 'Command\+Q', click: \(\) => actions\.quit\(\) \}/);
  assert.match(macJs, /\{ role: 'editMenu' \}/);       // ⌘C, ⌘V and ⌘A in the search boxes
  assert.match(macJs, /img\.setTemplateImage\(true\);/);
});

test('the updater picks the download for the computer it runs on', () => {
  const src = read('src/updater.js');
  assert.match(src, /return isMac \? pickMacAsset\(feed\) : pickWindowsAsset\(feed, isPortable\(\)\);/);
  assert.doesNotMatch(src.replace(/function pickAsset[\s\S]*?\n}\n/, ''), /pickWindowsAsset\(/);   // nowhere else
  assert.match(src, /if \(isMac\) return app\.isPackaged && !mac\.canSwap\(\);/);
  assert.match(src, /parseReleases\(await fetchJson\(RELEASES_API, MAX_LIST_BYTES\), isMac \? '\.dmg' : null\)/);
  assert.match(src, /if \(isMac\) return 'Mac app';/);
  // the Mac swap happens only after the box and the window were asked again
  const body = src.slice(src.indexOf('async function installStaged('), src.indexOf('async function autoTick('));
  assert.ok(body.indexOf('mayInstallNow(now)') < body.indexOf('mac.swap('));
});

test('the Settings page is worded for the Mac only on the Mac', () => {
  const html = read('src/renderer/index.html');
  assert.match(html, /<span id="sStartLabel">Start with Windows<\/span>/);
  assert.match(html, /<span id="sCloseLabel">Close to the tray instead of quitting<\/span>/);
  assert.match(html, /<span id="accNotifyTitle">Notifications · Windows alerts<\/span>/);
  const settings = read('src/renderer/settings.js');
  assert.match(settings, /function applyMacWording\(\) \{\n\s*if \(!onMac\(\)\) return;/);
  assert.match(settings, /\$\('sStartLabel'\)\.textContent = 'Open Kavach Desktop at login';/);
  assert.match(settings, /\$\('sCloseLabel'\)\.textContent = 'Keep running in the menu bar when the window is closed';/);
  assert.match(read('src/preload.js'), /platform: process\.platform,/);
});

test('the Mac app is packaged for Apple silicon from the same files as the Windows app', () => {
  const pkg = JSON.parse(read('package.json'));
  assert.deepEqual(pkg.build.mac.target, [{ target: 'dmg', arch: ['arm64'] }]);
  assert.equal(pkg.build.mac.artifactName, 'KavachDesktop_${version}.${ext}');
  assert.ok(pkg.build.files.includes('src/mac.js'));
  assert.ok(pkg.build.files.includes('src/shared/**'));
  assert.match(pkg.scripts['dist:mac'], /npm run build-info && electron-builder --mac dir --arm64/);
  assert.ok(fs.existsSync(path.join(__dirname, '..', pkg.build.mac.icon)), 'the Mac icon must exist');
  // the Windows build is untouched
  assert.match(pkg.scripts.dist, /electron-builder --win nsis portable --x64 --publish never$/);
  assert.deepEqual(pkg.build.win.target.map((t) => t.target), ['nsis', 'portable']);
});
