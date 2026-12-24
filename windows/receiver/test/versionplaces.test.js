'use strict';

// VB1 (1.24.0): where Kavach Desktop shows a version. Its own: the window title and
// Settings > Updates only, with the build's full name on a test build. The child's
// Kavach Kid: only the version, red when it is not the latest.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const read = (p) => fs.readFileSync(path.join(__dirname, '..', p), 'utf8');

test('the window title carries the build name and the page title cannot replace it', () => {
  const main = read('src/main.js');
  assert.match(main, /title: 'Kavach Desktop ' \+ buildInfo\(\)\.label,/);
  assert.doesNotMatch(main, /title: 'Kavach Desktop ' \+ app\.getVersion\(\)/);
  assert.match(main, /win\.on\('page-title-updated', \(e\) => e\.preventDefault\(\)\);/);
});

test('the main window no longer shows the version beside the name', () => {
  const html = read('src/renderer/index.html');
  assert.match(html, /<div class="brand">Kavach Desktop<\/div>/);
  assert.doesNotMatch(html, /id="version"/);
  assert.doesNotMatch(read('src/renderer/app.js'), /\$\('version'\)/);
});

test('About Us no longer shows the version; the release date and the mail keep it', () => {
  const html = read('src/renderer/index.html');
  assert.doesNotMatch(html, /id="aboutVersion"/);
  assert.match(html, /<div class="about-foot"><div id="aboutDate"><\/div><\/div>/);
  const settings = read('src/renderer/settings.js');
  assert.doesNotMatch(settings, /aboutVersion/);
  assert.match(settings, /\$\('aboutDate'\)\.textContent = info\.releaseDate \? 'Released on ' \+ info\.releaseDate : '';/);
  // The feedback mail names the exact build: main hands the label to the page as the version.
  assert.match(read('src/main.js'), /ipcMain\.handle\('app:about', \(\) => \(\{\s*version: buildInfo\(\)\.label,/);
  const { mailtoUrl } = require('../src/shared/settings.js');
  const url = mailtoUrl({ appName: 'Kavach Desktop', version: '1.24.0-beta.95', type: 'Bug', when: 'now', os: 'Windows' });
  assert.ok(decodeURIComponent(url).includes('subject=[Kavach Desktop 1.24.0-beta.95] Bug'));
});

test('Settings > Updates still shows the build name and its channel', () => {
  assert.match(read('src/renderer/settings.js'), /\$\('updInstalled'\)\.textContent = 'Kavach Desktop ' \+ label \+ ' · ' \+ channel/);
});

test('a Kid version line is one red node when behind, plain text otherwise', () => {
  const settings = read('src/renderer/settings.js');
  const body = settings.slice(settings.indexOf('export function kidLineNodes('), settings.indexOf('function lastCheckedText('));
  assert.match(body, /if \(line\.kind !== 'behind'\) return \[document\.createTextNode\(line\.text\)\];/);
  assert.match(body, /el\('span', 'kid-behind', line\.text\)/);
  assert.match(body, /if \(line\.tip\) node\.title = line\.tip;/);
  const css = read('src/renderer/styles.css');
  assert.match(css, /\.kid-behind \{ color: var\(--error\); font-weight: 700; \}/);
  assert.doesNotMatch(css, /\.kid-ok|\.kid-beta/);
  // Both places use the same line: the toolbar and Children & devices.
  assert.match(read('src/renderer/app.js'), /\$\('kidVersion'\)\.replaceChildren\(\.\.\.\(d \? kidLineNodes\(kidLine\(d\.data, newestKid\(\)\)\) : \[\]\)\);/);
  assert.match(settings, /ver\.append\(\.\.\.kidLineNodes\(kidLine\(d\.data, newestKid\)\)\);/);
  assert.match(settings, /kidDetail\(d\.data, stamp\(tsMillis\(d\.data\.appUpdatedAt\)\), newestKid\)/);
});

// ---------- The Android apps follow the same rule (one gate for the whole class of this bug) ----------

const android = (p) => fs.readFileSync(path.join(__dirname, '..', '..', '..', 'android', p), 'utf8');

test('Kavach Kid and Kavach Family: own version only where it belongs, with the beta name', () => {
  const kidMain = android('sender/app/src/main/java/com/krishna/kavach/kid/MainActivity.kt');
  assert.match(kidMain, /binding\.versionText\.text = AutoUpdate\.shownVersion\(BuildConfig\.VERSION_NAME, BuildConfig\.BUILD_LABEL\)/);
  assert.doesNotMatch(kidMain, /versionText\.text = BuildConfig\.VERSION_NAME/);
  // About Us shows no version; the feedback mail still gets it, with the beta name.
  const about = android('common/ui/src/main/java/com/krishna/kavach/ui/AboutUs.kt');
  assert.doesNotMatch(about, /"\$appName · \$version"/);
  assert.match(about, /Released on \$releaseDate/);
  assert.match(about, /send\(activity, appName, version, versionCode, type\)/);
  for (const p of ['sender/app/src/main/java/com/krishna/kavach/kid/SettingsActivity.kt', 'receiver/app/src/main/java/com/krishna/kavach/family/SettingsActivity.kt']) {
    const s = android(p);
    assert.match(s, /AboutUs\.build\(\s*this, root, getString\(R\.string\.app_name\),\s*AutoUpdate\.shownVersion\(BuildConfig\.VERSION_NAME, BuildConfig\.BUILD_LABEL\), BuildConfig\.VERSION_CODE, BuildConfig\.RELEASE_DATE\s*\)/, p);
    assert.match(s, /buildLabel = BuildConfig\.BUILD_LABEL/, p);   // Settings > Updates keeps the build name
  }
});

test('Kavach Family shows a Kid version by the same rule as Kavach Desktop', () => {
  const text = android('receiver/app/src/main/java/com/krishna/kavach/family/data/FamilyText.kt');
  assert.match(text, /fun kidBehind\(/);
  assert.doesNotMatch(text, /fun kidStatus\(|up to date|· Release/);
  const settings = android('receiver/app/src/main/java/com/krishna/kavach/family/SettingsActivity.kt');
  assert.match(settings, /if \(behind\) Ui\.RED else Ui\.INK, bold = behind/);
  const home = android('receiver/app/src/main/java/com/krishna/kavach/family/MainActivity.kt');
  assert.match(home, /FamilyText\.kidShort\(d\.appVersion, d\.appBuild, d\.appChannel\)/);
  assert.match(home, /if \(FamilyText\.kidBehind\(d\.appVersion, d\.appBuild, d\.appChannel, newest\)\) \{\s*line\.setSpan\(ForegroundColorSpan\(Ui\.RED\)/);
});
